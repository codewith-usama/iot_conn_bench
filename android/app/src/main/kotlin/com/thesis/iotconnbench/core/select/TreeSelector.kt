package com.thesis.iotconnbench.core.select

import com.thesis.iotconnbench.core.domain.ConnectionState
import com.thesis.iotconnbench.core.domain.ProtocolType
import com.thesis.iotconnbench.core.util.Json

/** Why a selector model could not be loaded; the message is shown to the operator verbatim. */
class SelectorModelException(message: String) : Exception(message)

/** Node of a frozen decision tree (format "sklearn-tree-json-v1", written by tools/analysis/sil_selector.py). */
sealed interface TreeNode {
    data class Split(val featureIndex: Int, val feature: String, val threshold: Double, val left: TreeNode, val right: TreeNode) : TreeNode
    data class Leaf(val cls: ProtocolType, val samples: Int) : TreeNode
}

/**
 * A frozen decision-tree path selector, loaded from frozen_selector.json. Evaluation follows
 * scikit-learn exactly: the feature value is cast to float32 and the sample goes left iff
 * value <= threshold (thresholds are float64), so predictions match DecisionTreeClassifier.predict.
 */
class FrozenTreeModel(
    val version: String,
    val features: List<String>,
    val classes: List<ProtocolType>,
    val windowRounds: Int,
    val timeoutPenaltyMs: Double,
    val root: TreeNode,
    val trainedOnConditions: List<String>,
    val executionModes: List<String>,
    val warning: String,
) {
    fun predict(x: DoubleArray): ProtocolType {
        require(x.size == features.size) { "expected ${features.size} features, got ${x.size}" }
        var n = root
        while (n is TreeNode.Split) n = if (x[n.featureIndex].toFloat().toDouble() <= n.threshold) n.left else n.right
        return (n as TreeNode.Leaf).cls
    }

    companion object {
        const val FORMAT = "sklearn-tree-json-v1"
        private val FEATURE = Regex("""f_(med|fail|last_ok)_([A-Z0-9_]+)""")

        /** Parses and checks a frozen model; throws [SelectorModelException] with an operator-readable reason. */
        @Suppress("UNCHECKED_CAST")
        fun parse(text: String): FrozenTreeModel {
            val m = try { Json.parse(text) as? Map<String, Any?> } catch (e: Exception) { null }
                ?: throw SelectorModelException("not a JSON object")
            fun need(k: String): Any = m[k] ?: throw SelectorModelException("missing field \"$k\"")
            if (m["model"] != "DecisionTreeClassifier") throw SelectorModelException("unsupported model \"${m["model"]}\" (only DecisionTreeClassifier)")
            val tree = m["tree"] as? Map<String, Any?>
                ?: throw SelectorModelException("no structured \"tree\" (only rules_text): re-export with the current tools/analysis/sil_selector.py")
            if (m["model_format"] != FORMAT) throw SelectorModelException("unsupported model_format \"${m["model_format"]}\" (expected $FORMAT)")
            val features = (need("features") as? List<*>)?.map { it as? String ?: throw SelectorModelException("feature names must be strings") }
                ?: throw SelectorModelException("\"features\" must be a list")
            features.forEach { f ->
                val g = FEATURE.matchEntire(f) ?: throw SelectorModelException("unsupported feature \"$f\"")
                protocol(g.groupValues[2], "feature $f")
            }
            val classes = (need("classes") as? List<*>)?.map { protocol(it as? String ?: "", "class") }
                ?: throw SelectorModelException("\"classes\" must be a list")
            val window = (need("window_rounds") as? Number)?.toInt()?.takeIf { it > 0 }
                ?: throw SelectorModelException("\"window_rounds\" must be a positive integer")
            val penalty = (need("timeout_penalty_ms") as? Number)?.toDouble()?.takeIf { it > 0 }
                ?: throw SelectorModelException("\"timeout_penalty_ms\" must be a positive number")
            val version = need("model_version") as? String ?: throw SelectorModelException("\"model_version\" must be a string")
            return FrozenTreeModel(
                version, features, classes, window, penalty, node(tree, features, classes.toSet(), 0),
                (m["trained_on_conditions"] as? List<*>)?.map { it.toString() } ?: emptyList(),
                (m["execution_modes"] as? List<*>)?.map { it.toString() } ?: emptyList(),
                m["warning"] as? String ?: "",
            )
        }

        private fun protocol(name: String, what: String) =
            ProtocolType.values().firstOrNull { it.name == name } ?: throw SelectorModelException("unknown path \"$name\" in $what")

        @Suppress("UNCHECKED_CAST")
        private fun node(n: Map<String, Any?>, features: List<String>, classes: Set<ProtocolType>, depth: Int): TreeNode {
            if (depth > 64) throw SelectorModelException("tree deeper than 64 levels")
            if (n["leaf"] == true) {
                val c = protocol(n["class"] as? String ?: "", "leaf")
                if (c !in classes) throw SelectorModelException("leaf class $c is not in \"classes\"")
                return TreeNode.Leaf(c, (n["samples"] as? Number)?.toInt() ?: 0)
            }
            val f = n["feature"] as? String ?: throw SelectorModelException("split node without \"feature\"")
            val i = features.indexOf(f).takeIf { it >= 0 } ?: throw SelectorModelException("split on unknown feature \"$f\"")
            if ((n["feature_index"] as? Number)?.toInt()?.let { it != i } == true) throw SelectorModelException("feature_index of \"$f\" does not match \"features\"")
            val t = (n["threshold"] as? Number)?.toDouble()?.takeIf { it.isFinite() } ?: throw SelectorModelException("split on \"$f\" without a finite threshold")
            val l = n["left"] as? Map<String, Any?> ?: throw SelectorModelException("split on \"$f\" without \"left\"")
            val r = n["right"] as? Map<String, Any?> ?: throw SelectorModelException("split on \"$f\" without \"right\"")
            return TreeNode.Split(i, f, t, node(l, features, classes, depth + 1), node(r, features, classes, depth + 1))
        }
    }
}

/**
 * Per-path runtime features, the same definitions as tools/analysis/sil_selector.py, over each
 * path's last [window] ATTEMPTS (outcomes reported by the runner):
 *   f_med_<p>     median RTT (ms) of the successful attempts in the window; [penaltyMs] if none
 *   f_fail_<p>    failed attempts in the window
 *   f_last_ok_<p> 1 if the last attempt succeeded, else 0 (0 if never attempted)
 * In the script every path is attempted every round (FIXED round-robin data), so "last window
 * rounds" and "last window attempts" coincide; online only the selected path is attempted.
 */
class PathFeatureTracker(private val window: Int, private val penaltyMs: Double) {
    private class Attempt(val ok: Boolean, val rttMs: Double?)
    private val history = mutableMapOf<ProtocolType, ArrayDeque<Attempt>>()

    fun record(p: ProtocolType, success: Boolean, rttNs: Long?) {
        val h = history.getOrPut(p) { ArrayDeque() }
        h.addLast(Attempt(success, if (success && rttNs != null) rttNs / 1e6 else null))
        while (h.size > window) h.removeFirst()
    }

    fun medianRttMs(p: ProtocolType): Double {
        val v = history[p].orEmpty().mapNotNull { it.rttMs }.sorted()
        if (v.isEmpty()) return penaltyMs
        return if (v.size % 2 == 1) v[v.size / 2] else (v[v.size / 2 - 1] + v[v.size / 2]) / 2
    }

    fun failures(p: ProtocolType): Double = history[p].orEmpty().count { !it.ok }.toDouble()

    fun lastOk(p: ProtocolType): Double = if (history[p]?.lastOrNull()?.ok == true) 1.0 else 0.0

    fun value(feature: String): Double {
        val (kind, p) = when {
            feature.startsWith("f_med_") -> "med" to feature.removePrefix("f_med_")
            feature.startsWith("f_fail_") -> "fail" to feature.removePrefix("f_fail_")
            feature.startsWith("f_last_ok_") -> "last_ok" to feature.removePrefix("f_last_ok_")
            else -> throw IllegalArgumentException("unsupported feature $feature")
        }
        val proto = ProtocolType.valueOf(p)
        return when (kind) { "med" -> medianRttMs(proto); "fail" -> failures(proto); else -> lastOk(proto) }
    }
}

/**
 * MODEL_BASED_SELECTOR: the frozen decision tree applied online. Before every operation the
 * features are computed from the runner's live outcomes ([onOutcome]) and the tree picks a path.
 * If that path is not configured for the run or not CONNECTED, the policy falls back to the first
 * CONNECTED path in the run's protocol order (reason "fallback:..."); none connected -> no path.
 * Every decision carries all feature values, the model's own prediction and the model version.
 */
class TreeSelectorPolicy(
    private val model: FrozenTreeModel,
    private val protocols: List<ProtocolType>,
    private val nanoTime: () -> Long = System::nanoTime,
) : ModelBasedSelector {
    override val mode = SelectionMode.MODEL_BASED_SELECTOR
    override val modelProvenance: String get() = model.version
    private val tracker = PathFeatureTracker(model.windowRounds, model.timeoutPenaltyMs)

    fun featureVector(): DoubleArray = DoubleArray(model.features.size) { tracker.value(model.features[it]) }

    override fun select(ctx: SelectionContext): SelectionDecision {
        val t0 = nanoTime()
        val x = featureVector()
        val predicted = model.predict(x)
        val evalNs = nanoTime() - t0
        val connected = ctx.paths.filter { it.connection == ConnectionState.CONNECTED }.map { it.protocol }.toSet()
        val (chosen, reason) = when {
            predicted in protocols && predicted in connected -> predicted to "model:$predicted"
            else -> {
                val why = if (predicted !in protocols) "not_in_run" else "not_connected"
                val fb = protocols.firstOrNull { it in connected }
                if (fb == null) null to "no_connected_path(model:$predicted)" else fb to "fallback:model_chose_${predicted}_$why->$fb"
            }
        }
        val features = model.features.indices.associate { model.features[it] to fmt(x[it]) } + mapOf(
            "model.predicted" to predicted.name,
            "model.version" to model.version,
            "model.eval_ns" to evalNs.toString(),
        )
        return SelectionDecision(chosen, reason, features, ctx.nowNs)
    }

    override fun onOutcome(protocol: ProtocolType, success: Boolean, rttNs: Long?) = tracker.record(protocol, success, rttNs)

    private fun fmt(v: Double): String = if (v == Math.floor(v) && kotlin.math.abs(v) < 1e15) v.toLong().toString() else v.toString()
}
