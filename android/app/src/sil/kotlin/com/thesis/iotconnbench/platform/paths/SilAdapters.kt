package com.thesis.iotconnbench.platform.paths

import com.thesis.iotconnbench.core.domain.AdapterCapabilities
import com.thesis.iotconnbench.core.domain.AdapterConfig
import com.thesis.iotconnbench.core.domain.AdapterEvents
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
import com.thesis.iotconnbench.platform.matter.BleWifiCommissioning
import com.thesis.iotconnbench.platform.matter.CommissioningResult
import com.thesis.iotconnbench.platform.matter.MatterControl
import com.thesis.iotconnbench.platform.matter.OnNetworkCommissioning
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.random.Random

/**
 * SIMULATED BLE or Matter path for the SIL build. No radio, no Matter stack: each operation waits
 * for a seeded log-normal latency (base parameters in profiles.json) plus the active impairment
 * profile, using real elapsed time so the runner's timeout and timing code are exercised exactly
 * as on hardware. Implements MatterControl so it can stand in for the Matter controller; for BLE
 * the extra methods are unused.
 */
class SimulatedPathAdapter(
    override val protocol: ProtocolType,
    private val clock: MonotonicClock,
    private val events: AdapterEvents,
) : MatterControl {

    override val capabilities = AdapterCapabilities(
        protocol = protocol,
        executionMode = ExecutionMode.SIMULATED,
        supportedOperations = setOf(OperationType.READ_STATE, OperationType.WRITE_STATE),
        supportsSubscriptions = false,
        supportsPayloadPadding = false,
        requiresCommissioning = false,
        knownLimitations = listOf(
            "SIL SIMULATED $protocol path: no radio or protocol stack is involved",
            "latency = seeded log-normal base model + injected profile; parameters are assumptions, not measurements",
            "loss/outage are modelled as no response until timeout",
        ),
        adapterVersion = "sil-sim-1",
    )

    private val state = MutableStateFlow(ConnectionState.DISCONNECTED)
    private var deviceValue = 0L
    private var profile: SilProfile = SilProfiles.get("sil_baseline")!!
    private var rnd = Random(profile.seed + protocol.ordinal)

    private fun streamSeed(p: SilProfile) = p.seed + protocol.ordinal * 7919L

    fun reset(p: SilProfile) {
        profile = p
        rnd = Random(streamSeed(p))
    }

    override fun observeState(): StateFlow<ConnectionState> = state
    override fun configMetadata() = mapOf(
        "sil.${protocol.name}.mode" to "SIMULATED",
        "sil.${protocol.name}.base_latency" to SilProfiles.baseLatency(protocol).toString(),
        "sil.profile" to profile.name,
        "sil.${protocol.name}.rng_seed" to streamSeed(profile).toString(),
    ) + profile.seedMetadata()
    override suspend fun initialize(config: AdapterConfig) {}
    override suspend fun discover(timeoutMs: Long) = listOf(
        DeviceDescriptor("sil-device", "SIL simulated device", setOf(protocol), address = "sil://${protocol.name.lowercase()}"),
    )

    override suspend fun connect(device: DeviceDescriptor): ConnectReport {
        state.value = ConnectionState.CONNECTING
        val t0 = clock.nowNs()
        delay(50)
        state.value = ConnectionState.CONNECTED
        return ConnectReport(mapOf("sil_connect" to clock.nowNs() - t0), mapOf("sil" to "simulated connect"))
    }

    override suspend fun disconnect() { state.value = ConnectionState.DISCONNECTED }

    override suspend fun execute(request: OperationRequest): OperationResult {
        val d = SilProfiles.decide(profile, protocol, request.sequence, rnd)
        val (median, sigma) = SilProfiles.baseLatency(protocol)
        val base = SilProfiles.lognormalMs(median, sigma, rnd)
        val diag = mapOf(
            "sil.profile" to profile.name, "sil.base_ms" to "%.2f".format(base),
            "sil.injected_ms" to d.injectedMs.toString(), "sil.drop" to d.drop.toString(), "sil.outage" to d.outage.toString(),
        )
        val t0 = clock.nowNs()
        if (d.outage || d.drop) {
            delay(request.timeoutMs)
            return OperationResult.failure(request, ErrorCategory.TIMEOUT, t0, clock.nowNs(),
                if (d.outage) "SIL injected outage" else "SIL injected loss", diag)
        }
        delay((base + d.injectedMs).toLong())
        if (request.type == OperationType.WRITE_STATE) request.payload.value?.let { deviceValue = it }
        return OperationResult(
            operationId = request.operationId, protocol = protocol, success = true,
            errorCategory = ErrorCategory.NONE, tStartNs = t0, tEndNs = clock.nowNs(),
            responseValue = deviceValue, diagnostics = diag,
        )
    }

    override fun controllerStatus(): Map<String, Any?> = mapOf(
        "available" to true, "mode" to "SIL_SIMULATED", "reason" to "SIL build: simulated Matter path, no controller",
    )
    override suspend fun commissionOnNetwork(params: OnNetworkCommissioning) =
        CommissioningResult(true, params.nodeId, emptyMap(), "SIL simulated: no commissioning performed")
    override suspend fun commissionBleWifi(params: BleWifiCommissioning) =
        CommissioningResult(true, params.nodeId, emptyMap(), "SIL simulated: no commissioning performed")
    override suspend fun dispose() {}
}

/**
 * Wraps the REAL MQTT v5 adapter in the SIL build. The broker and client are real; the device is
 * the Python simulator, so records are labelled SIMULATED. The active profile is applied here so
 * all three paths see the same impairment definition: injected delay is added before the real
 * publish and counted in the RTT (t_start is taken before it); loss/outage = no publish, TIMEOUT.
 */
class SilMqttWrapper(private val inner: ConnectivityAdapter, private val clock: MonotonicClock) : ConnectivityAdapter by inner {
    override val capabilities: AdapterCapabilities = inner.capabilities.copy(
        executionMode = ExecutionMode.SIMULATED,
        knownLimitations = inner.capabilities.knownLimitations + listOf(
            "SIL: real MQTT v5 client + Mosquitto, device is tools/sil/mqtt_device_sim.py",
            "SIL: injected delay added before publish; loss/outage = not published, TIMEOUT",
        ),
        adapterVersion = inner.capabilities.adapterVersion + "+sil",
    )

    private var profile: SilProfile = SilProfiles.get("sil_baseline")!!
    private var rnd = Random(profile.seed + 1)

    private fun streamSeed(p: SilProfile) = p.seed + ProtocolType.MQTT_V5.ordinal * 7919L

    fun reset(p: SilProfile) {
        profile = p
        rnd = Random(streamSeed(p))
    }

    override fun configMetadata() = inner.configMetadata() + mapOf(
        "sil.MQTT_V5.mode" to "SIMULATED device", "sil.profile" to profile.name,
        "sil.MQTT_V5.rng_seed" to streamSeed(profile).toString(),
    ) + profile.seedMetadata()

    override suspend fun execute(request: OperationRequest): OperationResult {
        val d = SilProfiles.decide(profile, ProtocolType.MQTT_V5, request.sequence, rnd)
        val diag = mapOf(
            "sil.profile" to profile.name, "sil.injected_ms" to d.injectedMs.toString(),
            "sil.drop" to d.drop.toString(), "sil.outage" to d.outage.toString(),
        )
        val t0 = clock.nowNs()
        if (d.outage || d.drop) {
            delay(request.timeoutMs)
            return OperationResult.failure(request, ErrorCategory.TIMEOUT, t0, clock.nowNs(),
                if (d.outage) "SIL injected outage" else "SIL injected loss", diag)
        }
        val remaining = request.timeoutMs - d.injectedMs
        if (remaining <= 0) {
            delay(request.timeoutMs)
            return OperationResult.failure(request, ErrorCategory.TIMEOUT, t0, clock.nowNs(), "SIL injected delay exceeds timeout", diag)
        }
        if (d.injectedMs > 0) delay(d.injectedMs)
        // The real publish gets only the time left, so the whole op still respects timeoutMs.
        val r = inner.execute(request.copy(timeoutMs = remaining))
        return r.copy(tStartNs = t0, diagnostics = r.diagnostics + diag)
    }
}
