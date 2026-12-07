package com.thesis.iotconnbench.platform.paths

import android.content.Context
import android.os.Debug
import android.os.Process
import com.thesis.iotconnbench.core.domain.AdapterRegistry
import com.thesis.iotconnbench.core.domain.ConnectionState
import com.thesis.iotconnbench.core.domain.ConnectivityAdapter
import com.thesis.iotconnbench.core.domain.LogicalPayload
import com.thesis.iotconnbench.core.domain.OperationRequest
import com.thesis.iotconnbench.core.domain.OperationResult
import com.thesis.iotconnbench.core.domain.OperationType
import com.thesis.iotconnbench.core.domain.ProtocolType
import com.thesis.iotconnbench.core.select.NaiveFailoverPolicy
import com.thesis.iotconnbench.core.select.PathState
import com.thesis.iotconnbench.core.select.SelectionContext
import com.thesis.iotconnbench.core.util.Json
import com.thesis.iotconnbench.platform.AndroidMonotonicClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.newSingleThreadContext
import java.io.File
import java.util.UUID

/**
 * E7 (RQ3) runtime abstraction overhead — SIL BUILD ONLY (src/sil; hardware builds contain none of it).
 * Reached only through the SIL debug adb hook (methods "e7.start" / "e7.status").
 *
 * One BLOCK = [ops] measured operations on one path in one call mode. Every operation is recorded with
 * its call_mode. The three modes differ ONLY in how the operation reaches the adapter:
 *   DIRECT                the harness calls the concrete SIL adapter instance (no registry, no interface)
 *   ABSTRACTION           AdapterRegistry.require(protocol) + ConnectivityAdapter interface call
 *   ABSTRACTION_SELECTOR  as ABSTRACTION, plus NaiveFailoverPolicy.select() / onOutcome() over all
 *                         registered paths (priority: target path first)
 * Request construction, the CONNECTED check, timeouts and inter-op delay are identical in all modes.
 *
 * Timing (monotonic, SystemClock.elapsedRealtimeNanos):
 *   call_ns      t_call_end - t_call_start, around the whole dispatch path (incl. lookup/selector)
 *   adapter_ns   the adapter's own tEnd - tStart (the benchmark RTT; cannot see dispatch cost)
 *   dispatch_ns  call_ns - adapter_ns: everything outside the adapter's measured interval
 *   decision_ns  around select() only (ABSTRACTION_SELECTOR)
 * Per block: process CPU (Process.getElapsedCpuTime), harness-thread CPU (Debug.threadCpuTimeNanos,
 * the harness runs on one dedicated thread), ART GC count, Java heap in use and PSS at block end.
 * Rows are buffered and written after the block, so file I/O never overlaps a measured operation.
 */
@OptIn(ExperimentalCoroutinesApi::class, kotlinx.coroutines.DelicateCoroutinesApi::class)
object E7Harness {
    enum class CallMode { DIRECT, ABSTRACTION, ABSTRACTION_SELECTOR }

    private val thread = newSingleThreadContext("e7-harness")
    private val scope = CoroutineScope(SupervisorJob() + thread)
    private val clock = AndroidMonotonicClock
    @Volatile private var job: Job? = null
    @Volatile private var status: Map<String, Any?> = mapOf("state" to "IDLE")

    fun handle(context: Context, method: String, args: Map<String, Any?>): Map<String, Any?> = when (method) {
        "e7.status" -> status
        "e7.start" -> start(context, args)
        else -> throw IllegalArgumentException("unknown E7 method $method")
    }

    @Suppress("UNCHECKED_CAST")
    private fun start(context: Context, args: Map<String, Any?>): Map<String, Any?> {
        check(job?.isActive != true) { "an E7 run is already in progress" }
        val label = args["label"] as String
        val seed = (args["seed"] as Number).toLong()
        val ops = (args["ops"] as Number).toInt()
        val timeoutMs = (args["timeoutMs"] as? Number)?.toLong() ?: 1_000
        val delayMs = (args["delayMs"] as? Number)?.toLong() ?: 100
        val blocks = (args["blocks"] as List<Map<String, Any?>>).map {
            ProtocolType.valueOf(it["protocol"] as String) to CallMode.valueOf(it["mode"] as String)
        }
        val outDir = File(context.getExternalFilesDir(null), "e7").apply { mkdirs() }
        status = mapOf("state" to "RUNNING", "label" to label, "block" to 0, "blocks" to blocks.size)
        job = scope.launch {
            try {
                PathFactory.applyConditions(listOf("sil_baseline"), seed)
                blocks.forEachIndexed { i, (protocol, mode) ->
                    status = status + mapOf("block" to i + 1, "protocol" to protocol.name, "mode" to mode.name)
                    runBlock(outDir, label, seed, i + 1, protocol, mode, ops, timeoutMs, delayMs)
                }
                status = status + ("state" to "DONE")
            } catch (e: Throwable) {
                status = status + mapOf("state" to "FAILED", "error" to e.toString())
            }
        }
        return mapOf("accepted" to true, "outDir" to outDir.absolutePath)
    }

    private suspend fun runBlock(
        outDir: File, label: String, seed: Long, blockNo: Int, protocol: ProtocolType, mode: CallMode,
        ops: Int, timeoutMs: Long, delayMs: Long,
    ) {
        // DIRECT holds the adapter as its concrete class, so the call is a direct (non-interface) call.
        val directSim: SimulatedPathAdapter? = if (protocol == ProtocolType.MQTT_V5) null else PathFactory.sim(protocol)
        val directMqtt: SilMqttWrapper? = if (protocol == ProtocolType.MQTT_V5) PathFactory.mqttWrapper() else null
        val registry = AdapterRegistry().apply { PathFactory.all().forEach { register(it) } }
        val priority = listOf(protocol) + ProtocolType.values().filter { it != protocol }
        val policy = NaiveFailoverPolicy(priority)
        val rows = StringBuilder(ops * 160)
        rows.append("label,seed,block,protocol,call_mode,seq,op_id,success,error,selected,t_call_start_ns,t_call_end_ns,call_ns,adapter_ns,dispatch_ns,decision_ns\n")

        val rt = Runtime.getRuntime()
        val gc0 = Debug.getRuntimeStat("art.gc.gc-count")?.toLongOrNull()
        val cpu0 = Process.getElapsedCpuTime()
        val thr0 = Debug.threadCpuTimeNanos()
        val wall0 = clock.nowNs()
        var failures = 0
        for (seq in 0 until ops) {
            val value = (seq % 2).toLong()
            var decisionNs = -1L
            var selected = protocol
            val tCall0 = clock.nowNs()
            val result: OperationResult = when (mode) {
                CallMode.DIRECT -> {
                    val req = request(protocol, seq, value, timeoutMs)
                    if (directSim != null) {
                        if (directSim.observeState().value != ConnectionState.CONNECTED) notConnected(req) else directSim.execute(req)
                    } else {
                        val m = directMqtt!!
                        if (m.observeState().value != ConnectionState.CONNECTED) notConnected(req) else m.execute(req)
                    }
                }
                CallMode.ABSTRACTION -> {
                    val a: ConnectivityAdapter = registry.require(protocol)
                    val req = request(protocol, seq, value, timeoutMs)
                    if (a.observeState().value != ConnectionState.CONNECTED) notConnected(req) else a.execute(req)
                }
                CallMode.ABSTRACTION_SELECTOR -> {
                    val ctx = SelectionContext(
                        sequence = seq,
                        paths = registry.all().map { PathState(it.protocol, it.observeState().value, null, null, 0) },
                        previousSelection = selected,
                        nowNs = clock.nowNs(),
                    )
                    val d0 = clock.nowNs()
                    val decision = policy.select(ctx)
                    decisionNs = clock.nowNs() - d0
                    selected = decision.selected ?: protocol
                    val a: ConnectivityAdapter = registry.require(selected)
                    val req = request(selected, seq, value, timeoutMs)
                    val r = if (a.observeState().value != ConnectionState.CONNECTED) notConnected(req) else a.execute(req)
                    policy.onOutcome(selected, r.success, r.rttNs)
                    r
                }
            }
            val tCall1 = clock.nowNs()
            val callNs = tCall1 - tCall0
            val adapterNs = result.tEndNs - result.tStartNs
            if (!result.success) failures++
            rows.append(label).append(',').append(seed).append(',').append(blockNo).append(',').append(protocol).append(',')
                .append(mode).append(',').append(seq).append(',').append(result.operationId).append(',')
                .append(result.success).append(',').append(result.errorCategory).append(',').append(selected).append(',')
                .append(tCall0).append(',').append(tCall1).append(',').append(callNs).append(',').append(adapterNs).append(',')
                .append(callNs - adapterNs).append(',').append(if (decisionNs >= 0) decisionNs.toString() else "").append('\n')
            if (seq < ops - 1 && delayMs > 0) delay(delayMs)
        }
        val wallNs = clock.nowNs() - wall0
        val thrNs = Debug.threadCpuTimeNanos() - thr0
        val cpuMs = Process.getElapsedCpuTime() - cpu0
        val gc1 = Debug.getRuntimeStat("art.gc.gc-count")?.toLongOrNull()
        val summary = mapOf(
            "label" to label, "seed" to seed, "block" to blockNo, "protocol" to protocol.name, "call_mode" to mode.name,
            "ops" to ops, "failures" to failures, "timeout_ms" to timeoutMs, "delay_ms" to delayMs,
            "execution_mode" to "SIMULATED", "profile" to "sil_baseline",
            "wall_ns" to wallNs, "process_cpu_ms" to cpuMs, "harness_thread_cpu_ns" to thrNs,
            "gc_count_delta" to if (gc0 != null && gc1 != null) gc1 - gc0 else null,
            "java_heap_used_bytes_end" to rt.totalMemory() - rt.freeMemory(),
            "pss_kb_end" to Debug.getPss(),
            "cpu_method" to "Process.getElapsedCpuTime (process) + Debug.threadCpuTimeNanos (harness thread)",
        )
        val name = "e7_${label}_b${blockNo}_${protocol}_${mode}"
        File(outDir, "$name.csv").writeText(rows.toString())
        File(outDir, "$name.json").writeText(Json.write(summary))
    }

    private fun request(protocol: ProtocolType, seq: Int, value: Long, timeoutMs: Long) = OperationRequest(
        operationId = UUID.randomUUID().toString(), logicalDeviceId = "sil-device", type = OperationType.WRITE_STATE,
        payload = LogicalPayload(value), protocol = protocol, timeoutMs = timeoutMs,
        sessionId = "e7", runId = "e7", sequence = seq, warmup = false,
    )

    private fun notConnected(req: OperationRequest): OperationResult {
        val t = clock.nowNs()
        return OperationResult.failure(req, com.thesis.iotconnbench.core.domain.ErrorCategory.NOT_CONNECTED, t, t, "not connected")
    }
}
