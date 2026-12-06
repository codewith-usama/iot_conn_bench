package com.thesis.iotconnbench.platform.paths

import com.thesis.iotconnbench.core.domain.ProtocolType
import com.thesis.iotconnbench.core.util.Json
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

/** One impairment segment, active for schedule sequence numbers in [from, to). */
data class SilSegment(
    val paths: Set<ProtocolType>,
    val from: Int,
    val to: Int,
    val extraMs: Double,
    val jitterMs: Double,
    val loss: Double,
    val outage: Boolean,
)

/** [seed] is the effective seed (= [profileSeed] + [runSeed]); see PathFactory.applyConditions. */
data class SilProfile(
    val name: String,
    val seed: Long,
    val segments: List<SilSegment>,
    val profileSeed: Long = seed,
    val runSeed: Long = 0,
) {
    fun seedMetadata() = mapOf(
        "sil.seed.profile" to profileSeed.toString(),
        "sil.seed.run" to runSeed.toString(),
        "sil.seed.effective" to seed.toString(),
    )

    fun active(p: ProtocolType, sequence: Int) = segments.filter { p in it.paths && sequence >= it.from && sequence < it.to }
}

/** What to do with one operation. */
data class SilDecision(val drop: Boolean, val outage: Boolean, val injectedMs: Long)

object SilProfiles {
    /**
     * Copy of tools/sil/profiles.json (keep identical; tools/sil/sync_profiles.py regenerates it).
     * Base latencies are ILLUSTRATIVE simulation parameters chosen to exercise the harness and the
     * selector; they are assumptions, not measurements of BLE or Matter.
     */
    const val PROFILES_JSON = """
{
  "schema": "sil-profiles/1",
  "seed": 20261207,
  "note": "Software-in-the-loop impairment profiles. Base latencies are illustrative assumptions used to exercise the harness and selector pipeline; they are not measurements. Segments apply to schedule sequence numbers [from, to).",
  "base_latency": {
    "BLE": {
      "median_ms": 25,
      "sigma": 0.35
    },
    "MATTER": {
      "median_ms": 45,
      "sigma": 0.4
    },
    "MQTT_V5": {
      "median_ms": 0,
      "sigma": 0,
      "note": "real client + broker + Python device; no modelled base latency"
    }
  },
  "profiles": {
    "sil_baseline": [],
    "sil_delay": [
      {
        "paths": [
          "BLE",
          "MQTT_V5",
          "MATTER"
        ],
        "extra_ms": 80,
        "jitter_ms": 40
      }
    ],
    "sil_loss": [
      {
        "paths": [
          "BLE",
          "MQTT_V5",
          "MATTER"
        ],
        "loss": 0.1
      }
    ],
    "sil_outage_ble": [
      {
        "paths": [
          "BLE"
        ],
        "from": 40,
        "to": 80,
        "outage": true
      }
    ],
    "sil_outage_wifi": [
      {
        "paths": [
          "MQTT_V5",
          "MATTER"
        ],
        "from": 40,
        "to": 80,
        "outage": true
      }
    ],
    "sil_scen_ble_degrade": [
      {
        "paths": [
          "BLE"
        ],
        "from": 50,
        "extra_ms": 120,
        "jitter_ms": 80,
        "loss": 0.2
      }
    ],
    "sil_scen_wifi_congestion": [
      {
        "paths": [
          "MQTT_V5",
          "MATTER"
        ],
        "from": 40,
        "to": 140,
        "extra_ms": 150,
        "jitter_ms": 100,
        "loss": 0.1
      }
    ],
    "sil_scen_alternating": [
      {
        "paths": [
          "BLE"
        ],
        "from": 30,
        "to": 70,
        "outage": true
      },
      {
        "paths": [
          "MQTT_V5",
          "MATTER"
        ],
        "from": 110,
        "to": 150,
        "outage": true
      }
    ]
  }
}
"""

    private val parsed: Map<String, Any?> by lazy { Json.parseObject(PROFILES_JSON.trim()) }

    @Volatile var active: SilProfile? = null

    @Suppress("UNCHECKED_CAST")
    fun baseLatency(p: ProtocolType): Pair<Double, Double> {
        val b = (parsed["base_latency"] as Map<String, Any?>)[p.name] as Map<String, Any?>
        return (b["median_ms"] as Number).toDouble() to (b["sigma"] as Number).toDouble()
    }

    @Suppress("UNCHECKED_CAST")
    fun names(): List<String> = (parsed["profiles"] as Map<String, Any?>).keys.sorted()

    @Suppress("UNCHECKED_CAST")
    fun get(name: String): SilProfile? {
        val raw = (parsed["profiles"] as Map<String, Any?>)[name] as List<Map<String, Any?>>? ?: return null
        val seed = (parsed["seed"] as Number).toLong() + name.hashCode()
        return SilProfile(name, seed, raw.map { s ->
            SilSegment(
                paths = (s["paths"] as List<String>).map { ProtocolType.valueOf(it) }.toSet(),
                from = (s["from"] as Number?)?.toInt() ?: 0,
                to = (s["to"] as Number?)?.toInt() ?: Int.MAX_VALUE,
                extraMs = (s["extra_ms"] as Number?)?.toDouble() ?: 0.0,
                jitterMs = (s["jitter_ms"] as Number?)?.toDouble() ?: 0.0,
                loss = (s["loss"] as Number?)?.toDouble() ?: 0.0,
                outage = s["outage"] as Boolean? ?: false,
            )
        })
    }

    /** Deterministic for a given profile, path and operation order. */
    fun decide(profile: SilProfile, p: ProtocolType, sequence: Int, rnd: Random): SilDecision {
        val segs = profile.active(p, sequence)
        val outage = segs.any { it.outage }
        // Draw every random number every time so the stream does not depend on earlier outcomes.
        val lossDraws = segs.map { rnd.nextDouble() < it.loss }
        val extra = segs.sumOf { it.extraMs + it.jitterMs * rnd.nextDouble() }
        return SilDecision(drop = lossDraws.any { it }, outage = outage, injectedMs = extra.toLong())
    }

    /** Log-normal sample with the given median and sigma (Box-Muller). */
    fun lognormalMs(medianMs: Double, sigma: Double, rnd: Random): Double {
        val u1 = rnd.nextDouble().coerceAtLeast(1e-12)
        val z = sqrt(-2.0 * ln(u1)) * cos(2.0 * Math.PI * rnd.nextDouble())
        return medianMs * exp(sigma * z)
    }
}
