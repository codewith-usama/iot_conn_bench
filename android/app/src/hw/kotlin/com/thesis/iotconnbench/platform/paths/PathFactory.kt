package com.thesis.iotconnbench.platform.paths

import android.content.Context
import com.thesis.iotconnbench.core.domain.AdapterEvents
import com.thesis.iotconnbench.core.domain.ConnectivityAdapter
import com.thesis.iotconnbench.core.domain.MonotonicClock
import com.thesis.iotconnbench.platform.ble.BleGattAdapter
import com.thesis.iotconnbench.platform.matter.MatterControl
import com.thesis.iotconnbench.platform.matter.MatterFactory

/**
 * HARDWARE build (default, -PsilMode=false): real adapters only. This source set contains no
 * simulation code; the SIL variant lives in src/sil and is never compiled into this build.
 */
object PathFactory {
    const val SIL = false

    fun ble(context: Context, clock: MonotonicClock, events: AdapterEvents): ConnectivityAdapter =
        BleGattAdapter(context, clock, events)

    fun mqtt(real: ConnectivityAdapter, clock: MonotonicClock): ConnectivityAdapter = real

    fun matter(context: Context, clock: MonotonicClock, events: AdapterEvents): MatterControl =
        MatterFactory.create(context, clock, events)

    /** Hardware builds never inject impairments; condition labels are operator annotations only. */
    @Suppress("UNUSED_PARAMETER")
    fun applyConditions(labels: List<String>, randomSeed: Long) {}
}
