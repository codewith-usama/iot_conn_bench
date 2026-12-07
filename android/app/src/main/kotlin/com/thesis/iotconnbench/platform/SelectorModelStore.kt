package com.thesis.iotconnbench.platform

import android.content.Context
import com.thesis.iotconnbench.core.select.FrozenTreeModel
import com.thesis.iotconnbench.core.select.SelectorModelException
import java.io.File
import java.security.MessageDigest

/**
 * Holds the frozen selector model for MODEL_BASED_SELECTOR (hardware and SIL builds alike).
 * Source: an operator-imported model (Setup -> Selection model) if present, else the bundled asset
 * assets/selector/frozen_selector.json (= analysis_out/selector/frozen_selector.json). If neither
 * loads, the model is null and [reason] says why; the mode then stays disabled.
 */
class SelectorModelStore(private val context: Context) {
    private val importedFile = File(context.filesDir, "selector/imported_selector.json")
    @Volatile var model: FrozenTreeModel? = null; private set
    @Volatile var source: String = ""; private set
    @Volatile var reason: String? = null; private set
    @Volatile private var sha256: String = ""

    init { reload() }

    fun reload() {
        val imported = if (importedFile.exists()) importedFile.readText() else null
        val (text, src) = imported?.let { it to "imported" } ?: try {
            context.assets.open(ASSET).use { it.readBytes().toString(Charsets.UTF_8) } to "bundled asset $ASSET"
        } catch (e: Exception) {
            null to "bundled asset $ASSET"
        }
        source = src
        if (text == null) { model = null; reason = "no selector model: bundled asset $ASSET is missing and none was imported"; return }
        try {
            model = FrozenTreeModel.parse(text); reason = null; sha256 = sha(text)
        } catch (e: SelectorModelException) {
            model = null; reason = "selector model ($src) could not be loaded: ${e.message}"
        }
    }

    /** Validates and stores an operator-supplied model; an invalid model is rejected and the current one kept. */
    fun import(text: String): Map<String, Any?> {
        try { FrozenTreeModel.parse(text) } catch (e: SelectorModelException) {
            throw IllegalArgumentException("Selector model rejected: ${e.message}")
        }
        importedFile.parentFile?.mkdirs()
        importedFile.writeText(text)
        reload()
        return status()
    }

    /** Removes an imported model and returns to the bundled one. */
    fun useBundled(): Map<String, Any?> { importedFile.delete(); reload(); return status() }

    fun status(): Map<String, Any?> = model.let { m ->
        mapOf(
            "loaded" to (m != null), "reason" to reason, "source" to source,
            "version" to m?.version, "sha256" to sha256.takeIf { m != null },
            "features" to m?.features, "classes" to m?.classes?.map { it.name },
            "windowRounds" to m?.windowRounds, "timeoutPenaltyMs" to m?.timeoutPenaltyMs,
            "trainedOnConditions" to m?.trainedOnConditions, "executionModes" to m?.executionModes,
            "warning" to m?.warning,
        )
    }

    private fun sha(t: String) = MessageDigest.getInstance("SHA-256").digest(t.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object { const val ASSET = "selector/frozen_selector.json" }
}
