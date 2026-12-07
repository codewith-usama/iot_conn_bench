package com.thesis.iotconnbench.platform.paths

import android.content.Context
import com.thesis.iotconnbench.core.domain.AdapterEvents
import com.thesis.iotconnbench.core.domain.ConnectivityAdapter
import com.thesis.iotconnbench.core.domain.MonotonicClock
import com.thesis.iotconnbench.core.domain.ProtocolType
import com.thesis.iotconnbench.platform.matter.MatterControl

/**
 * SOFTWARE-IN-THE-LOOP build (-PsilMode=true). Every adapter reports ExecutionMode.SIMULATED:
 *  - BLE and Matter: [SimulatedPathAdapter] (no radio, seeded latency model).
 *  - MQTT v5: the REAL HiveMQ client and a real Mosquitto broker, talking to a Python device
 *    simulator (tools/sil/mqtt_device_sim.py); wrapped so records are labelled SIMULATED and the
 *    same impairment profile is applied as on the other paths.
 * Results from this build are harness-validation data, never physical benchmark evidence.
 */
object PathFactory {
    const val SIL = true

    private val sims by lazy { mutableListOf<SimulatedPathAdapter>() }
    private val wrappers = mutableListOf<SilMqttWrapper>()

    fun ble(context: Context, clock: MonotonicClock, events: AdapterEvents): ConnectivityAdapter =
        SimulatedPathAdapter(ProtocolType.BLE, clock, events).also { sims += it }

    fun mqtt(real: ConnectivityAdapter, clock: MonotonicClock): ConnectivityAdapter =
        SilMqttWrapper(real, clock).also { wrappers += it }

    fun matter(context: Context, clock: MonotonicClock, events: AdapterEvents): MatterControl =
        SimulatedPathAdapter(ProtocolType.MATTER, clock, events).also { sims += it }

    // ---- E7 (SIL only): access to the same adapter instances the app registered ----
    fun sim(protocol: ProtocolType): SimulatedPathAdapter = sims.first { it.protocol == protocol }

    fun mqttWrapper(): SilMqttWrapper = wrappers.single()

    fun all(): List<ConnectivityAdapter> = listOf(sim(ProtocolType.BLE), mqttWrapper(), sim(ProtocolType.MATTER))

    /**
     * Selects the impairment profile from the run's condition labels: the first label starting
     * with "sil_" (see tools/sil/profiles.json). No sil_ label = sil_baseline. Unknown sil_ label =
     * the run is rejected, so a label can never claim an impairment that was not injected.
     *
     * Seeding: effective seed = profile seed (profiles.json seed + profile name hash) + the run's
     * ExperimentConfig.randomSeed, so replicates with different randomSeed values get different but
     * reproducible injected draws. The seeds are recorded in the run's adapter metadata
     * (sil.seed.profile / sil.seed.run / sil.seed.effective, sil.<PATH>.rng_seed).
     */
    fun applyConditions(labels: List<String>, randomSeed: Long) {
        val name = labels.firstOrNull { it.startsWith("sil_") } ?: "sil_baseline"
        val base = SilProfiles.get(name)
            ?: throw IllegalArgumentException("Unknown SIL profile '$name'. Known: ${SilProfiles.names().joinToString()}")
        val profile = base.copy(seed = base.seed + randomSeed, profileSeed = base.seed, runSeed = randomSeed)
        SilProfiles.active = profile
        sims.forEach { it.reset(profile) }
        wrappers.forEach { it.reset(profile) }
    }
}
