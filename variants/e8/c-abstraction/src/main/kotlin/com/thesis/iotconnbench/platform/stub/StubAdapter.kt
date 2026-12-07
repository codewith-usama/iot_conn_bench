package com.thesis.iotconnbench.platform.stub

import com.thesis.iotconnbench.core.domain.AdapterCapabilities
import com.thesis.iotconnbench.core.domain.AdapterConfig
import com.thesis.iotconnbench.core.domain.ConnectReport
import com.thesis.iotconnbench.core.domain.ConnectionState
import com.thesis.iotconnbench.core.domain.ConnectivityAdapter
import com.thesis.iotconnbench.core.domain.DeviceDescriptor
import com.thesis.iotconnbench.core.domain.ErrorCategory
import com.thesis.iotconnbench.core.domain.ExecutionMode
import com.thesis.iotconnbench.core.domain.MonotonicClock
import com.thesis.iotconnbench.core.domain.OperationRequest
import com.thesis.iotconnbench.core.domain.OperationResult
import com.thesis.iotconnbench.core.domain.OperationType
import com.thesis.iotconnbench.core.domain.ProtocolType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Fourth path: in-memory STUB adapter behind the common contract (no transport). */
class StubAdapter(private val clock: MonotonicClock) : ConnectivityAdapter {
    override val protocol = ProtocolType.STUB
    override val capabilities = AdapterCapabilities(
        protocol = ProtocolType.STUB,
        executionMode = ExecutionMode.SIMULATED,
        supportedOperations = setOf(OperationType.READ_STATE, OperationType.WRITE_STATE),
        supportsSubscriptions = false,
        supportsPayloadPadding = false,
        requiresCommissioning = false,
        knownLimitations = listOf("in-memory stub; no transport"),
        adapterVersion = "stub-1",
    )
    private val state = MutableStateFlow(ConnectionState.DISCONNECTED)
    private var value = 0L

    override suspend fun initialize(config: AdapterConfig) {}
    override suspend fun discover(timeoutMs: Long) = listOf(DeviceDescriptor("stub", "Stub device", setOf(ProtocolType.STUB)))
    override suspend fun connect(device: DeviceDescriptor): ConnectReport {
        state.value = ConnectionState.CONNECTED
        return ConnectReport(emptyMap())
    }
    override suspend fun disconnect() { state.value = ConnectionState.DISCONNECTED }

    override suspend fun execute(request: OperationRequest): OperationResult {
        val t0 = clock.nowNs()
        if (state.value != ConnectionState.CONNECTED) return OperationResult.failure(request, ErrorCategory.NOT_CONNECTED, t0, t0, "not connected")
        if (request.type == OperationType.WRITE_STATE) value = request.payload.value ?: 0L
        val t1 = clock.nowNs()
        return OperationResult(request.operationId, ProtocolType.STUB, true, ErrorCategory.NONE, t0, t1,
            responseValue = if (request.type == OperationType.READ_STATE) value else null)
    }

    override fun observeState(): StateFlow<ConnectionState> = state
    override fun configMetadata() = mapOf("stub.version" to "stub-1")
    override suspend fun dispose() {}
}
