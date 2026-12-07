package e8.b

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.os.SystemClock
import chip.devicecontroller.ChipClusters
import chip.devicecontroller.ChipDeviceController
import chip.devicecontroller.ControllerParams
import chip.devicecontroller.GetConnectedDeviceCallbackJni
import chip.platform.AndroidBleManager
import chip.platform.AndroidChipPlatform
import chip.platform.ChipMdnsCallbackImpl
import chip.platform.DiagnosticDataProviderImpl
import chip.platform.NsdManagerServiceBrowser
import chip.platform.NsdManagerServiceResolver
import chip.platform.PreferencesConfigurationManager
import chip.platform.PreferencesKeyValueStoreManager
import com.hivemq.client.mqtt.MqttClient
import com.hivemq.client.mqtt.datatypes.MqttQos
import com.hivemq.client.mqtt.mqtt5.Mqtt5AsyncClient
import com.hivemq.client.mqtt.mqtt5.message.connect.connack.Mqtt5ConnAckReasonCode
import com.hivemq.client.mqtt.mqtt5.message.publish.Mqtt5Publish
import com.hivemq.client.mqtt.mqtt5.message.subscribe.Mqtt5RetainHandling
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.future.await
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * E8 variant (b): ad hoc multipath demo WITHOUT the ConnectivityAdapter abstraction or a selector.
 * One class owns the BLE GATT connection, the HiveMQ MQTT 5 client and the Matter controller, and
 * every operation branches on the current path. Naive failover is inline: after a failure, later
 * operations use the next connected path in priority order (BLE -> MQTT -> MATTER); the failed
 * operation is not retried.
 */
data class MultipathConfig(
    val bleAddress: String,
    val bleService: UUID,
    val bleCommandChar: UUID,
    val bleResponseChar: UUID,
    val mqttHost: String,
    val mqttPort: Int = 1883,
    val mqttClientId: String,
    val mqttCommandTopic: String,
    val mqttAckTopic: String,
    val matterNodeId: Long,
    val matterEndpoint: Int = 1,
    val opTimeoutMs: Long = 1_000,
)

enum class Path { BLE, MQTT, MATTER }

enum class DemoError { NONE, TIMEOUT, NOT_CONNECTED, REJECTED, PROTOCOL_ERROR, LINK_LOST, NO_PATH }

data class DemoResult(
    val path: Path?,
    val success: Boolean,
    val value: Long?,
    val rttNs: Long?,
    val error: DemoError,
    val detail: String = "",
)

/** Device command/ack format shared by the BLE and MQTT paths; pure so it is JVM-testable. */
object Wire {
    fun encode(opId: String, op: String, value: Long?): ByteArray {
        val o = JSONObject().put("id", opId).put("op", op)
        if (value != null) o.put("v", value)
        return o.toString().toByteArray(Charsets.UTF_8)
    }

    fun decodeAck(bytes: ByteArray): Triple<String, Boolean, Long?>? = try {
        val o = JSONObject(bytes.toString(Charsets.UTF_8))
        Triple(o.getString("id"), o.optString("st") == "ok", if (o.has("v")) o.getLong("v") else null)
    } catch (e: Exception) {
        null
    }

    /** Naive failover step: the path to use after [failed], given which paths are up. */
    fun nextPath(failed: Path, up: Set<Path>): Path? {
        val order = Path.values()
        val start = order.indexOf(failed) + 1
        return order.indices.map { order[(start + it) % order.size] }.firstOrNull { it != failed && it in up }
            ?: failed.takeIf { it in up }
    }
}

@SuppressLint("MissingPermission")
class MultipathDemo(private val context: Context, private val cfg: MultipathConfig) {
    // ---- per-path state, all in one place ----
    @Volatile private var bleGatt: BluetoothGatt? = null
    @Volatile private var bleOp: CompletableDeferred<Int>? = null
    @Volatile private var bleConnectWaiter: CompletableDeferred<Int>? = null
    private var bleCommand: BluetoothGattCharacteristic? = null
    private val bleLock = Mutex()
    private var mqtt: Mqtt5AsyncClient? = null
    private var matter: ChipDeviceController? = null
    private val up = ConcurrentHashMap.newKeySet<Path>()
    private val pendingAcks = ConcurrentHashMap<String, CompletableDeferred<Pair<Triple<String, Boolean, Long?>, Long>>>()
    @Volatile private var current: Path? = null

    /** Connects every path; the first one up (in priority order) becomes current. */
    suspend fun connect(): Set<Path> {
        if (connectBle()) up += Path.BLE
        if (connectMqtt()) up += Path.MQTT
        if (connectMatter()) up += Path.MATTER
        current = Path.values().firstOrNull { it in up }
        return up.toSet()
    }

    suspend fun writeState(value: Long): DemoResult = run("WRITE_STATE", value)

    suspend fun readState(): DemoResult = run("READ_STATE", null)

    suspend fun toggleState(): DemoResult = run("TOGGLE_STATE", null)

    private suspend fun run(op: String, value: Long?): DemoResult {
        val path = current?.takeIf { it in up } ?: Path.values().firstOrNull { it in up }
            ?: return DemoResult(null, false, null, null, DemoError.NO_PATH)
        val r = when (path) {
            Path.BLE -> bleCommand(op, value)
            Path.MQTT -> mqttCommand(op, value)
            Path.MATTER -> when (op) {
                "WRITE_STATE" -> matterWrite(value ?: 0L)
                "TOGGLE_STATE" -> matterToggle()
                else -> matterRead()
            }
        }
        current = if (r.success) path else Wire.nextPath(path, up)
        return r
    }

    // ---------------- BLE ----------------
    private suspend fun connectBle(): Boolean {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return false
        val waiter = CompletableDeferred<Int>().also { bleConnectWaiter = it }
        val g = adapter.getRemoteDevice(cfg.bleAddress).connectGatt(context, false, bleCallback, BluetoothDevice.TRANSPORT_LE)
            ?: return false
        bleGatt = g
        if (withTimeoutOrNull(15_000) { waiter.await() } != BluetoothProfile.STATE_CONNECTED) return bleFail(g)
        if (bleRequest { it.discoverServices() } != BluetoothGatt.GATT_SUCCESS) return bleFail(g)
        val service = g.getService(cfg.bleService) ?: return bleFail(g)
        bleCommand = service.getCharacteristic(cfg.bleCommandChar) ?: return bleFail(g)
        val response = service.getCharacteristic(cfg.bleResponseChar) ?: return bleFail(g)
        bleRequest { it.requestMtu(247) }
        if (!g.setCharacteristicNotification(response, true)) return bleFail(g)
        val cccd = response.getDescriptor(CCCD) ?: return bleFail(g)
        val enable = if (response.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) {
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        } else {
            BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        }
        return bleRequest { bleWriteDescriptor(it, cccd, enable) } == BluetoothGatt.GATT_SUCCESS || bleFail(g)
    }

    private suspend fun bleCommand(op: String, value: Long?): DemoResult {
        val g = bleGatt
        val ch = bleCommand
        if (g == null || ch == null) return DemoResult(Path.BLE, false, null, null, DemoError.NOT_CONNECTED)
        val opId = UUID.randomUUID().toString()
        val ack = CompletableDeferred<Pair<Triple<String, Boolean, Long?>, Long>>().also { pendingAcks[opId] = it }
        val t0 = SystemClock.elapsedRealtimeNanos()
        val status = bleRequest(cfg.opTimeoutMs) { bleWriteChar(it, ch, Wire.encode(opId, op, value)) }
        if (status != BluetoothGatt.GATT_SUCCESS) {
            pendingAcks.remove(opId)
            val err = if (status == null) DemoError.TIMEOUT else DemoError.PROTOCOL_ERROR
            return DemoResult(Path.BLE, false, null, null, err, "GATT write status=$status")
        }
        val remaining = cfg.opTimeoutMs - (SystemClock.elapsedRealtimeNanos() - t0) / 1_000_000
        return ackResult(Path.BLE, opId, ack, t0, remaining)
    }

    private suspend fun bleRequest(timeoutMs: Long = 5_000, start: (BluetoothGatt) -> Boolean): Int? = bleLock.withLock {
        val g = bleGatt ?: return@withLock null
        val d = CompletableDeferred<Int>().also { bleOp = it }
        if (!start(g)) return@withLock null
        withTimeoutOrNull(timeoutMs) { d.await() }.also { bleOp = null }
    }

    private fun bleFail(g: BluetoothGatt): Boolean {
        g.close()
        bleGatt = null
        return false
    }

    @Suppress("DEPRECATION")
    private fun bleWriteChar(g: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(ch, value, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothGatt.GATT_SUCCESS
        } else {
            ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            ch.value = value
            g.writeCharacteristic(ch)
        }

    @Suppress("DEPRECATION")
    private fun bleWriteDescriptor(g: BluetoothGatt, d: BluetoothGattDescriptor, value: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(d, value) == BluetoothGatt.GATT_SUCCESS
        } else {
            d.value = value
            g.writeDescriptor(d)
        }

    private val bleCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            bleConnectWaiter?.complete(newState)
            if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                up -= Path.BLE
                bleOp?.complete(-1)
                failPending()
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) { bleOp?.complete(status) }
        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) { bleOp?.complete(status) }
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) { bleOp?.complete(status) }
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) { bleOp?.complete(status) }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            val t = SystemClock.elapsedRealtimeNanos()
            if (c.uuid == cfg.bleResponseChar) onAck(value, t)
        }

        @Deprecated("API < 33")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
            val t = SystemClock.elapsedRealtimeNanos()
            if (c.uuid == cfg.bleResponseChar) onAck(c.value ?: ByteArray(0), t)
        }
    }

    // ---------------- MQTT ----------------
    private suspend fun connectMqtt(): Boolean {
        val c = MqttClient.builder().useMqttVersion5().identifier(cfg.mqttClientId)
            .serverHost(cfg.mqttHost).serverPort(cfg.mqttPort)
            .addDisconnectedListener { up -= Path.MQTT; failPending() }
            .buildAsync()
        mqtt = c
        val connAck = withTimeoutOrNull(15_000) { runCatching { c.connect().await() }.getOrNull() } ?: return false
        if (connAck.reasonCode != Mqtt5ConnAckReasonCode.SUCCESS) return false
        val subAck = withTimeoutOrNull(10_000) {
            runCatching {
                c.subscribeWith().topicFilter(cfg.mqttAckTopic).qos(MqttQos.AT_LEAST_ONCE)
                    .retainHandling(Mqtt5RetainHandling.DO_NOT_SEND)
                    .callback { onMqttMessage(it) }
                    .send().await()
            }.getOrNull()
        } ?: return false
        return subAck.reasonCodes.none { it.isError }
    }

    private suspend fun mqttCommand(op: String, value: Long?): DemoResult {
        val c = mqtt ?: return DemoResult(Path.MQTT, false, null, null, DemoError.NOT_CONNECTED)
        val opId = UUID.randomUUID().toString()
        val ack = CompletableDeferred<Pair<Triple<String, Boolean, Long?>, Long>>().also { pendingAcks[opId] = it }
        val t0 = SystemClock.elapsedRealtimeNanos()
        val publish = c.publishWith().topic(cfg.mqttCommandTopic).qos(MqttQos.AT_LEAST_ONCE)
            .payload(Wire.encode(opId, op, value)).send()
        val r = ackResult(Path.MQTT, opId, ack, t0, cfg.opTimeoutMs)
        val publishFailed = publish.isCompletedExceptionally || publish.getNow(null)?.error?.isPresent == true
        return if (r.error == DemoError.TIMEOUT && publishFailed) r.copy(error = DemoError.PROTOCOL_ERROR, detail = "publish rejected") else r
    }

    private fun onMqttMessage(p: Mqtt5Publish) {
        val t = SystemClock.elapsedRealtimeNanos()
        if (!p.isRetain) onAck(p.payloadAsBytes, t) // retained state is never an acknowledgement
    }

    // ---------------- Matter ----------------
    private suspend fun connectMatter(): Boolean {
        val ctrl = matter ?: startMatterController().also { matter = it }
        return matterPointer(ctrl) != null
    }

    private suspend fun matterWrite(value: Long): DemoResult {
        val cluster = matterCluster() ?: return DemoResult(Path.MATTER, false, null, null, DemoError.NOT_CONNECTED)
        val done = CompletableDeferred<Result<Long>>()
        val cb = object : ChipClusters.DefaultClusterCallback {
            override fun onSuccess() { done.complete(Result.success(SystemClock.elapsedRealtimeNanos())) }
            override fun onError(error: Exception) { done.complete(Result.failure(error)) }
        }
        val t0 = SystemClock.elapsedRealtimeNanos()
        if (value != 0L) cluster.on(cb) else cluster.off(cb)
        return matterFinish(t0, done) { null }
    }

    private suspend fun matterToggle(): DemoResult {
        val cluster = matterCluster() ?: return DemoResult(Path.MATTER, false, null, null, DemoError.NOT_CONNECTED)
        val done = CompletableDeferred<Result<Long>>()
        val t0 = SystemClock.elapsedRealtimeNanos()
        cluster.toggle(object : ChipClusters.DefaultClusterCallback {
            override fun onSuccess() { done.complete(Result.success(SystemClock.elapsedRealtimeNanos())) }
            override fun onError(error: Exception) { done.complete(Result.failure(error)) }
        })
        return matterFinish(t0, done) { null }
    }

    private suspend fun matterRead(): DemoResult {
        val cluster = matterCluster() ?: return DemoResult(Path.MATTER, false, null, null, DemoError.NOT_CONNECTED)
        val done = CompletableDeferred<Result<Long>>()
        var state: Long? = null
        val t0 = SystemClock.elapsedRealtimeNanos()
        cluster.readOnOffAttribute(object : ChipClusters.BooleanAttributeCallback {
            override fun onSuccess(value: Boolean) {
                state = if (value) 1L else 0L
                done.complete(Result.success(SystemClock.elapsedRealtimeNanos()))
            }
            override fun onError(error: Exception) { done.complete(Result.failure(error)) }
        })
        return matterFinish(t0, done) { state }
    }

    private suspend fun matterCluster(): ChipClusters.OnOffCluster? {
        val ctrl = matter ?: return null
        val ptr = matterPointer(ctrl) ?: run { up -= Path.MATTER; return null }
        return ChipClusters.OnOffCluster(ptr, cfg.matterEndpoint)
    }

    private suspend fun matterFinish(t0: Long, done: CompletableDeferred<Result<Long>>, value: () -> Long?): DemoResult {
        val r = withTimeoutOrNull(cfg.opTimeoutMs) { done.await() }
            ?: return DemoResult(Path.MATTER, false, null, null, DemoError.TIMEOUT, "interaction timeout")
        return r.fold(
            onSuccess = { tEnd -> DemoResult(Path.MATTER, true, value(), tEnd - t0, DemoError.NONE) },
            onFailure = { e ->
                val err = if ((e.message ?: "").contains("timeout", ignoreCase = true)) DemoError.TIMEOUT else DemoError.REJECTED
                DemoResult(Path.MATTER, false, null, null, err, e.message ?: "")
            },
        )
    }

    private suspend fun matterPointer(ctrl: ChipDeviceController): Long? {
        val d = CompletableDeferred<Long?>()
        ctrl.getConnectedDevicePointer(cfg.matterNodeId, object : GetConnectedDeviceCallbackJni.GetConnectedDeviceCallback {
            override fun onDeviceConnected(devicePointer: Long) { d.complete(devicePointer) }
            override fun onConnectionFailure(nodeId: Long, error: Exception) { d.complete(null) }
        })
        return withTimeoutOrNull(10_000) { d.await() }
    }

    private fun startMatterController(): ChipDeviceController {
        ChipDeviceController.loadJni()
        AndroidChipPlatform(
            AndroidBleManager(),
            PreferencesKeyValueStoreManager(context),
            PreferencesConfigurationManager(context),
            NsdManagerServiceResolver(context),
            NsdManagerServiceBrowser(context),
            ChipMdnsCallbackImpl(),
            DiagnosticDataProviderImpl(context),
        )
        return ChipDeviceController(ControllerParams.newBuilder().setControllerVendorId(0xFFF1).build())
    }

    // ---------------- shared ack handling (BLE + MQTT) ----------------
    private fun onAck(bytes: ByteArray, tNs: Long) {
        val ack = Wire.decodeAck(bytes) ?: return
        pendingAcks.remove(ack.first)?.complete(ack to tNs) // unknown or duplicate ids are ignored
    }

    private suspend fun ackResult(
        path: Path,
        opId: String,
        ack: CompletableDeferred<Pair<Triple<String, Boolean, Long?>, Long>>,
        t0: Long,
        timeoutMs: Long,
    ): DemoResult {
        val got = withTimeoutOrNull(timeoutMs.coerceAtLeast(1)) { ack.await() }
        pendingAcks.remove(opId)
        return when {
            got == null -> DemoResult(path, false, null, null, DemoError.TIMEOUT, "no device acknowledgement")
            got.second < 0 -> DemoResult(path, false, null, null, DemoError.LINK_LOST)
            !got.first.second -> DemoResult(path, false, null, null, DemoError.REJECTED, "device status not ok")
            else -> DemoResult(path, true, got.first.third, got.second - t0, DemoError.NONE)
        }
    }

    private fun failPending() {
        pendingAcks.values.forEach { it.complete(Triple("", false, null) to -1L) }
        pendingAcks.clear()
    }

    companion object {
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
