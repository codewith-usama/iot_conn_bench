package com.thesis.iotconnbench.platform.paths

import android.app.Activity
import android.content.BroadcastReceiver
import io.flutter.plugin.common.MethodChannel

/** Hardware build: the SIL automation hook does not exist. Always a no-op. */
object SilDebugHook {
    @Suppress("UNUSED_PARAMETER")
    fun register(activity: Activity, handler: () -> MethodChannel.MethodCallHandler?): BroadcastReceiver? = null
}
