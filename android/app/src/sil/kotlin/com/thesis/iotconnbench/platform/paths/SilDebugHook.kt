package com.thesis.iotconnbench.platform.paths

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.util.Base64
import android.util.Log
import com.thesis.iotconnbench.BuildConfig
import com.thesis.iotconnbench.core.util.Json
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import java.io.File

/**
 * SIL + DEBUG ONLY automation hook (not compiled into hardware builds; inert in release builds).
 *
 * Lets a host script drive the app with adb instead of screen taps, through exactly the same
 * method-channel handler the Flutter UI uses (same validation, same runner, same export):
 *
 *   adb shell am broadcast -a com.thesis.iotconnbench.SIL_CMD -p com.thesis.iotconnbench \
 *       --es id <reqId> --es method <channelMethod> --es b64 <base64 of JSON args>
 *
 * The result is written to <external files>/sil_hook/<reqId>.json as
 * {"ok":true,"value":...} or {"ok":false,"code":...,"message":...}. Driver: tools/sil/sil_driver.py.
 */
object SilDebugHook {
    private const val ACTION = "com.thesis.iotconnbench.SIL_CMD"
    private const val TAG = "SILHOOK"

    fun register(activity: Activity, handler: () -> MethodChannel.MethodCallHandler?): BroadcastReceiver? {
        if (!BuildConfig.DEBUG) return null
        val outDir = File(activity.getExternalFilesDir(null), "sil_hook").apply { mkdirs() }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val id = intent.getStringExtra("id") ?: return
                val method = intent.getStringExtra("method") ?: return
                val b64 = intent.getStringExtra("b64")
                fun reply(map: Map<String, Any?>) {
                    File(outDir, "$id.json.tmp").apply { writeText(Json.write(map)); renameTo(File(outDir, "$id.json")) }
                    Log.i(TAG, "$id $method -> ok=${map["ok"]}")
                }
                @Suppress("UNCHECKED_CAST")
                val args = try {
                    if (b64.isNullOrEmpty()) emptyMap() else Json.parse(String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)) as Map<String, Any?>
                } catch (e: Exception) { reply(mapOf("ok" to false, "code" to "BAD_ARGS", "message" to e.toString())); return }
                if (method.startsWith("e7.")) { // E7 harness (SIL only): handled here, not by the UI channel
                    reply(try { mapOf("ok" to true, "value" to E7Harness.handle(context, method, args)) }
                    catch (e: Exception) { mapOf("ok" to false, "code" to "E7", "message" to e.toString()) })
                    return
                }
                val h = handler() ?: run { reply(mapOf("ok" to false, "code" to "NO_CHANNEL", "message" to "Flutter engine not attached")); return }
                h.onMethodCall(MethodCall(method, args), object : MethodChannel.Result {
                    override fun success(result: Any?) = reply(mapOf("ok" to true, "value" to result))
                    override fun error(code: String, message: String?, details: Any?) = reply(mapOf("ok" to false, "code" to code, "message" to message))
                    override fun notImplemented() = reply(mapOf("ok" to false, "code" to "NOT_IMPLEMENTED", "message" to method))
                })
            }
        }
        val filter = IntentFilter(ACTION)
        if (Build.VERSION.SDK_INT >= 33) activity.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        else @Suppress("UnspecifiedRegisterReceiverFlag") activity.registerReceiver(receiver, filter)
        Log.i(TAG, "SIL debug hook registered (action $ACTION, results in $outDir)")
        return receiver
    }
}
