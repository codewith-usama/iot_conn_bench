# Online model-based selector — SIL results — **SIMULATED**

> **Everything here is SIMULATED.** The model was **trained on simulated data** (the SIL FIXED
> round-robin runs: injected profiles, not radio behaviour) and evaluated online in the SIL build on
> the Android emulator. This is a **pipeline demonstration**: it shows that a frozen model can be
> exported, bundled, loaded, evaluated online and audited end to end. It is not evidence about
> path selection over real BLE, Wi-Fi or Matter.

## 1. What was implemented (hardware and SIL builds alike)

All of it is in `src/main` (shared by both builds) except the SIL path simulation itself.

* **Model export** — `tools/analysis/sil_selector.py` now writes the final tree as structured JSON in
  `frozen_selector.json` (`"tree"`: nested `feature`/`feature_index`/`threshold`/`left`/`right` nodes and
  `leaf`/`class` leaves; `"model_format": "sklearn-tree-json-v1"`), a content-hash
  **`model_version`** (`tree-b4faa1f35439`), the split rule and the feature definitions. It also adds
  `pred_FROZEN_TREE` (the frozen tree's own predictions) to `selector_rounds.csv`. Rerunning the script
  on the same 36 exports gave **identical** `selector_results.csv`, `selector_report.md`, rules text and
  `selector_rounds.csv` columns (only the new column was added).
* **Policy** — `core/select/TreeSelector.kt`: `FrozenTreeModel` (parser with operator-readable errors;
  evaluation `float32(x[feature]) <= threshold → left`, as scikit-learn), `PathFeatureTracker` (the script's
  features over each path's **last 5 attempts**: median RTT of successes or the 1,031.5 ms penalty if none,
  failures in the window, last attempt succeeded), `TreeSelectorPolicy : ModelBasedSelector` (features from
  the runner's live outcomes via `onOutcome`; fallback to the first CONNECTED path in the run's protocol
  order if the predicted path is not in the run or not connected; no path if none is connected).
* **Model loading** — `platform/SelectorModelStore.kt`: bundled asset
  `android/app/src/main/assets/selector/frozen_selector.json` (byte-identical to
  `analysis_out/selector/frozen_selector.json`; checked by a unit test and in both APKs), or a model imported
  under **Setup → Selector** (file picker; scripts can pass the JSON text). An invalid import is rejected and
  the current model kept. If no model loads, `MODEL_BASED_SELECTOR` stays **disabled with the reason**
  (e.g. `no structured "tree" (only rules_text): re-export with the current tools/analysis/sil_selector.py`).
* **Validation and logging** — `ExperimentConfig.validate()` accepts `MODEL_BASED_SELECTOR` only when a
  model is supplied. Every decision is a `SELECTION_DECISION` event with all 9 feature values,
  `model.predicted`, `model.version`, `model.eval_ns`, the chosen path and the reason
  (`model:<path>` / `fallback:…` / `no_connected_path(…)`); the run metadata records
  `selector.model.version`. Benchmark screen: the mode is selectable only when a model is loaded.
* **Tests** — 11 new JVM tests (`SelectorModelTest`, 50 core tests in total, all passing in both builds;
  `build_logs/selector_online/unit_tests_*`): the Kotlin tree reproduces scikit-learn's prediction on **all
  1,440 rounds** of `selector_rounds.csv`; the tracker reproduces the script's 9 features on all
  1,440 rounds (12,960 values, |Δ| ≤ 1e−6); fallback (path disconnected, not in run, nothing connected);
  load errors; validation; runner logs every decision with features, path and model version.
* **Builds** — hardware APK: `SIL_MODE = false`, model asset and `TreeSelectorPolicy` present, no SIL classes
  (`build_logs/selector_online/hw_build_check.txt`). Import check on the app:
  `build_logs/selector_online/import_check.txt`.

Flutter: `flutter analyze` reports the same 5 pre-existing findings as before this change, and the widget
test `benchmark tab validates and submits an experiment-level command` fails **before and after** this change
(pre-existing; not touched here).

## 2. Online runs (SIL)

Same settings as the NAIVE_FAILOVER runs (docs/SIL.md §4): paths BLE (SIMULATED), MQTT v5 (real client →
Mosquitto → Python device simulator), Matter (SIMULATED); WRITE_STATE 1/0; **warm-up 10 + measured 200**;
timeout 1,000 ms; 100 ms between operations; multipath declared. Profiles `sil_baseline`,
`sil_scen_ble_degrade`, `sil_scen_wifi_congestion`, `sil_scen_alternating`; **3 runs each with seeds
1–3**, interleaved by seed. Emulator cold boot, one unscored host warm-up run
(`analysis_in/selector_online/host_warmup/`). All 12 runs COMPLETED on the first attempt
(`build_logs/selector_online/model_runs.jsonl`). Model `tree-b4faa1f35439` from the bundled asset in every run.

```
python3 tools/sil/sil_driver.py model-batch          # -> analysis_in/selector_online/
python3 tools/analysis/selector_online_report.py     # -> analysis_out/selector_online/
```

**Decision audit** (`analysis_out/selector_online/decision_audit.json`): 12 runs, 2,520 operations
(warm-up + measured), 2,520 decisions; for **all 2,520** the logged model version is the deployed one,
the logged features equal the features recomputed from the run's own records with the script's
definitions (max |Δ| = 0), re-evaluating the exported tree reproduces the logged prediction, and the
record's path equals the decision's path. 0 fallbacks.

## 3. Results — online model vs online naive failover vs offline replay

Cost = RTT on success, 1,031.5 ms on failure (the script's cost). Online: mean [min–max] over 3 runs,
200 measured decisions each. Offline: `sil_selector.py` replays on the 3 FIXED round-robin runs of the
profile (60 rounds each); FROZEN_TREE = the deployed tree (in-sample: these conditions were in its
training data); TREE (LOCO) = trained without the profile.

| Profile | Policy | Success | Mean cost ms | p50 ms | P95 ms | Switches / run | Path share BLE / MQTT / MATTER |
|---|---|---|---|---|---|---|---|
| `sil_baseline` | **online model** | 1.000 [1.000–1.000] | 20.0 [2.6–54.0] | 13.5 [1.7–37.1] | 57.1 [6.5–154.3] | 0.0 | 0.00 / 1.00 / 0.00 |
| | online naive failover | 1.000 [1.000–1.000] | 30.8 [28.4–33.2] | 27.0 [25.3–28.0] | 65.8 [63.6–68.1] | 0.0 | 1.00 / 0.00 / 0.00 |
| | offline FROZEN_TREE | 1.000 | 4.0 | | | 0.0 | |
| | offline TREE (LOCO) | 1.000 | 4.0 | | | 0.0 | |
| | offline naive failover | 1.000 | 27.6 | | | 0.0 | |
| | offline oracle | 1.000 | 3.4 | | | 1.7 | |
| `sil_scen_ble_degrade` | **online model** | 1.000 [1.000–1.000] | 11.8 [2.6–28.1] | 4.2 [1.6–8.9] | 37.0 [7.3–87.0] | 0.0 | 0.00 / 1.00 / 0.00 |
| | online naive failover | 0.995 [0.995–0.995] | 17.1 [13.2–21.1] | 2.7 [2.6–2.8] | 45.7 [33.8–63.5] | 1.0 | 0.22 / 0.78 / 0.00 |
| | offline FROZEN_TREE | 1.000 | 2.7 | | | 0.0 | |
| | offline TREE (LOCO) | 1.000 | 2.7 | | | 0.0 | |
| | offline naive failover | 0.983 | 35.4 | | | 1.7 | |
| | offline oracle | 1.000 | 2.7 | | | 0.0 | |
| `sil_scen_wifi_congestion` | **online model** | 0.950 [0.935–0.960] | 147.5 [139.0–157.2] | 33.5 [8.5–81.4] | 244.7 [241.2–246.6] | 0.0 | 0.00 / 1.00 / 0.00 |
| | online naive failover | 1.000 [1.000–1.000] | 30.5 [29.6–31.8] | 26.0 [25.5–26.8] | 65.0 [64.2–66.2] | 0.0 | 1.00 / 0.00 / 0.00 |
| | offline FROZEN_TREE | 0.994 | 32.7 | | | 2.7 | |
| | offline TREE (LOCO) | 0.928 | 179.4 | | | 0.0 | |
| | offline naive failover | 1.000 | 27.4 | | | 0.0 | |
| | offline oracle | 1.000 | 16.3 | | | 2.3 | |
| `sil_scen_alternating` | **online model** | 0.800 [0.800–0.800] | 208.7 [208.1–209.4] | 1.7 [1.6–1.8] | 7.4 [4.5–9.7] | 0.0 | 0.00 / 1.00 / 0.00 |
| | online naive failover | 0.985 [0.985–0.985] | 34.5 [34.4–34.7] | 19.0 [18.8–19.3] | 62.9 [62.3–64.2] | 3.0 | 0.59 / 0.40 / 0.01 |
| | offline FROZEN_TREE | 0.983 | 25.4 | | | 2.0 | |
| | offline TREE (LOCO) | 0.983 | 25.4 | | | 2.0 | |
| | offline naive failover | 0.950 | 67.6 | | | 3.0 | |
| | offline oracle | 1.000 | 8.3 | | | 2.0 | |

Online model − online naive failover, paired by seed (1, 2, 3):

| Profile | Δ mean cost ms | Δ success |
|---|---|---|
| `sil_baseline` | +25.5, −30.5, −27.4 | 0, 0, 0 |
| `sil_scen_ble_degrade` | +11.1, −18.5, −8.3 | +0.005, +0.005, +0.005 |
| `sil_scen_wifi_congestion` | +109.0, +114.4, +127.6 | −0.040, −0.045, −0.065 |
| `sil_scen_alternating` | +174.1, +174.8, +173.7 | −0.185, −0.185, −0.185 |

(full output: `analysis_out/selector_online/selector_online_report.md`, per run: `online_per_run.csv`)

## 4. Findings

1. **The pipeline works end to end and is exact.** Export → bundle → load → online features → tree →
   decision → log reproduces the script bit for bit (unit tests on 1,440 rounds; audit of all 2,520 online
   decisions).
2. **Online, the model never left MQTT** (2,520 of 2,520 decisions `model:MQTT_V5`, 0 switches in all
   12 runs), while the same tree replayed offline switches (2.0 and 2.7 switches per run in `sil_scen_alternating`
   and `sil_scen_wifi_congestion`).
   Cause, from the logged features: online only the selected path is attempted, so BLE and Matter are
   never attempted and keep their "no data" values (`f_med_MATTER` = 1,031.5 ms penalty,
   `f_last_ok_BLE` = 0, `f_last_ok_MATTER` = 0) in every decision. With those values the tree goes
   `f_med_MATTER > 209.82 → f_last_ok_BLE ≤ 0.5 → MQTT_V5`, a branch that does not look at MQTT's own
   features, so MQTT failures cannot move it. In the training data every path is measured in every round
   (FIXED round-robin), so these features are always populated. **This is a train/serve mismatch:
   features of paths the policy does not choose are not observable online.**
3. Consequence: where MQTT is good (`sil_baseline`, `sil_scen_ble_degrade`) the model beat naive failover
   (which stays on BLE) in 2 of 3 seeds per profile. Where MQTT is impaired it was worse: success 0.80 vs
   0.985 in `sil_scen_alternating` (MQTT outage windows) and 0.95 vs 1.00 in `sil_scen_wifi_congestion`,
   with a much higher mean cost.
4. **Offline replay overstates the online model.** In-sample FROZEN_TREE replay predicted 0.983 / 25.4 ms
   (alternating) and 0.994 / 32.7 ms (wifi congestion); online gave 0.800 / 208.7 ms and 0.950 / 147.5 ms.
   The replay sees every path's outcome each round; the online policy does not (finding 2). Offline numbers
   are also from 60-round FIXED runs whose sequence numbers map differently onto the profiles' impairment
   windows (docs/SIL_RESULTS.md: exact alignment only for `sil_baseline`).
5. **Run-to-run spread on MQTT.** The seed-1 runs (the first block after the warm-up) had much higher MQTT
   latency (`sil_baseline` p50 37.1 ms vs 1.7 ms for seeds 2–3; `sil_scen_ble_degrade` 8.9 vs 1.6–2.0 ms)
   while the host 1-minute load average was higher (8.8–10.9 before the four seed-1 runs vs 5.9–7.3 before
   the seed-2/3 runs of these two profiles). This is
   emulator/host overhead, not the model (the model chose MQTT throughout); it explains the sign changes in
   the baseline and ble_degrade cost differences.

## 5. What this does not show, and next steps (Part 2)

* Trained and evaluated on **simulated** profiles; online conditions are the training conditions
  (no hold-out profile online). Not a thesis result about real paths.
* The features need **observations of unselected paths**. Options for Part 2: periodic probing of
  non-selected paths (a measured, logged exploration budget), features that encode "not observed"
  explicitly (e.g. attempts in window, time since last attempt) and training on data that has the online
  observation pattern (logged decisions instead of round-robin), or a policy trained with partial feedback
  (bandit-style).
* 3 runs per profile; differences are described per seed, no significance test is claimed.
* Emulator with 1 vCPU, debuggable build; host load varied between runs (finding 5).

## 6. Files

| Path | Content |
|---|---|
| `analysis_out/selector/frozen_selector.json` | frozen model incl. structured tree and `model_version` (also the app asset) |
| `analysis_in/selector_online/` | 12 online MODEL_BASED_SELECTOR exports (+ `host_warmup/`) |
| `analysis_out/selector_online/` | report, per-run table, decision audit |
| `build_logs/selector_online/` | run log, unit test logs, build checks, import check, emulator/broker/simulator logs |
| `tools/analysis/selector_online_report.py` | analysis + decision audit |
