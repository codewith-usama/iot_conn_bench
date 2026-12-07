package e8.c

import com.thesis.iotconnbench.core.domain.AdapterRegistry
import com.thesis.iotconnbench.core.domain.DeviceDescriptor
import com.thesis.iotconnbench.core.domain.ErrorCategory
import com.thesis.iotconnbench.core.domain.LogicalPayload
import com.thesis.iotconnbench.core.domain.MonotonicClock
import com.thesis.iotconnbench.core.domain.OperationRequest
import com.thesis.iotconnbench.core.domain.OperationResult
import com.thesis.iotconnbench.core.domain.OperationType
import com.thesis.iotconnbench.core.domain.ProtocolType
import com.thesis.iotconnbench.core.select.FixedPolicy
import com.thesis.iotconnbench.core.select.NaiveFailoverPolicy
import com.thesis.iotconnbench.core.select.PathState
import com.thesis.iotconnbench.core.select.SelectionContext
import com.thesis.iotconnbench.core.select.SelectionPolicy
import java.util.UUID

/**
 * E8 variant (c): the E8 demo (connect, WRITE_STATE, READ_STATE, naive failover) written against the
 * app's abstraction: ConnectivityAdapter contract + AdapterRegistry + SelectionPolicy. The adapters,
 * codec, correlator and policy are the unchanged app sources snapshotted next to this file.
 * Single-path use = [FixedPolicy]; multipath = [NaiveFailoverPolicy] in priority order.
 */
class AbstractionDemo(
    private val registry: AdapterRegistry,
    private val clock: MonotonicClock,
    private val policy: SelectionPolicy,
    private val timeoutMs: Long = 1_000,
) {
    private var sequence = 0
    private var previous: ProtocolType? = null

    /** Connects every registered adapter; returns which paths came up. */
    suspend fun connect(devices: Map<ProtocolType, DeviceDescriptor>): Map<ProtocolType, Boolean> =
        registry.all().associate { a ->
            a.protocol to runCatching { a.connect(devices.getValue(a.protocol)) }.isSuccess
        }

    suspend fun writeState(value: Long): OperationResult = execute(OperationType.WRITE_STATE, value)

    suspend fun readState(): OperationResult = execute(OperationType.READ_STATE, null)

    suspend fun toggleState(): OperationResult = execute(OperationType.TOGGLE_STATE, null)

    private suspend fun execute(type: OperationType, value: Long?): OperationResult {
        val seq = sequence++
        val ctx = SelectionContext(
            sequence = seq,
            paths = registry.all().map { PathState(it.protocol, it.observeState().value, null, null, 0) },
            previousSelection = previous,
            nowNs = clock.nowNs(),
        )
        val target = policy.select(ctx).selected
        val req = OperationRequest(
            operationId = UUID.randomUUID().toString(), logicalDeviceId = "demo", type = type,
            payload = LogicalPayload(value), protocol = target ?: ProtocolType.BLE, timeoutMs = timeoutMs,
            sessionId = "demo", runId = "demo", sequence = seq, warmup = false,
        )
        if (target == null) {
            val t = clock.nowNs()
            return OperationResult.failure(req, ErrorCategory.NOT_CONNECTED, t, t, "no connected path")
        }
        val result = registry.require(target).execute(req)
        policy.onOutcome(target, result.success, result.rttNs)
        previous = target
        return result
    }

    companion object {
        fun singlePath(registry: AdapterRegistry, clock: MonotonicClock, protocol: ProtocolType) =
            AbstractionDemo(registry, clock, FixedPolicy(protocol))

        fun multipath(registry: AdapterRegistry, clock: MonotonicClock, priority: List<ProtocolType>) =
            AbstractionDemo(registry, clock, NaiveFailoverPolicy(priority))
    }
}
