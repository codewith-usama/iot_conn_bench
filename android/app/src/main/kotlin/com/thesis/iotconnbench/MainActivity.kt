package com.thesis.iotconnbench

import android.content.BroadcastReceiver
import android.content.Intent
import com.thesis.iotconnbench.platform.bridge.ResearchChannel
import com.thesis.iotconnbench.platform.paths.SilDebugHook
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine

class MainActivity : FlutterActivity() {
    private var channel: ResearchChannel? = null
    private var silHook: BroadcastReceiver? = null

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        channel = ResearchChannel(this, flutterEngine.dartExecutor.binaryMessenger)
        // SIL debug builds only (no-op in hardware builds): adb automation through the same channel handler.
        if (silHook == null) silHook = SilDebugHook.register(this) { channel }
    }

    override fun cleanUpFlutterEngine(flutterEngine: FlutterEngine) {
        silHook?.let { runCatching { unregisterReceiver(it) } }
        silHook = null
        channel?.dispose()
        channel = null
        super.cleanUpFlutterEngine(flutterEngine)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (channel?.onRequestPermissionsResult(requestCode, grantResults) != true) {
            super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        }
    }

    @Deprecated("FlutterActivity still routes results through onActivityResult")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (channel?.onActivityResult(requestCode, resultCode, data) != true) {
            @Suppress("DEPRECATION")
            super.onActivityResult(requestCode, resultCode, data)
        }
    }
}
