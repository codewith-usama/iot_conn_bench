package e8.a.mqtt

import android.os.SystemClock
import com.hivemq.client.mqtt.MqttClient
import com.hivemq.client.mqtt.datatypes.MqttQos
import com.hivemq.client.mqtt.mqtt5.Mqtt5AsyncClient
import com.hivemq.client.mqtt.mqtt5.message.connect.connack.Mqtt5ConnAckReasonCode
import com.hivemq.client.mqtt.mqtt5.message.publish.Mqtt5Publish
import com.hivemq.client.mqtt.mqtt5.message.subscribe.Mqtt5RetainHandling
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * E8 variant (a), MQTT v5: fixed single-path demo that calls the HiveMQ MQTT 5 client directly
 * (no ConnectivityAdapter, no registry, no selector). Demo: connect, WRITE_STATE, READ_STATE.
 * Completion = the device's ack on the ack topic, matched by op id (the broker PUBACK never completes).
 */
data class MqttDemoConfig(
    val host: String,
    val port: Int = 1883,
    val clientId: String,
    val commandTopic: String,
    val ackTopic: String,
    val qos: Int = 1,
    val opTimeoutMs: Long = 1_000,
)

enum class MqttError { NONE, TIMEOUT, NOT_CONNECTED, REJECTED, PROTOCOL_ERROR, LINK_LOST }

data class MqttResult(val success: Boolean, val value: Long?, val rttNs: Long?, val error: MqttError, val detail: String = "")

/** Device command/ack format (docs/DEVICE_CONTRACT.md); pure functions so they are JVM-testable. */
object MqttWire {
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

class MqttDemo(private val cfg: MqttDemoConfig) {
    private var client: Mqtt5AsyncClient? = null
    @Volatile private var connected = false
    private val pending = ConcurrentHashMap<String, CompletableDeferred<Pair<Triple<String, Boolean, Long?>, Long>>>()

    suspend fun connect(): Boolean {
        val c = MqttClient.builder().useMqttVersion5().identifier(cfg.clientId)
            .serverHost(cfg.host).serverPort(cfg.port)
            .addDisconnectedListener { connected = false; failPending() }
            .buildAsync()
        client = c
        val connAck = withTimeoutOrNull(15_000) { runCatching { c.connect().await() }.getOrNull() } ?: return false
        if (connAck.reasonCode != Mqtt5ConnAckReasonCode.SUCCESS) return false
        val subAck = withTimeoutOrNull(10_000) {
            runCatching {
                c.subscribeWith().topicFilter(cfg.ackTopic).qos(qos())
                    .retainHandling(Mqtt5RetainHandling.DO_NOT_SEND)
                    .callback { onAck(it) }
                    .send().await()
            }.getOrNull()
        } ?: return false
        if (subAck.reasonCodes.any { it.isError }) return false
        connected = true
        return true
    }

    suspend fun writeState(value: Long): MqttResult = command("WRITE_STATE", value)

    suspend fun readState(): MqttResult = command("READ_STATE", null)

    suspend fun toggleState(): MqttResult = command("TOGGLE_STATE", null)

    suspend fun disconnect() {
        connected = false
        runCatching { client?.disconnect()?.await() }
        failPending()
    }

    private suspend fun command(op: String, value: Long?): MqttResult {
        val c = client
        if (!connected || c == null) return MqttResult(false, null, null, MqttError.NOT_CONNECTED)
        val opId = UUID.randomUUID().toString()
        val ack = CompletableDeferred<Pair<Triple<String, Boolean, Long?>, Long>>().also { pending[opId] = it }
        val t0 = SystemClock.elapsedRealtimeNanos()
        val publish = c.publishWith().topic(cfg.commandTopic).qos(qos()).payload(MqttWire.encode(opId, op, value)).send()
        val got = withTimeoutOrNull(cfg.opTimeoutMs) { ack.await() }
        pending.remove(opId)
        val publishFailed = publish.isCompletedExceptionally || publish.getNow(null)?.error?.isPresent == true
        return when {
            got == null && publishFailed -> MqttResult(false, null, null, MqttError.PROTOCOL_ERROR, "publish rejected")
            got == null -> MqttResult(false, null, null, MqttError.TIMEOUT, "no device acknowledgement")
            got.second < 0 -> MqttResult(false, null, null, MqttError.LINK_LOST)
            !got.first.second -> MqttResult(false, null, null, MqttError.REJECTED, "device status not ok")
            else -> MqttResult(true, got.first.third, got.second - t0, MqttError.NONE)
        }
    }

    private fun onAck(p: Mqtt5Publish) {
        val t = SystemClock.elapsedRealtimeNanos()
        if (p.isRetain) return // stale state, never an acknowledgement
        val ack = MqttWire.decodeAck(p.payloadAsBytes) ?: return
        pending.remove(ack.first)?.complete(ack to t) // unknown or duplicate ids are ignored
    }

    private fun failPending() {
        pending.values.forEach { it.complete(Triple("", false, null) to -1L) }
        pending.clear()
    }

    private fun qos(): MqttQos = MqttQos.fromCode(cfg.qos) ?: MqttQos.AT_LEAST_ONCE
}
