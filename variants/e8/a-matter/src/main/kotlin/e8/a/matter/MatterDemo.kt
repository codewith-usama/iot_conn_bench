package e8.a.matter

import android.content.Context
import android.os.SystemClock
import chip.devicecontroller.ChipClusters
import chip.devicecontroller.ChipDeviceController
import chip.devicecontroller.ControllerParams
import chip.devicecontroller.GetConnectedDeviceCallbackJni
import chip.platform.AndroidBleManager
import chip.platform.AndroidChipPlatform
import chip.platform.ChipMdnsCallbackImpl
import chip.platform.DiagnosticDataProviderImpl
import chip.platform.NsdManagerServiceBrowser
import chip.platform.NsdManagerServiceResolver
import chip.platform.PreferencesConfigurationManager
import chip.platform.PreferencesKeyValueStoreManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * E8 variant (a), Matter: fixed single-path demo that calls the connectedhomeip Android controller
 * directly (no ConnectivityAdapter, no registry, no selector). Demo: connect (CASE session to an
 * already-commissioned node), WRITE_STATE (invoke OnOff On/Off), READ_STATE (read OnOff attribute).
 */
data class MatterDemoConfig(
    val nodeId: Long,
    val endpointId: Int = 1,
    val opTimeoutMs: Long = 1_000,
    val sessionTimeoutMs: Long = 10_000,
)

enum class MatterError { NONE, TIMEOUT, NOT_CONNECTED, REJECTED }

data class MatterResult(val success: Boolean, val value: Long?, val rttNs: Long?, val error: MatterError, val detail: String = "")

/** Maps the controller's error text to a failure kind; pure so it is JVM-testable. */
object MatterErrors {
    fun classify(e: Exception): MatterError =
        if ((e.message ?: "").contains("timeout", ignoreCase = true)) MatterError.TIMEOUT else MatterError.REJECTED
}

class MatterDemo(private val context: Context, private val cfg: MatterDemoConfig) {
    private var controller: ChipDeviceController? = null
    @Volatile private var connected = false

    suspend fun connect(): Boolean {
        val ctrl = controller ?: startController().also { controller = it }
        connected = devicePointer(ctrl) != null
        return connected
    }

    suspend fun writeState(value: Long): MatterResult {
        val cluster = cluster() ?: return MatterResult(false, null, null, MatterError.NOT_CONNECTED)
        val done = CompletableDeferred<Result<Long>>()
        val cb = object : ChipClusters.DefaultClusterCallback {
            override fun onSuccess() { done.complete(Result.success(SystemClock.elapsedRealtimeNanos())) }
            override fun onError(error: Exception) { done.complete(Result.failure(error)) }
        }
        val t0 = SystemClock.elapsedRealtimeNanos()
        if (value != 0L) cluster.on(cb) else cluster.off(cb)
        return finish(t0, done) { null } // an invoke response carries no state value
    }

    suspend fun toggleState(): MatterResult {
        val cluster = cluster() ?: return MatterResult(false, null, null, MatterError.NOT_CONNECTED)
        val done = CompletableDeferred<Result<Long>>()
        val t0 = SystemClock.elapsedRealtimeNanos()
        cluster.toggle(object : ChipClusters.DefaultClusterCallback {
            override fun onSuccess() { done.complete(Result.success(SystemClock.elapsedRealtimeNanos())) }
            override fun onError(error: Exception) { done.complete(Result.failure(error)) }
        })
        return finish(t0, done) { null }
    }

    suspend fun readState(): MatterResult {
        val cluster = cluster() ?: return MatterResult(false, null, null, MatterError.NOT_CONNECTED)
        val done = CompletableDeferred<Result<Long>>()
        var state: Long? = null
        val t0 = SystemClock.elapsedRealtimeNanos()
        cluster.readOnOffAttribute(object : ChipClusters.BooleanAttributeCallback {
            override fun onSuccess(value: Boolean) {
                state = if (value) 1L else 0L
                done.complete(Result.success(SystemClock.elapsedRealtimeNanos()))
            }
            override fun onError(error: Exception) { done.complete(Result.failure(error)) }
        })
        return finish(t0, done) { state }
    }

    fun disconnect() { connected = false }

    private suspend fun cluster(): ChipClusters.OnOffCluster? {
        val ctrl = controller
        if (!connected || ctrl == null) return null
        val ptr = devicePointer(ctrl) ?: run { connected = false; return null }
        return ChipClusters.OnOffCluster(ptr, cfg.endpointId)
    }

    private suspend fun finish(t0: Long, done: CompletableDeferred<Result<Long>>, value: () -> Long?): MatterResult {
        val r = withTimeoutOrNull(cfg.opTimeoutMs) { done.await() }
            ?: return MatterResult(false, null, null, MatterError.TIMEOUT, "interaction timeout")
        return r.fold(
            onSuccess = { tEnd -> MatterResult(true, value(), tEnd - t0, MatterError.NONE) },
            onFailure = { e -> MatterResult(false, null, null, MatterErrors.classify(e as Exception), e.message ?: "") },
        )
    }

    private suspend fun devicePointer(ctrl: ChipDeviceController): Long? {
        val d = CompletableDeferred<Long?>()
        ctrl.getConnectedDevicePointer(cfg.nodeId, object : GetConnectedDeviceCallbackJni.GetConnectedDeviceCallback {
            override fun onDeviceConnected(devicePointer: Long) { d.complete(devicePointer) }
            override fun onConnectionFailure(nodeId: Long, error: Exception) { d.complete(null) }
        })
        return withTimeoutOrNull(cfg.sessionTimeoutMs) { d.await() }
    }

    private fun startController(): ChipDeviceController {
        ChipDeviceController.loadJni()
        AndroidChipPlatform(
            AndroidBleManager(),
            PreferencesKeyValueStoreManager(context),
            PreferencesConfigurationManager(context),
            NsdManagerServiceResolver(context),
            NsdManagerServiceBrowser(context),
            ChipMdnsCallbackImpl(),
            DiagnosticDataProviderImpl(context),
        )
        return ChipDeviceController(ControllerParams.newBuilder().setControllerVendorId(TEST_VENDOR_ID).build())
    }

    companion object {
        const val TEST_VENDOR_ID = 0xFFF1
    }
}
