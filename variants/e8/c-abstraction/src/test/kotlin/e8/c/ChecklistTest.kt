package e8.c

import com.thesis.iotconnbench.core.contract.CodecConfig
import com.thesis.iotconnbench.core.contract.TemplatePayloadCodec
import com.thesis.iotconnbench.core.domain.AdapterCapabilities
import com.thesis.iotconnbench.core.domain.AdapterConfig
import com.thesis.iotconnbench.core.domain.AdapterRegistry
import com.thesis.iotconnbench.core.domain.ConnectReport
import com.thesis.iotconnbench.core.domain.ConnectionState
import com.thesis.iotconnbench.core.domain.ConnectivityAdapter
import com.thesis.iotconnbench.core.domain.DeviceDescriptor
import com.thesis.iotconnbench.core.domain.ErrorCategory
import com.thesis.iotconnbench.core.domain.ExecutionMode
import com.thesis.iotconnbench.core.domain.JvmMonotonicClock
import com.thesis.iotconnbench.core.domain.LogicalPayload
import com.thesis.iotconnbench.core.domain.OperationRequest
import com.thesis.iotconnbench.core.domain.OperationResult
import com.thesis.iotconnbench.core.domain.OperationType
import com.thesis.iotconnbench.core.domain.ProtocolType
import com.thesis.iotconnbench.core.domain.ProtocolType.BLE
import com.thesis.iotconnbench.core.domain.ProtocolType.MATTER
import com.thesis.iotconnbench.core.domain.ProtocolType.MQTT_V5
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** E8 checklist W1-W5 (wire format, via the shared codec) and F1-F4 (failover, via the policy) for variant (c). */
class ChecklistTest {
    private val codec = TemplatePayloadCodec(
        CodecConfig(
            writeTemplate = """{"id":"{op_id}","op":"{op}","v":{value}}""",
            readTemplate = """{"id":"{op_id}","op":"{op}"}""",
            ackOpIdField = "id", ackStatusField = "st", ackOkValue = "ok", ackValueField = "v",
        ),
    )

    @Test fun encodesWriteWithIdOpAndValue() = assertEquals(
        """{"id":"op-1","op":"WRITE_STATE","v":1}""",
        codec.encode("op-1", OperationType.WRITE_STATE, LogicalPayload(1L)).toString(Charsets.UTF_8),
    )

    @Test fun encodesReadWithoutValue() = assertEquals(
        """{"id":"op-2","op":"READ_STATE"}""",
        codec.encode("op-2", OperationType.READ_STATE, LogicalPayload()).toString(Charsets.UTF_8),
    )

    @Test fun decodesOkAckWithValue() {
        val ack = codec.decodeAck("""{"id":"op-1","st":"ok","v":1}""".toByteArray())!!
        assertEquals("op-1", ack.operationId); assertTrue(ack.ok); assertEquals(1L, ack.value)
    }

    @Test fun decodesRejectedAck() {
        val ack = codec.decodeAck("""{"id":"op-1","st":"err"}""".toByteArray())!!
        assertFalse(ack.ok); assertNull(ack.value)
    }

    @Test fun garbageIsNotAnAck() = assertNull(codec.decodeAck("not json".toByteArray()))

    // ---- F1-F4 through the demo, with fake adapters behind the common contract ----
    private class Fake(override val protocol: ProtocolType, var ok: Boolean = true, up: Boolean = true) : ConnectivityAdapter {
        val state = MutableStateFlow(if (up) ConnectionState.CONNECTED else ConnectionState.DISCONNECTED)
        override val capabilities = AdapterCapabilities(protocol, ExecutionMode.SIMULATED, emptySet(), false, false, false, emptyList(), "fake")
        override suspend fun initialize(config: AdapterConfig) {}
        override suspend fun discover(timeoutMs: Long) = emptyList<DeviceDescriptor>()
        override suspend fun connect(device: DeviceDescriptor) = ConnectReport(emptyMap())
        override suspend fun disconnect() {}
        override suspend fun execute(request: OperationRequest) =
            if (ok) OperationResult(request.operationId, protocol, true, ErrorCategory.NONE, 0, 1, 1L)
            else OperationResult.failure(request, ErrorCategory.TIMEOUT, 0, 1, "fake failure")
        override fun observeState() = state
        override fun configMetadata() = emptyMap<String, String>()
        override suspend fun dispose() {}
    }

    private fun demo(vararg fakes: Fake) = AbstractionDemo.multipath(
        AdapterRegistry().apply { fakes.forEach { register(it) } }, JvmMonotonicClock, listOf(BLE, MQTT_V5, MATTER),
    )

    @Test fun movesToNextPathAfterFailure() = runBlocking {
        val d = demo(Fake(BLE, ok = false), Fake(MQTT_V5), Fake(MATTER))
        assertEquals(BLE, d.writeState(1).protocol)
        assertEquals(MQTT_V5, d.writeState(1).protocol)
    }

    @Test fun skipsPathThatIsDown() = runBlocking {
        val d = demo(Fake(BLE, ok = false), Fake(MQTT_V5, up = false), Fake(MATTER))
        d.writeState(1)
        assertEquals(MATTER, d.writeState(1).protocol)
    }

    @Test fun staysWhenOnlyFailedPathIsUp() = runBlocking {
        val d = demo(Fake(BLE, ok = false), Fake(MQTT_V5, up = false), Fake(MATTER, up = false))
        d.writeState(1)
        assertEquals(BLE, d.writeState(1).protocol)
    }

    @Test fun failsOverToStubAdapter() = runBlocking {
        val stub = com.thesis.iotconnbench.platform.stub.StubAdapter(JvmMonotonicClock)
        stub.connect(DeviceDescriptor("stub", "stub", setOf(ProtocolType.STUB)))
        val d = AbstractionDemo.multipath(
            AdapterRegistry().apply { register(Fake(BLE, ok = false)); register(stub) }, JvmMonotonicClock, listOf(BLE, ProtocolType.STUB),
        )
        d.writeState(1)
        assertEquals(ProtocolType.STUB, d.writeState(1).protocol)
    }

    @Test fun noPathWhenNothingIsUp() = runBlocking {
        val r = demo(Fake(BLE, up = false), Fake(MQTT_V5, up = false), Fake(MATTER, up = false)).writeState(1)
        assertEquals(ErrorCategory.NOT_CONNECTED, r.errorCategory)
    }
}
