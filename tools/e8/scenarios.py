#!/usr/bin/env python3
"""E8 change scenarios: applied to a checkout of the E8 base commit, one (variant, scenario) at a time.

  python3 tools/e8/scenarios.py <variants/e8 dir> <variant a|b|c> <scenario toggle|stub|failover>

Each edit is an exact-text replacement (asserted unique) or a new file, so the change is reproducible
and the resulting git diff is exactly what is counted. Scenario 'failover' does not apply to (a).
"""
import os, sys

root, variant, scenario = sys.argv[1:4]


def edit(path, old, new):
    p = os.path.join(root, path)
    s = open(p).read()
    assert s.count(old) == 1, f"{path}: anchor not unique/absent: {old[:60]!r}"
    open(p, "w").write(s.replace(old, new))


def add(path, text):
    p = os.path.join(root, path)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    assert not os.path.exists(p), p
    open(p, "w").write(text)


WIRE_TOGGLE_TEST = '''
    @Test fun encodesToggleWithoutValue() {
        val o = JSONObject({obj}.encode("op-3", "TOGGLE_STATE", null).toString(Charsets.UTF_8))
        assertEquals("TOGGLE_STATE", o.getString("op")); assertFalse(o.has("v"))
    }
}
'''

# ---------------------------------------------------------------- (a) fixed single-path
if variant == "a" and scenario == "toggle":
    for mod, pkg, obj, res in (("a-ble", "ble", "BleWire", "BleResult"), ("a-mqtt", "mqtt", "MqttWire", "MqttResult")):
        f = f"{mod}/src/main/kotlin/e8/a/{pkg}/{'BleDemo' if pkg == 'ble' else 'MqttDemo'}.kt"
        edit(f, f'    suspend fun readState(): {res} = command("READ_STATE", null)\n',
             f'    suspend fun readState(): {res} = command("READ_STATE", null)\n\n'
             f'    suspend fun toggleState(): {res} = command("TOGGLE_STATE", null)\n')
        t = f"{mod}/src/test/kotlin/e8/a/{pkg}/{obj}Test.kt"
        s = open(os.path.join(root, t)).read().rstrip()
        assert s.endswith("}")
        open(os.path.join(root, t), "w").write(s[:-1].rstrip() + "\n" + WIRE_TOGGLE_TEST.replace("{obj}", obj))
    edit("a-matter/src/main/kotlin/e8/a/matter/MatterDemo.kt", "    suspend fun readState(): MatterResult {",
         '''    suspend fun toggleState(): MatterResult {
        val cluster = cluster() ?: return MatterResult(false, null, null, MatterError.NOT_CONNECTED)
        val done = CompletableDeferred<Result<Long>>()
        val t0 = SystemClock.elapsedRealtimeNanos()
        cluster.toggle(object : ChipClusters.DefaultClusterCallback {
            override fun onSuccess() { done.complete(Result.success(SystemClock.elapsedRealtimeNanos())) }
            override fun onError(error: Exception) { done.complete(Result.failure(error)) }
        })
        return finish(t0, done) { null }
    }

    suspend fun readState(): MatterResult {''')

elif variant == "a" and scenario == "stub":
    edit("settings.gradle.kts", 'include(":a-ble", ":a-mqtt", ":a-matter",', 'include(":a-ble", ":a-mqtt", ":a-matter", ":a-stub",')
    add("a-stub/build.gradle.kts", "// a-stub: in-memory fourth path; no external library.\n")
    add("a-stub/src/main/kotlin/e8/a/stub/StubDemo.kt", '''package e8.a.stub

/** E8 variant (a), fourth path: fixed single-path STUB demo (in-memory device, no transport). */
enum class StubError { NONE, NOT_CONNECTED }

data class StubResult(val success: Boolean, val value: Long?, val rttNs: Long?, val error: StubError)

class StubDemo(private val nowNs: () -> Long = System::nanoTime) {
    private var connected = false
    private var state = 0L

    fun connect(): Boolean { connected = true; return true }

    fun writeState(value: Long): StubResult = op { state = value; null }

    fun readState(): StubResult = op { state }

    fun disconnect() { connected = false }

    private fun op(body: () -> Long?): StubResult {
        if (!connected) return StubResult(false, null, null, StubError.NOT_CONNECTED)
        val t0 = nowNs()
        val v = body()
        return StubResult(true, v, nowNs() - t0, StubError.NONE)
    }
}
''')
    add("a-stub/src/test/kotlin/e8/a/stub/StubDemoTest.kt", '''package e8.a.stub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StubDemoTest {
    @Test fun notConnectedBeforeConnect() = assertEquals(StubError.NOT_CONNECTED, StubDemo().readState().error)

    @Test fun writeThenRead() {
        val d = StubDemo().apply { connect() }
        assertTrue(d.writeState(1).success)
        assertEquals(1L, d.readState().value)
    }
}
''')

# ---------------------------------------------------------------- (b) ad hoc multipath
B = "b-multipath/src/main/kotlin/e8/b/MultipathDemo.kt"
BT = "b-multipath/src/test/kotlin/e8/b/"
if variant == "b" and scenario == "toggle":
    edit(B, '    suspend fun readState(): DemoResult = run("READ_STATE", null)\n',
         '    suspend fun readState(): DemoResult = run("READ_STATE", null)\n\n'
         '    suspend fun toggleState(): DemoResult = run("TOGGLE_STATE", null)\n')
    edit(B, '            Path.MATTER -> if (op == "WRITE_STATE") matterWrite(value ?: 0L) else matterRead()\n',
         '''            Path.MATTER -> when (op) {
                "WRITE_STATE" -> matterWrite(value ?: 0L)
                "TOGGLE_STATE" -> matterToggle()
                else -> matterRead()
            }
''')
    edit(B, "    private suspend fun matterRead(): DemoResult {", '''    private suspend fun matterToggle(): DemoResult {
        val cluster = matterCluster() ?: return DemoResult(Path.MATTER, false, null, null, DemoError.NOT_CONNECTED)
        val done = CompletableDeferred<Result<Long>>()
        val t0 = SystemClock.elapsedRealtimeNanos()
        cluster.toggle(object : ChipClusters.DefaultClusterCallback {
            override fun onSuccess() { done.complete(Result.success(SystemClock.elapsedRealtimeNanos())) }
            override fun onError(error: Exception) { done.complete(Result.failure(error)) }
        })
        return matterFinish(t0, done) { null }
    }

    private suspend fun matterRead(): DemoResult {''')
    t = os.path.join(root, BT + "WireTest.kt"); s = open(t).read().rstrip()
    open(t, "w").write(s[:-1].rstrip() + "\n" + WIRE_TOGGLE_TEST.replace("{obj}", "Wire"))

elif variant == "b" and scenario == "stub":
    edit(B, "enum class Path { BLE, MQTT, MATTER }", "enum class Path { BLE, MQTT, MATTER, STUB }")
    edit(B, "        if (connectMatter()) up += Path.MATTER\n",
         "        if (connectMatter()) up += Path.MATTER\n        up += Path.STUB // in-memory path, always available\n")
    edit(B, "            Path.MATTER -> if (op == \"WRITE_STATE\") matterWrite(value ?: 0L) else matterRead()\n",
         "            Path.MATTER -> if (op == \"WRITE_STATE\") matterWrite(value ?: 0L) else matterRead()\n"
         "            Path.STUB -> stubCommand(op, value)\n")
    edit(B, "    // ---------------- shared ack handling (BLE + MQTT) ----------------",
         '''    // ---------------- STUB ----------------
    private var stubState = 0L

    private fun stubCommand(op: String, value: Long?): DemoResult {
        val t0 = SystemClock.elapsedRealtimeNanos()
        if (op == "WRITE_STATE") stubState = value ?: 0L
        return DemoResult(Path.STUB, true, if (op == "WRITE_STATE") null else stubState, SystemClock.elapsedRealtimeNanos() - t0, DemoError.NONE)
    }

    // ---------------- shared ack handling (BLE + MQTT) ----------------''')
    edit(BT + "FailoverTest.kt", "    @Test fun noPathWhenNothingIsUp()",
         "    @Test fun failsOverToStubAfterMatter() = assertEquals(Path.STUB, Wire.nextPath(Path.MATTER, setOf(Path.BLE, Path.STUB)))\n\n"
         "    @Test fun noPathWhenNothingIsUp()")

elif variant == "b" and scenario == "failover":
    edit(B, '''    /** Naive failover step: the path to use after [failed], given which paths are up. */''',
         '''    /** Failover rule: switch only after [threshold] consecutive failures. Returns (next path, new failure count). */
    fun afterOutcome(path: Path, success: Boolean, failures: Int, up: Set<Path>, threshold: Int = 2): Pair<Path?, Int> = when {
        success -> path to 0
        failures + 1 < threshold -> path to failures + 1
        else -> nextPath(path, up) to 0
    }

    /** Naive failover step: the path to use after [failed], given which paths are up. */''')
    edit(B, "    @Volatile private var current: Path? = null\n",
         "    @Volatile private var current: Path? = null\n    private var consecutiveFailures = 0\n")
    edit(B, "        current = if (r.success) path else Wire.nextPath(path, up)\n",
         "        val (next, failures) = Wire.afterOutcome(path, r.success, consecutiveFailures, up)\n"
         "        current = next\n        consecutiveFailures = failures\n")
    edit(BT + "FailoverTest.kt", "    @Test fun noPathWhenNothingIsUp()",
         "    @Test fun staysAfterOneFailure() = assertEquals(Path.BLE to 1, Wire.afterOutcome(Path.BLE, false, 0, setOf(Path.BLE, Path.MQTT)))\n\n"
         "    @Test fun switchesAfterTwoFailures() = assertEquals(Path.MQTT to 0, Wire.afterOutcome(Path.BLE, false, 1, setOf(Path.BLE, Path.MQTT)))\n\n"
         "    @Test fun successResetsCount() = assertEquals(Path.BLE to 0, Wire.afterOutcome(Path.BLE, true, 1, setOf(Path.BLE, Path.MQTT)))\n\n"
         "    @Test fun noPathWhenNothingIsUp()")

# ---------------------------------------------------------------- (c) abstraction
C = "c-abstraction/src/main/kotlin/com/thesis/iotconnbench/"
CD = "c-abstraction/src/main/kotlin/e8/c/AbstractionDemo.kt"
CT = "c-abstraction/src/test/kotlin/e8/c/ChecklistTest.kt"
if variant == "c" and scenario == "toggle":
    edit(C + "core/domain/Types.kt", "enum class OperationType { READ_STATE, WRITE_STATE, SUBSCRIBE_STATE }",
         "enum class OperationType { READ_STATE, WRITE_STATE, SUBSCRIBE_STATE, TOGGLE_STATE }")
    edit(C + "core/contract/PayloadCodec.kt", "            OperationType.READ_STATE, OperationType.SUBSCRIBE_STATE -> cfg.readTemplate",
         "            OperationType.READ_STATE, OperationType.SUBSCRIBE_STATE, OperationType.TOGGLE_STATE -> cfg.readTemplate")
    for f in ("platform/ble/BleGattAdapter.kt", "platform/mqtt/MqttV5Adapter.kt", "platform/matter/MatterImpl.kt"):
        edit(C + f, "        supportedOperations = setOf(OperationType.READ_STATE, OperationType.WRITE_STATE),",
             "        supportedOperations = setOf(OperationType.READ_STATE, OperationType.WRITE_STATE, OperationType.TOGGLE_STATE),")
    edit(C + "platform/matter/MatterImpl.kt", "            OperationType.SUBSCRIBE_STATE -> {\n",
         '''            OperationType.TOGGLE_STATE -> {
                diag["matter.interaction"] = "INVOKE OnOff.Toggle (0x02)"
                val d = CompletableDeferred<Result<Pair<Unit, Long>>>()
                val t0 = clock.nowNs()
                cluster.toggle(object : ChipClusters.DefaultClusterCallback {
                    override fun onSuccess() { d.complete(Result.success(Unit to clock.nowNs())) }
                    override fun onError(error: Exception) { d.complete(Result.failure(error)) }
                })
                finish(request, t0, timeout, d, diag) { (_, tEnd) -> null to tEnd }
            }
            OperationType.SUBSCRIBE_STATE -> {
''')
    edit(CD, "    suspend fun readState(): OperationResult = execute(OperationType.READ_STATE, null)\n",
         "    suspend fun readState(): OperationResult = execute(OperationType.READ_STATE, null)\n\n"
         "    suspend fun toggleState(): OperationResult = execute(OperationType.TOGGLE_STATE, null)\n")
    edit(CT, "    @Test fun decodesOkAckWithValue() {",
         '''    @Test fun encodesToggleWithoutValue() = assertEquals(
        """{"id":"op-3","op":"TOGGLE_STATE"}""",
        codec.encode("op-3", OperationType.TOGGLE_STATE, LogicalPayload()).toString(Charsets.UTF_8),
    )

    @Test fun decodesOkAckWithValue() {''')

elif variant == "c" and scenario == "stub":
    edit(C + "core/domain/Types.kt", "enum class ProtocolType { BLE, MQTT_V5, MATTER }", "enum class ProtocolType { BLE, MQTT_V5, MATTER, STUB }")
    add(C + "platform/stub/StubAdapter.kt", '''package com.thesis.iotconnbench.platform.stub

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
''')
    edit(CT, "    @Test fun noPathWhenNothingIsUp() = runBlocking {",
         '''    @Test fun failsOverToStubAdapter() = runBlocking {
        val stub = com.thesis.iotconnbench.platform.stub.StubAdapter(JvmMonotonicClock)
        stub.connect(DeviceDescriptor("stub", "stub", setOf(ProtocolType.STUB)))
        val d = AbstractionDemo.multipath(
            AdapterRegistry().apply { register(Fake(BLE, ok = false)); register(stub) }, JvmMonotonicClock, listOf(BLE, ProtocolType.STUB),
        )
        d.writeState(1)
        assertEquals(ProtocolType.STUB, d.writeState(1).protocol)
    }

    @Test fun noPathWhenNothingIsUp() = runBlocking {''')

elif variant == "c" and scenario == "failover":
    P = C + "core/select/SelectionPolicy.kt"
    edit(P, "class NaiveFailoverPolicy(private val priority: List<ProtocolType>) : SelectionPolicy {",
         "class NaiveFailoverPolicy(private val priority: List<ProtocolType>, private val threshold: Int = 2) : SelectionPolicy {")
    edit(P, "    private var lastFailed: ProtocolType? = null\n",
         "    private var lastFailed: ProtocolType? = null\n    private var consecutiveFailures = 0\n")
    edit(P, "        if (!success) lastFailed = protocol\n",
         "        consecutiveFailures = if (success) 0 else consecutiveFailures + 1\n"
         "        if (consecutiveFailures >= threshold) { lastFailed = protocol; consecutiveFailures = 0 }\n")
    # existing failover tests now need two failures before the switch
    edit(CT, '''        val d = demo(Fake(BLE, ok = false), Fake(MQTT_V5), Fake(MATTER))
        assertEquals(BLE, d.writeState(1).protocol)
        assertEquals(MQTT_V5, d.writeState(1).protocol)''',
         '''        val d = demo(Fake(BLE, ok = false), Fake(MQTT_V5), Fake(MATTER))
        assertEquals(BLE, d.writeState(1).protocol)
        assertEquals(BLE, d.writeState(1).protocol) // one failure: stay
        assertEquals(MQTT_V5, d.writeState(1).protocol)''')
    edit(CT, '''        val d = demo(Fake(BLE, ok = false), Fake(MQTT_V5, up = false), Fake(MATTER))
        d.writeState(1)
        assertEquals(MATTER''', '''        val d = demo(Fake(BLE, ok = false), Fake(MQTT_V5, up = false), Fake(MATTER))
        d.writeState(1); d.writeState(1)
        assertEquals(MATTER''')
    edit(CT, "    @Test fun noPathWhenNothingIsUp() = runBlocking {",
         '''    @Test fun successResetsFailureCount() = runBlocking {
        val ble = Fake(BLE, ok = false)
        val d = demo(ble, Fake(MQTT_V5), Fake(MATTER))
        d.writeState(1); ble.ok = true; d.writeState(1); ble.ok = false; d.writeState(1)
        assertEquals(BLE, d.writeState(1).protocol)
    }

    @Test fun noPathWhenNothingIsUp() = runBlocking {''')
if (variant, scenario) not in {("a", "toggle"), ("a", "stub"), ("b", "toggle"), ("b", "stub"), ("b", "failover"),
                               ("c", "toggle"), ("c", "stub"), ("c", "failover")}:
    sys.exit(f"not applicable/unknown: {variant}/{scenario}")
print(f"applied {variant}/{scenario}")
