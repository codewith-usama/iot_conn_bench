package com.thesis.iotconnbench.core

import com.thesis.iotconnbench.core.bench.BenchmarkRunner
import com.thesis.iotconnbench.core.bench.EventRouter
import com.thesis.iotconnbench.core.bench.ExperimentConfig
import com.thesis.iotconnbench.core.bench.ExperimentSession
import com.thesis.iotconnbench.core.bench.InMemoryRecordSink
import com.thesis.iotconnbench.core.domain.AdapterRegistry
import com.thesis.iotconnbench.core.domain.ConnectionState
import com.thesis.iotconnbench.core.domain.DeviceDescriptor
import com.thesis.iotconnbench.core.domain.LifecycleKind
import com.thesis.iotconnbench.core.domain.ProtocolType
import com.thesis.iotconnbench.core.domain.ProtocolType.BLE
import com.thesis.iotconnbench.core.domain.ProtocolType.MATTER
import com.thesis.iotconnbench.core.domain.ProtocolType.MQTT_V5
import com.thesis.iotconnbench.core.select.FrozenTreeModel
import com.thesis.iotconnbench.core.select.PathFeatureTracker
import com.thesis.iotconnbench.core.select.PathState
import com.thesis.iotconnbench.core.select.SelectionContext
import com.thesis.iotconnbench.core.select.SelectionMode
import com.thesis.iotconnbench.core.select.SelectorModelException
import com.thesis.iotconnbench.core.select.TreeSelectorPolicy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * MODEL_BASED_SELECTOR: frozen tree vs scikit-learn, features vs tools/analysis/sil_selector.py,
 * fallback, load errors and runner integration. Reference data: analysis_out/selector/ (the
 * script's own outputs); unit tests run with the working directory android/app.
 */
class SelectorModelTest {
    private val repo = File("../..")
    private val frozenFile = File(repo, "analysis_out/selector/frozen_selector.json")
    private val rounds by lazy { readCsv(File(repo, "analysis_out/selector/selector_rounds.csv")) }
    private val model by lazy { FrozenTreeModel.parse(frozenFile.readText()) }

    private fun readCsv(f: File): List<Map<String, String>> {
        val lines = f.readLines().filter { it.isNotBlank() }
        val h = lines.first().split(",")
        return lines.drop(1).map { l -> val v = l.split(","); require(v.size == h.size) { "unexpected quoting in $f" }; h.zip(v).toMap() }
    }

    @Test fun bundledAssetIsTheAnalysisModel() {
        val asset = File("src/main/assets/selector/frozen_selector.json")
        assertEquals("app asset must be a copy of analysis_out/selector/frozen_selector.json", frozenFile.readText(), asset.readText())
    }

    @Test fun treeMatchesScikitLearnOnEveryRound() {
        assertEquals(1440, rounds.size)
        var n = 0
        for (r in rounds) {
            val x = DoubleArray(model.features.size) { r.getValue(model.features[it]).toDouble() }
            assertEquals("run ${r["run_id"]} round ${r["round"]}", r.getValue("pred_FROZEN_TREE"), model.predict(x).name)
            n++
        }
        assertEquals(rounds.size, n)
    }

    @Test fun featuresMatchTheScriptRoundByRound() {
        val paths = listOf(BLE, MQTT_V5, MATTER)
        var checked = 0
        for ((run, rs) in rounds.groupBy { it.getValue("run_id") }) {
            val t = PathFeatureTracker(model.windowRounds, model.timeoutPenaltyMs)
            for (r in rs.sortedBy { it.getValue("round").toInt() }) {
                for (f in model.features) {
                    assertEquals("$run round ${r["round"]} $f", r.getValue(f).toDouble(), t.value(f), 1e-6)
                    checked++
                }
                for (p in paths) { // the script's rounds: every path attempted once per round
                    val ok = r.getValue("ok_$p") == "True"
                    val rtt = r.getValue("rtt_$p").takeIf { it.isNotEmpty() }?.toDouble()
                    t.record(p, ok, if (ok) Math.round(rtt!! * 1e6) else null)
                }
            }
        }
        assertEquals(1440 * 9, checked)
    }

    @Test fun policyFeatureVectorFollowsLiveOutcomes() {
        val p = TreeSelectorPolicy(model, listOf(BLE, MQTT_V5, MATTER))
        val before = p.featureVector()
        assertEquals(model.timeoutPenaltyMs, before[model.features.indexOf("f_med_BLE")], 0.0) // never attempted
        p.onOutcome(BLE, true, 20_000_000); p.onOutcome(BLE, false, null); p.onOutcome(BLE, true, 30_000_000)
        val x = p.featureVector()
        assertEquals(25.0, x[model.features.indexOf("f_med_BLE")], 1e-9)
        assertEquals(1.0, x[model.features.indexOf("f_fail_BLE")], 0.0)
        assertEquals(1.0, x[model.features.indexOf("f_last_ok_BLE")], 0.0)
        assertEquals(0.0, x[model.features.indexOf("f_last_ok_MQTT_V5")], 0.0)
    }

    // ---------- fallback ----------
    private fun leafModel(cls: ProtocolType) = FrozenTreeModel.parse(
        """{"model":"DecisionTreeClassifier","model_format":"sklearn-tree-json-v1","model_version":"t-$cls",
           "features":["f_med_BLE"],"classes":["$cls"],"window_rounds":5,"timeout_penalty_ms":1000,
           "tree":{"leaf":true,"class":"$cls","samples":1}}""",
    )

    private fun ctx(vararg up: Pair<ProtocolType, Boolean>) = SelectionContext(
        0, up.map { (p, c) -> PathState(p, if (c) ConnectionState.CONNECTED else ConnectionState.DISCONNECTED, null, null, 0) }, null, 0,
    )

    @Test fun choosesModelPathWhenAvailable() {
        val d = TreeSelectorPolicy(leafModel(MQTT_V5), listOf(BLE, MQTT_V5)).select(ctx(BLE to true, MQTT_V5 to true))
        assertEquals(MQTT_V5, d.selected); assertEquals("model:MQTT_V5", d.reason)
        assertEquals("t-MQTT_V5", d.features["model.version"]); assertEquals("MQTT_V5", d.features["model.predicted"])
    }

    @Test fun fallsBackWhenChosenPathIsDisconnected() {
        val d = TreeSelectorPolicy(leafModel(BLE), listOf(BLE, MQTT_V5, MATTER)).select(ctx(BLE to false, MQTT_V5 to false, MATTER to true))
        assertEquals(MATTER, d.selected); assertEquals("fallback:model_chose_BLE_not_connected->MATTER", d.reason)
    }

    @Test fun fallsBackWhenChosenPathIsNotInTheRun() {
        val d = TreeSelectorPolicy(leafModel(MATTER), listOf(BLE, MQTT_V5)).select(ctx(BLE to true, MQTT_V5 to true))
        assertEquals(BLE, d.selected); assertEquals("fallback:model_chose_MATTER_not_in_run->BLE", d.reason)
    }

    @Test fun noPathWhenNothingIsConnected() {
        val d = TreeSelectorPolicy(leafModel(BLE), listOf(BLE, MQTT_V5)).select(ctx(BLE to false, MQTT_V5 to false))
        assertNull(d.selected); assertEquals("no_connected_path(model:BLE)", d.reason)
    }

    // ---------- load errors ----------
    private fun loadError(json: String): String = try { FrozenTreeModel.parse(json); fail("expected rejection"); "" } catch (e: SelectorModelException) { e.message!! }

    @Test fun textOnlyModelIsRejectedWithAReason() {
        assertTrue(loadError("""{"model":"DecisionTreeClassifier","features":["f_med_BLE"],"classes":["BLE"],"rules_text":"|--- class: BLE"}""")
            .contains("re-export"))
        assertEquals("not a JSON object", loadError("not json"))
        assertTrue(loadError(frozenFile.readText().replace("\"f_med_BLE\"", "\"f_rssi_BLE\"")).contains("unsupported feature"))
    }

    @Test fun validationEnablesModelModeOnlyWithAModel() {
        val c = ExperimentConfig(protocols = listOf(BLE, MQTT_V5), selectionMode = SelectionMode.MODEL_BASED_SELECTOR, multipathDeclared = true)
        assertEquals(listOf("MODEL_BASED_SELECTOR is disabled: bad file"), c.validate(modelUnavailableReason = "bad file"))
        assertTrue(c.validate(modelSelectorAvailable = true).isEmpty())
    }

    // ---------- runner ----------
    @Test fun runnerLogsEveryDecisionWithFeaturesPathAndModelVersion() = runBlocking {
        val clock = FakeClock()
        val sink = InMemoryRecordSink()
        val reg = AdapterRegistry().apply { register(FakeAdapter(BLE, clock)); register(FakeAdapter(MQTT_V5, clock)) }
        val runner = BenchmarkRunner(reg, clock, clock, sink, EventRouter(sink), guardMarginMs = 20)
        val cfg = ExperimentConfig(
            protocols = listOf(BLE, MQTT_V5), warmupCount = 1, measuredCount = 5, timeoutMs = 50, interOperationDelayMs = 0,
            selectionMode = SelectionMode.MODEL_BASED_SELECTOR, multipathDeclared = true,
        )
        val devices = listOf(BLE, MQTT_V5).associateWith { DeviceDescriptor("dev1", "d", setOf(it)) }
        val session = ExperimentSession("S1", 0, 0, emptyMap())
        try { runner.run(session, cfg, devices); fail("must refuse without a model") } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("MODEL_BASED_SELECTOR is disabled"))
        }
        val run = runner.run(session, cfg, devices, policyOverride = TreeSelectorPolicy(model, cfg.protocols))
        val decisions = sink.events.filter { it.kind == LifecycleKind.SELECTION_DECISION }
        assertEquals(6, decisions.size)
        decisions.forEach { e ->
            assertEquals(model.version, e.attributes["model.version"])
            assertEquals("MODEL_BASED_SELECTOR", e.attributes["policy"])
            model.features.forEach { f -> assertTrue("missing $f", e.attributes.containsKey(f)) }
            assertTrue(e.protocol != null && e.detail.isNotEmpty())
        }
        assertEquals(model.version, run.adapterMetadata["selector.model.version"])
        val recs = sink.records.filter { it.runId == run.runId }
        assertEquals(6, recs.size)
        assertTrue(recs.all { it.selectionMode == SelectionMode.MODEL_BASED_SELECTOR && it.selectionReason != null })
        assertArrayEquals(decisions.map { it.protocol }.toTypedArray(), recs.map { it.protocol }.toTypedArray())
    }
}
