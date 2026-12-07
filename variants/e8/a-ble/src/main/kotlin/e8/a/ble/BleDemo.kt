package e8.a.ble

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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * E8 variant (a), BLE: fixed single-path demo that calls the Android GATT API directly
 * (no ConnectivityAdapter, no registry, no selector). Demo: connect, WRITE_STATE, READ_STATE.
 * Completion = device acknowledgement notified on the response characteristic, matched by op id.
 */
data class BleDemoConfig(
    val serviceUuid: UUID,
    val commandCharUuid: UUID,
    val responseCharUuid: UUID,
    val requestedMtu: Int = 247,
    val connectTimeoutMs: Long = 15_000,
    val opTimeoutMs: Long = 1_000,
)

enum class BleError { NONE, TIMEOUT, NOT_CONNECTED, REJECTED, PROTOCOL_ERROR, LINK_LOST }

data class BleResult(val success: Boolean, val value: Long?, val rttNs: Long?, val error: BleError, val detail: String = "")

/** Device command/ack format (docs/DEVICE_CONTRACT.md); pure functions so they are JVM-testable. */
object BleWire {
    fun encode(opId: String, op: String, value: Long?): ByteArray {
        val o = JSONObject().put("id", opId).put("op", op)
        if (value != null) o.put("v", value)
        return o.toString().toByteArray(Charsets.UTF_8)
    }

    /** Returns (opId, ok, value) or null if the bytes are not an ack. */
    fun decodeAck(bytes: ByteArray): Triple<String, Boolean, Long?>? = try {
        val o = JSONObject(bytes.toString(Charsets.UTF_8))
        Triple(o.getString("id"), o.optString("st") == "ok", if (o.has("v")) o.getLong("v") else null)
    } catch (e: Exception) {
        null
    }
}

@SuppressLint("MissingPermission") // caller must hold BLUETOOTH_CONNECT
class BleDemo(private val context: Context, private val cfg: BleDemoConfig) {
    private val gattLock = Mutex()
    @Volatile private var gatt: BluetoothGatt? = null
    @Volatile private var connected = false
    @Volatile private var gattOp: CompletableDeferred<Int>? = null
    @Volatile private var connectWaiter: CompletableDeferred<Int>? = null
    private var commandChar: BluetoothGattCharacteristic? = null
    private val pending = ConcurrentHashMap<String, CompletableDeferred<Pair<Triple<String, Boolean, Long?>, Long>>>()

    suspend fun connect(address: String): Boolean {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return false
        val waiter = CompletableDeferred<Int>().also { connectWaiter = it }
        val g = adapter.getRemoteDevice(address).connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE) ?: return false
        gatt = g
        val newState = withTimeoutOrNull(cfg.connectTimeoutMs) { waiter.await() }
        if (newState != BluetoothProfile.STATE_CONNECTED) return fail(g)
        if (gattRequest { it.discoverServices() } != BluetoothGatt.GATT_SUCCESS) return fail(g)
        val service = g.getService(cfg.serviceUuid) ?: return fail(g)
        commandChar = service.getCharacteristic(cfg.commandCharUuid) ?: return fail(g)
        val response = service.getCharacteristic(cfg.responseCharUuid) ?: return fail(g)
        gattRequest { it.requestMtu(cfg.requestedMtu) }
        if (!g.setCharacteristicNotification(response, true)) return fail(g)
        val cccd = response.getDescriptor(CCCD) ?: return fail(g)
        val enable = if (response.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) {
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        } else {
            BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        }
        if (gattRequest { writeDescriptor(it, cccd, enable) } != BluetoothGatt.GATT_SUCCESS) return fail(g)
        connected = true
        return true
    }

    suspend fun writeState(value: Long): BleResult = command("WRITE_STATE", value)

    suspend fun readState(): BleResult = command("READ_STATE", null)

    suspend fun toggleState(): BleResult = command("TOGGLE_STATE", null)

    fun disconnect() {
        connected = false
        gatt?.close()
        gatt = null
        failPending()
    }

    private suspend fun command(op: String, value: Long?): BleResult {
        val g = gatt
        val ch = commandChar
        if (!connected || g == null || ch == null) return BleResult(false, null, null, BleError.NOT_CONNECTED)
        val opId = UUID.randomUUID().toString()
        val bytes = BleWire.encode(opId, op, value)
        val ack = CompletableDeferred<Pair<Triple<String, Boolean, Long?>, Long>>().also { pending[opId] = it }
        val t0 = SystemClock.elapsedRealtimeNanos()
        val writeStatus = gattRequest(cfg.opTimeoutMs) { writeCharacteristic(it, ch, bytes) }
        if (writeStatus != BluetoothGatt.GATT_SUCCESS) {
            pending.remove(opId)
            val err = if (writeStatus == null) BleError.TIMEOUT else BleError.PROTOCOL_ERROR
            return BleResult(false, null, null, err, "GATT write status=$writeStatus")
        }
        val remainingMs = cfg.opTimeoutMs - (SystemClock.elapsedRealtimeNanos() - t0) / 1_000_000
        val got = withTimeoutOrNull(remainingMs.coerceAtLeast(1)) { ack.await() }
        pending.remove(opId)
        return when {
            got == null -> BleResult(false, null, null, BleError.TIMEOUT, "no device acknowledgement")
            got.second < 0 -> BleResult(false, null, null, BleError.LINK_LOST)
            !got.first.second -> BleResult(false, null, null, BleError.REJECTED, "device status not ok")
            else -> BleResult(true, got.first.third, got.second - t0, BleError.NONE)
        }
    }

    /** Android allows one outstanding GATT request: serialise, then wait for its callback status. */
    private suspend fun gattRequest(timeoutMs: Long = 5_000, start: (BluetoothGatt) -> Boolean): Int? = gattLock.withLock {
        val g = gatt ?: return@withLock null
        val d = CompletableDeferred<Int>().also { gattOp = it }
        if (!start(g)) return@withLock null
        withTimeoutOrNull(timeoutMs) { d.await() }.also { gattOp = null }
    }

    private fun fail(g: BluetoothGatt): Boolean {
        g.close()
        gatt = null
        return false
    }

    private fun failPending() {
        pending.values.forEach { it.complete(Triple("", false, null) to -1L) }
        pending.clear()
    }

    @Suppress("DEPRECATION")
    private fun writeCharacteristic(g: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(ch, value, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothGatt.GATT_SUCCESS
        } else {
            ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            ch.value = value
            g.writeCharacteristic(ch)
        }

    @Suppress("DEPRECATION")
    private fun writeDescriptor(g: BluetoothGatt, d: BluetoothGattDescriptor, value: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(d, value) == BluetoothGatt.GATT_SUCCESS
        } else {
            d.value = value
            g.writeDescriptor(d)
        }

    private fun onAck(value: ByteArray, tNs: Long) {
        val ack = BleWire.decodeAck(value) ?: return
        pending.remove(ack.first)?.complete(ack to tNs) // unknown or duplicate ids are ignored
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            connectWaiter?.complete(newState)
            if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                connected = false
                gattOp?.complete(-1)
                failPending()
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) { gattOp?.complete(status) }
        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) { gattOp?.complete(status) }
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) { gattOp?.complete(status) }
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) { gattOp?.complete(status) }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            val t = SystemClock.elapsedRealtimeNanos()
            if (c.uuid == cfg.responseCharUuid) onAck(value, t)
        }

        @Deprecated("API < 33")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
            val t = SystemClock.elapsedRealtimeNanos()
            if (c.uuid == cfg.responseCharUuid) onAck(c.value ?: ByteArray(0), t)
        }
    }

    companion object {
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
