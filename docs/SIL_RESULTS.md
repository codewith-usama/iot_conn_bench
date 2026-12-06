# SIL results — Thesis Part 1 (ALL DATA SIMULATED)

> **Everything in this document is SIMULATED.** It comes from the software-in-the-loop build
> (`silMode=true`): BLE and Matter are `SimulatedPathAdapter`s (seeded log-normal latency + injected
> profile, no radio, no Matter stack); MQTT v5 uses the real HiveMQ client and a real Mosquitto broker
> on the Mac, talking to a Python device simulator. Every exported record has
> `execution_mode = SIMULATED`. These data validate the harness (timing, correlation, failure
> accounting, export, selector pipeline). **They are not evidence about BLE, Wi-Fi or Matter behaviour,
> and no number here is a thesis finding about connectivity.**

Run date: 2026-12-07 (local time). Base commit: `c83f846` + the SIL changes committed with this file.

## 1. What ran

| Item | Value |
|---|---|
| Host | MacBook (Apple silicon), macOS (Darwin 25.0.0) |
| Emulator | AVD `Medium_Phone_API_36`, `sdk_gphone64_arm64`, Android 16 (API 36) |
| App | SIL debug APK, `flutter build apk --debug --android-project-arg=silMode=true` (Flutter 3.44.6); SHA-1 `4568ce6067372573b6a3b33f29c83b4d43ed27b4` |
| Broker | Mosquitto 2.1.4, `~/mosquitto/lab.conf` as in `docs/MQTT_BROKER.md` (plain TCP 1883, anonymous, lab only); app reached it at `10.0.2.2` |
| MQTT 5 evidence | broker log `New client connected ... as iotbench-sil (p5, c1, k60)`; app `mqtt.negotiatedVersion = MQTT_5_0`, `mqtt.connackReason = SUCCESS` (`build_logs/sil/setup*.log`, `mosquitto.log`) |
| Device | `tools/sil/mqtt_device_sim.py` (paho-mqtt 2.2.0, MQTTv5), no fault injection (`--dup-ack-prob/--wrong-id-prob/--wrong-state-prob` = 0) |
| Profiles | `tools/sil/profiles.json` (`seed` 20261207), unchanged during all runs |
| Analysis | `~/thesis-venv`: Python 3.13, numpy 2.5.5, pandas 3.1.2, scikit-learn 1.9.1 |

### Settings (docs/SIL.md section 4)

| Setting | FIXED runs | NAIVE_FAILOVER runs |
|---|---|---|
| Protocols | BLE, MQTT_V5, MATTER | BLE, MQTT_V5, MATTER (priority in that order) |
| Operation | WRITE_STATE, values 1, 0 | same |
| Warm-up / measured | 10 / 60 **per path** (210 operations, sequences 0–209) | 10 / **200** decisions (210 operations, sequences 0–209) |
| Timeout / inter-op delay | 1000 ms / 100 ms | same |
| Order | ROUND_ROBIN (seed 42) | n/a (policy picks one path per sequence) |
| Selection | FIXED | NAIVE_FAILOVER, *multipath declared* |
| MQTT | QoS 1, client id `iotbench-sil`, `thesis/sil/cmd` / `thesis/sil/ack`, codec from `docs/DEVICE_CONTRACT.md` | same |
| Replicates | 3 per profile, each in its own session | 3 per profile, each in its own session |

The failover runs use measured 200 so that their schedule covers the same sequence range (0–209) as a
FIXED 3-path run; see section 5.

### How many runs

| Block | Profiles | Runs | Status |
|---|---|---|---|
| Pilot (test run, not a replicate) | `sil_baseline` FIXED, labels `sil_baseline;pilot` | 1 | COMPLETED; in `analysis_in/pilot/`, excluded from all tables except where stated |
| FIXED | all 8 profiles | 24 (8 × 3) | 24 COMPLETED, first attempt |
| NAIVE_FAILOVER | `sil_baseline`, `sil_scen_ble_degrade`, `sil_scen_wifi_congestion`, `sil_scen_alternating` | 12 (4 × 3) | 12 COMPLETED, first attempt |

FIXED runs: 02:08–02:29; failover runs: 02:29–02:36. 36 sessions + pilot = 37 sessions, one run each.

### Failures and interruptions

- **No run failed, was interrupted or was rerun.** `analysis_in/failed/` does not exist because nothing
  had to go there. Per-run status, wall time and load: `build_logs/sil/batch_runs.jsonl`.
- **No superseded runs.** The driver was changed to measured 200 for failover runs before any failover
  run had started. The first batch process (which still held the 60-measured setting) was stopped right
  after it logged the 24th FIXED run, and the app then showed no open session (25 sessions in its database
  = pilot + 24). The failover runs came from a second batch process that skipped completed jobs.
- Emulator state before every run (checked by the driver): screen awake, app resumed in the foreground,
  all three adapters CONNECTED (reconnect if not; never needed). No other work was started on the Mac
  during runs. The host's 1-min load average just before each run was 3.3–5.8 for FIXED runs and
  3.0–7.9 for failover runs (rising during failover replicates 2–3; cause not identified). It is logged
  per run in `batch_runs.jsonl`.

### Integrity checks

- `recompute_metrics.py` on all 36 sessions (CSV against the app's JSON summaries): **36/36 reproduced
  exactly** (`analysis_out/recompute/`).
- MQTT correlation (pilot + 36 sessions): every MQTT_V5 success has a matching command in the device
  simulator's log, and no injected MQTT failure reached the device (`analysis_out/mqtt_device_correlation.txt`):

```
SIMULATED: MQTT_V5 records (pilot + 36 sessions, incl. warm-up): 2386
MQTT_V5 successes: 2272 | with a matching command in the device simulator log: 2272
MQTT_V5 failures: 114 | of which reached the device simulator: 0
device simulator cmd events: 2272 | events by fault: {'none': 2272}
```

- Hardware build isolation (before the runs): `flutter build apk --debug` (no `silMode`) builds;
  `BuildConfig.SIL_MODE = false`; the dex has no `SimulatedPathAdapter`, `SilProfiles`,
  `SilMqttWrapper` or `SIL_CMD` (`build_logs/sil/hw_buildconfig.txt`, `hw_dex_check.txt`). The SIL
  APK was then rebuilt (`SIL_MODE = true`) and reinstalled.

## 2. Results tables (SIMULATED)

The tables below are generated by `tools/analysis/sil_report_tables.py` (copy in
`analysis_out/sil_tables.md`; per-run values in `analysis_out/sil_fixed_per_run.csv` and
`sil_failover_online_per_run.csv`). Percentiles are nearest-rank over successful measured operations;
failures are not latency samples. "Mean [min–max]" is over the 3 runs.

### Run inventory (measured operations per run, SIMULATED)

| Profile | Selection | Runs | Measured ops per run | Paths per run |
|---|---|---|---|---|
| `sil_baseline` | FIXED | 3 | 180 | 3 |
| `sil_baseline` | NAIVE_FAILOVER | 3 | 200 | 1 |
| `sil_delay` | FIXED | 3 | 180 | 3 |
| `sil_loss` | FIXED | 3 | 180 | 3 |
| `sil_outage_ble` | FIXED | 3 | 180 | 3 |
| `sil_outage_wifi` | FIXED | 3 | 180 | 3 |
| `sil_scen_alternating` | FIXED | 3 | 180 | 3 |
| `sil_scen_alternating` | NAIVE_FAILOVER | 3 | 200 | 3 |
| `sil_scen_ble_degrade` | FIXED | 3 | 180 | 3 |
| `sil_scen_ble_degrade` | NAIVE_FAILOVER | 3 | 200 | 2 |
| `sil_scen_wifi_congestion` | FIXED | 3 | 180 | 3 |
| `sil_scen_wifi_congestion` | NAIVE_FAILOVER | 3 | 200 | 1 |

### FIXED round-robin runs: per profile and path (SIMULATED; mean of 3 runs, [min–max])

| Profile | Path | Success rate | Timeouts / run | p50 ms | p95 ms |
|---|---|---|---|---|---|
| `sil_baseline` | BLE | 1.000 [1.000–1.000] | 0.0 [0.0–0.0] | 24.9 [24.1–26.3] | 56.4 [47.6–73.3] |
| `sil_baseline` | MQTT_V5 | 1.000 [1.000–1.000] | 0.0 [0.0–0.0] | 6.9 [1.8–16.9] | 43.0 [3.4–120.9] |
| `sil_baseline` | MATTER | 1.000 [1.000–1.000] | 0.0 [0.0–0.0] | 47.0 [43.1–54.1] | 78.0 [70.4–92.7] |
| `sil_delay` | BLE | 1.000 [1.000–1.000] | 0.0 [0.0–0.0] | 125.0 [124.2–125.4] | 151.1 [149.5–152.7] |
| `sil_delay` | MQTT_V5 | 1.000 [1.000–1.000] | 0.0 [0.0–0.0] | 107.3 [103.4–114.6] | 142.0 [122.8–177.6] |
| `sil_delay` | MATTER | 1.000 [1.000–1.000] | 0.0 [0.0–0.0] | 145.5 [143.2–149.0] | 184.2 [182.6–185.2] |
| `sil_loss` | BLE | 0.900 [0.900–0.900] | 6.0 [6.0–6.0] | 24.6 [22.8–27.2] | 50.4 [41.3–67.3] |
| `sil_loss` | MQTT_V5 | 0.900 [0.900–0.900] | 6.0 [6.0–6.0] | 3.8 [2.1–7.3] | 32.3 [6.0–84.7] |
| `sil_loss` | MATTER | 0.833 [0.833–0.833] | 10.0 [10.0–10.0] | 48.7 [47.5–50.8] | 80.9 [80.3–81.5] |
| `sil_outage_ble` | BLE | 0.783 [0.783–0.783] | 13.0 [13.0–13.0] | 24.8 [24.1–25.2] | 41.9 [39.1–47.4] |
| `sil_outage_ble` | MQTT_V5 | 1.000 [1.000–1.000] | 0.0 [0.0–0.0] | 2.5 [2.0–3.0] | 10.0 [6.7–15.2] |
| `sil_outage_ble` | MATTER | 1.000 [1.000–1.000] | 0.0 [0.0–0.0] | 47.5 [47.2–47.8] | 70.8 [70.6–71.0] |
| `sil_outage_wifi` | BLE | 1.000 [1.000–1.000] | 0.0 [0.0–0.0] | 26.4 [24.2–29.5] | 51.1 [44.3–60.3] |
| `sil_outage_wifi` | MQTT_V5 | 0.767 [0.767–0.767] | 14.0 [14.0–14.0] | 5.6 [1.8–12.9] | 60.0 [5.0–169.4] |
| `sil_outage_wifi` | MATTER | 0.783 [0.783–0.783] | 13.0 [13.0–13.0] | 45.0 [43.4–47.3] | 102.4 [87.7–131.4] |
| `sil_scen_ble_degrade` | BLE | 0.867 [0.867–0.867] | 8.0 [8.0–8.0] | 174.2 [173.8–174.5] | 228.5 [222.6–239.4] |
| `sil_scen_ble_degrade` | MQTT_V5 | 1.000 [1.000–1.000] | 0.0 [0.0–0.0] | 8.5 [1.8–21.5] | 69.5 [4.4–190.2] |
| `sil_scen_ble_degrade` | MATTER | 1.000 [1.000–1.000] | 0.0 [0.0–0.0] | 50.1 [49.4–51.4] | 104.2 [102.2–107.8] |
| `sil_scen_wifi_congestion` | BLE | 1.000 [1.000–1.000] | 0.0 [0.0–0.0] | 23.3 [23.2–23.3] | 43.3 [42.5–43.8] |
| `sil_scen_wifi_congestion` | MQTT_V5 | 0.933 [0.933–0.933] | 4.0 [4.0–4.0] | 157.8 [157.3–158.2] | 247.7 [247.1–249.0] |
| `sil_scen_wifi_congestion` | MATTER | 0.950 [0.950–0.950] | 3.0 [3.0–3.0] | 196.2 [195.6–197.0] | 303.8 [303.5–304.2] |
| `sil_scen_alternating` | BLE | 0.767 [0.767–0.767] | 14.0 [14.0–14.0] | 25.5 [24.2–27.7] | 43.6 [41.2–47.1] |
| `sil_scen_alternating` | MQTT_V5 | 0.783 [0.783–0.783] | 13.0 [13.0–13.0] | 2.5 [1.8–3.6] | 39.2 [3.3–110.1] |
| `sil_scen_alternating` | MATTER | 0.767 [0.767–0.767] | 14.0 [14.0–14.0] | 46.6 [45.4–48.8] | 65.5 [61.6–71.9] |

### Emulator/app overhead on `sil_baseline` (observed p50 − model median, SIMULATED)

| Path | Model median ms | Observed p50 per run (ms) | Overhead per run (ms) | Overhead mean [min–max] ms |
|---|---|---|---|---|
| BLE | 25 | 26.27, 24.22, 24.14 | 1.27, -0.78, -0.86 | -0.12 [-0.86–1.27] |
| MQTT_V5 | 0 | 16.88, 1.94, 1.83 | 16.88, 1.94, 1.83 | 6.88 [1.83–16.88] |
| MATTER | 45 | 54.06, 43.13, 43.86 | 9.06, -1.87, -1.14 | 2.01 [-1.87–9.06] |

### Injection check (FIXED runs): inside vs outside each profile's sequence window (pooled over 3 runs)

| Profile | Path | Ops in window | Success in window | p50 in window ms | Ops outside | Success outside | p50 outside ms |
|---|---|---|---|---|---|---|---|
| `sil_delay` | BLE | 180 | 1.000 | 125.3 | 0 | – | – |
| `sil_delay` | MQTT_V5 | 180 | 1.000 | 109.4 | 0 | – | – |
| `sil_delay` | MATTER | 180 | 1.000 | 144.3 | 0 | – | – |
| `sil_loss` | BLE | 180 | 0.900 | 24.7 | 0 | – | – |
| `sil_loss` | MQTT_V5 | 180 | 0.900 | 2.6 | 0 | – | – |
| `sil_loss` | MATTER | 180 | 0.833 | 47.9 | 0 | – | – |
| `sil_outage_ble` | BLE | 39 | 0.000 | – | 141 | 1.000 | 25.0 |
| `sil_outage_wifi` | MQTT_V5 | 42 | 0.000 | – | 138 | 1.000 | 2.3 |
| `sil_outage_wifi` | MATTER | 39 | 0.000 | – | 141 | 1.000 | 44.4 |
| `sil_scen_ble_degrade` | BLE | 159 | 0.849 | 181.2 | 21 | 1.000 | 29.2 |
| `sil_scen_wifi_congestion` | MQTT_V5 | 102 | 0.882 | 205.0 | 78 | 1.000 | 2.1 |
| `sil_scen_wifi_congestion` | MATTER | 99 | 0.909 | 246.7 | 81 | 1.000 | 53.2 |
| `sil_scen_alternating` | BLE | 42 | 0.000 | – | 138 | 1.000 | 25.5 |
| `sil_scen_alternating` | MQTT_V5 | 39 | 0.000 | – | 141 | 1.000 | 2.1 |
| `sil_scen_alternating` | MATTER | 42 | 0.000 | – | 138 | 1.000 | 46.8 |

### Online NAIVE_FAILOVER runs vs offline replay of NAIVE_FAILOVER (SIMULATED; failure cost 1113 ms as in sil_selector.py)

Online: 3 runs per profile, 200 measured decisions each (mean [min–max]). Offline: sil_selector.py replay on the 3 FIXED runs of the same profile (60 rounds each). Exact comparison only for `sil_baseline` (see text).

| Profile | Online success | Offline success | Online mean cost ms | Offline mean cost ms | Online switches / run | Offline switches / run | Online path share BLE / MQTT / MATTER |
|---|---|---|---|---|---|---|---|
| `sil_baseline` | 1.000 [1.000–1.000] | 1.000 | 32.9 [32.2–33.6] | 30.0 | 0.0 [0.0–0.0] | 0.0 | 1.00 / 0.00 / 0.00; 1.00 / 0.00 / 0.00; 1.00 / 0.00 / 0.00 |
| `sil_scen_alternating` | 0.985 [0.985–0.985] | 0.950 | 37.8 [37.2–38.5] | 75.8 | 3.0 [3.0–3.0] | 3.0 | 0.59 / 0.40 / 0.01; 0.59 / 0.40 / 0.01; 0.59 / 0.40 / 0.01 |
| `sil_scen_ble_degrade` | 0.995 [0.995–0.995] | 0.983 | 39.8 [39.6–40.0] | 38.8 | 1.0 [1.0–1.0] | 1.7 | 0.34 / 0.66 / 0.00; 0.34 / 0.66 / 0.00; 0.34 / 0.66 / 0.00 |
| `sil_scen_wifi_congestion` | 1.000 [1.000–1.000] | 1.000 | 31.8 [31.5–32.4] | 25.9 | 0.0 [0.0–0.0] | 0.0 | 1.00 / 0.00 / 0.00; 1.00 / 0.00 / 0.00; 1.00 / 0.00 / 0.00 |

### Sequence-aligned injection check: online failover ops vs FIXED ops of the same path, inside/outside the window (SIMULATED)

| Profile | Path | Online ops in window | Online success in window | FIXED success in window | Online ops outside | Online success outside | FIXED success outside | Online p50 outside ms | FIXED p50 outside ms |
|---|---|---|---|---|---|---|---|---|---|
| `sil_baseline` | BLE | 0 | – | – | 600 | 1.000 | 1.000 | 26.2 | 24.9 |
| `sil_scen_alternating` | BLE | 3 | 0.000 | 0.000 | 354 | 1.000 | 1.000 | 26.4 | 25.5 |
| `sil_scen_alternating` | MQTT_V5 | 3 | 0.000 | 0.000 | 237 | 1.000 | 1.000 | 2.6 | 2.1 |
| `sil_scen_alternating` | MATTER | 3 | 0.000 | 0.000 | 0 | – | 1.000 | – | 46.8 |
| `sil_scen_ble_degrade` | BLE | 84 | 0.964 | 0.849 | 120 | 1.000 | 1.000 | 28.8 | 29.2 |
| `sil_scen_ble_degrade` | MQTT_V5 | 0 | – | – | 396 | 1.000 | 1.000 | 2.5 | 2.5 |
| `sil_scen_wifi_congestion` | BLE | 0 | – | – | 600 | 1.000 | 1.000 | 26.4 | 23.3 |

### Emulator/app overhead (SIMULATED)

**All simulated latencies are model + emulator/app overhead.** For BLE and Matter the latency is a
sampled model value plus everything the emulator, the coroutine scheduler and the app add around it.
For MQTT the model median is 0: its latency is entirely the real client → broker → Python device →
broker → client loop through the emulator's NAT, so on MQTT "overhead" is the whole value. The
overhead table above uses the three FIXED `sil_baseline` runs:

- BLE and Matter p50 are within about ±2 ms of the model median in runs 2 and 3. Run 1 is higher
  (BLE +1.3 ms, Matter +9.1 ms, MQTT 16.9 ms against 1.8–1.9 ms in runs 2–3).
- The **pilot** run (first run, about 5 minutes after a cold emulator boot; same SIL source, installed before the hardware-build check and the reinstall) was much
  higher: BLE p50 37.53 ms (+12.5), Matter 59.33 ms (+14.3), MQTT 57.13 ms
  (`build_logs/sil/pilot_recompute.log`). The overhead is not constant; it was largest early in the
  emulator's life. Treat the first runs after a boot as warm-up for the host.
- Because the injected random draws are identical across the 3 runs (section 4), the spread between
  replicates here is the emulator/app/MQTT timing variability alone.

## 3. Offline selector replay (`sil_selector.py`) — SIMULATED, pipeline demonstration only

**This is a demonstration that the selector pipeline works end to end on injected profiles. It is not a
thesis finding.** The models learn the profiles we wrote into `profiles.json`. Every number depends on
assumed base latencies and hand-made impairment windows, and the thesis selector will be trained on
hardware data in Part 2.

Input: the 24 FIXED runs (the script ignores non-FIXED records), 1440 complete round-robin rounds.
Failure cost = 1113 ms (longest failed operation, the script's default). TREE and LOGREG are scored
leave-one-condition-out. Full output: `analysis_out/selector/` (`selector_report.md`,
`selector_results.csv`, `selector_rounds.csv`, `frozen_selector.json`, `stdout.txt`).

All conditions pooled:

```
cond         policy  rounds  success_rate  mean_cost_ms  median_cost_ms  regret_ms  switches
 ALL      FIXED_BLE    1440         0.915       147.711          31.296    125.438         0
 ALL  FIXED_MQTT_V5    1440         0.923       120.884           3.337     98.611         0
 ALL   FIXED_MATTER    1440         0.917       163.709          55.304    141.436         0
 ALL NAIVE_FAILOVER    1440         0.975        62.058          22.547     39.785        44
 ALL          RULES    1440         0.981        49.968           4.966     27.695       128
 ALL           TREE    1440         0.962        78.648           3.658     56.375       124
 ALL         LOGREG    1440         0.965        74.329           3.553     52.055        90
 ALL         ORACLE    1440         1.000        22.273           3.337      0.000       216
```

Success rate per condition:

```
policy                    FIXED_BLE  FIXED_MQTT_V5  FIXED_MATTER  NAIVE_FAILOVER  RULES   TREE  LOGREG  ORACLE
cond                                                                                                          
sil_baseline                  1.000          1.000         1.000           1.000  1.000  1.000   1.000     1.0
sil_delay                     1.000          1.000         1.000           1.000  1.000  1.000   1.000     1.0
sil_loss                      0.900          0.900         0.833           0.883  0.900  0.883   0.883     1.0
sil_outage_ble                0.783          1.000         1.000           0.983  1.000  1.000   1.000     1.0
sil_outage_wifi               1.000          0.767         0.783           1.000  0.983  0.917   0.950     1.0
sil_scen_alternating          0.767          0.783         0.767           0.950  0.967  0.967   0.950     1.0
sil_scen_ble_degrade          0.867          1.000         1.000           0.983  0.994  1.000   1.000     1.0
sil_scen_wifi_congestion      1.000          0.933         0.950           1.000  1.000  0.933   0.933     1.0
```

Mean regret vs the offline oracle per condition (ms):

```
policy                    FIXED_BLE  FIXED_MQTT_V5  FIXED_MATTER  NAIVE_FAILOVER  RULES   TREE  LOGREG  ORACLE
cond                                                                                                          
sil_baseline                   21.7            5.5          40.6            21.7    5.5    5.5     5.5     0.0
sil_delay                      20.5            5.5          43.7            20.5    7.7    9.3     5.5     0.0
sil_loss                      127.6          110.6         219.3           137.6  116.1  131.1   130.8     0.0
sil_outage_ble                257.8            0.0          44.8            19.7    0.2    0.8     0.0     0.0
sil_outage_wifi                16.6          257.1         268.7            16.6   26.5   95.8    60.2     0.0
sil_scen_alternating          269.4          238.2         283.0            65.0   39.7   36.8    56.5     0.0
sil_scen_ble_degrade          279.6            8.0          42.8            26.9   13.5    7.6     8.0     0.0
sil_scen_wifi_congestion       10.2          164.1         188.5            10.2   12.3  164.1   150.0     0.0
```

## 4. Limitations found in this SIMULATED campaign

1. **Replicates share the same injected random draws.** `SilProfiles` seeds each profile's RNG with
   `profiles.json seed + profile name hash` and resets it at the start of every run. The 3 runs of a
   profile therefore have the same loss sequence numbers (for example `sil_loss`: identical failure
   sequences on every path in all 3 runs), the same jitter and the same base-latency samples. The
   3 online failover runs per profile also show identical success rates, switches and path shares. So
   the replicates measure harness/emulator repeatability, **not** sampling variability of the model,
   and they must not be treated as independent samples of the injected distributions. Suggested fix
   (not applied; it changes the profile engine): mix the run id or a per-run seed into the RNG seed and
   record that seed in the run metadata.
2. **Impairments are keyed to sequence numbers, not time** (section 5).
3. MQTT loss and outage are injected in the app-side wrapper before the command is published, so they
   exercise failure accounting and timeouts but not broker or network behaviour.
4. Base latencies (BLE median 25 ms, Matter 45 ms) are assumptions, not measurements.

## 5. Online NAIVE_FAILOVER vs offline replay (consistency check, SIMULATED)

**How impairment windows line up.** Profile windows are keyed to the schedule **sequence number**
(warm-up included). In a FIXED round-robin run, one round = three sequences (BLE, MQTT_V5, MATTER), so
the measured rounds 0–59 cover sequences 30–209. In an online failover run, **one sequence = one
selection decision**, and the 200 measured decisions cover sequences 10–209. With measured 200 both
designs cover the same sequence range 0–209, so every window happens in both. But a window of *k*
sequences spans about *k*/3 rounds in the offline replay and *k* decisions online. Windows also start
in a different place relative to the warm-up (FIXED warm-up takes sequences 0–29, online warm-up 0–9).
Failover also only uses one path at a time, so online it sees only the impairments on the path it is on.
**The online-versus-offline comparison is therefore approximate for the scenario profiles and exact
only for `sil_baseline`** (no window: both must stay on BLE for the whole run with no failure).

What the comparison shows (tables "Online NAIVE_FAILOVER runs vs offline replay" and "Sequence-aligned
injection check" above):

- `sil_baseline` (exact): online and offline both have success 1.000 and 0 switches, and stay on BLE.
  Mean cost is 32.9 [32.2–33.6] ms online vs 30.0 ms offline. That is a difference in mean BLE latency
  between the two sets of runs (the cause was not investigated), not a difference in behaviour.
- `sil_scen_wifi_congestion`: the window only affects MQTT and Matter. Both online and offline stay on
  BLE all run (success 1.000, 0 switches), so the behaviour matches; costs differ by BLE latency only.
- `sil_scen_ble_degrade` and `sil_scen_alternating`: both modes leave BLE once it fails and recover
  success on the next path (online 0.995 and 0.985, offline 0.983 and 0.950). The success rates and
  costs are not expected to match, because a window covers 3× more online decisions than offline rounds
  and the failure cost is paid once per failover, not per round. Switch counts match for
  `sil_scen_alternating` (3 per run in both).
- Sequence-aligned check: for the same path and the same window, online and FIXED operations agree
  (outages 0.000 success in both; outside the windows 1.000 in both, similar p50). The one apparent
  difference, BLE inside the `sil_scen_ble_degrade` window (online 0.964 vs FIXED 0.849), is a
  selection effect: online failover stays on BLE only while it succeeds and leaves after the first
  failure, so its in-window BLE operations are a run of successes ending in one failure.
- Online and offline failover use the same rule here: priority BLE → MQTT_V5 → MATTER, stay until a
  failure, then move to the next path. The online policy also skips paths that are not CONNECTED, which
  never happened in these runs.

**Part 2 improvement:** key impairment windows to **elapsed time since run start** (or wall-clock
segments recorded in run metadata) instead of sequence number. Then a window covers the same time span
whatever the selection mode, and online and offline policies can be compared directly on scenario
profiles.

## 6. Debug adb hook (SIL builds only)

`android/app/src/sil/kotlin/com/thesis/iotconnbench/platform/paths/SilDebugHook.kt`

- **What it calls:** it registers a broadcast receiver for action `com.thesis.iotconnbench.SIL_CMD`.
  Each broadcast carries a method name and base64 JSON arguments. It calls the **same**
  `ResearchChannel.onMethodCall` handler that the Flutter UI uses (`saveConfig`, `discover`,
  `selectDevice`, `connect`, `startSession`, `startRun`, `getStatus`, `listRuns`, `endSession`,
  `exportSession` with `pickFolder=false`, ...). Validation, the runner, persistence and export are
  identical to UI-driven runs. The result is written to
  `/storage/emulated/0/Android/data/com.thesis.iotconnbench/files/sil_hook/<id>.json`.
- **SIL-only:** the class exists in `src/sil/` and is compiled only with `silMode=true`. Hardware builds
  compile `src/hw/.../SilDebugHook.kt`, a no-op that registers nothing (verified: no `SIL_CMD` string
  in the hardware dex). Within SIL builds it also returns without registering unless
  `BuildConfig.DEBUG`. `MainActivity` calls `SilDebugHook.register` and unregisters it when the engine
  is cleaned up.
- **Exposure:** on API 33+ the receiver is registered `RECEIVER_EXPORTED` so that `adb shell am
  broadcast` can reach it. Any app on the same device could therefore drive a SIL debug build. That is
  acceptable on the lab emulator, and it is why the hook is not in hardware or release builds.
- Host driver: `tools/sil/sil_driver.py` (`setup`, `status`, `run`, `batch`). It also checks the
  screen and foreground state before each run, keeps and marks failed or interrupted runs (exported to
  `analysis_in/failed/`) and reruns them, and resumes a batch by skipping completed jobs.

## 7. Reproduce

```bash
cd ~/development/iot_conn_bench
ADB=~/Library/Android/sdk/platform-tools/adb

# 0. hardware build must not contain SIL code
~/development/flutter/bin/flutter build apk --debug
grep SIL_MODE build/app/generated/source/buildConfig/debug/com/thesis/iotconnbench/BuildConfig.java   # false
unzip -o -q build/app/outputs/flutter-apk/app-debug.apk 'classes*.dex' -d /tmp/hwdex && \
  for f in /tmp/hwdex/*.dex; do strings -a $f; done | grep -c -E 'SimulatedPathAdapter|SIL_CMD'       # 0

# 1. SIL build, emulator, install
~/development/flutter/bin/flutter build apk --debug --android-project-arg=silMode=true
~/Library/Android/sdk/emulator/emulator -avd Medium_Phone_API_36 -no-snapshot-save -no-boot-anim &
$ADB wait-for-device; $ADB install -r build/app/outputs/flutter-apk/app-debug.apk
$ADB shell svc power stayon true; $ADB shell settings put system screen_off_timeout 2147483647
$ADB shell am start -W -n com.thesis.iotconnbench/.MainActivity

# 2. broker + device simulator (lab.conf as in docs/MQTT_BROKER.md)
mkdir -p build_logs/sil
mosquitto -c ~/mosquitto/lab.conf -v > build_logs/sil/mosquitto.log 2>&1 &
~/thesis-venv/bin/python3 -u tools/sil/mqtt_device_sim.py --host 127.0.0.1 \
  --cmd-topic thesis/sil/cmd --ack-topic thesis/sil/ack \
  --log build_logs/sil/device_sim_events.log > build_logs/sil/device_sim.log 2>&1 &

# 3. configure + connect (docs/SIL.md section 3), pilot, all runs
source ~/thesis-venv/bin/activate
python3 tools/sil/sil_driver.py setup
python3 tools/sil/sil_driver.py run sil_baseline --tag pilot --rep 0 --out analysis_in/pilot
python3 tools/sil/sil_driver.py batch --reps 3      # 24 FIXED + 12 NAIVE_FAILOVER (measured 200)

# 4. analysis
mkdir -p analysis_out/recompute
for c in analysis_in/*.records.csv; do b=$(basename $c .records.csv)
  python3 tools/analysis/recompute_metrics.py $c analysis_in/$b.session.json > analysis_out/recompute/$b.txt; done
python3 tools/analysis/sil_selector.py analysis_in/*.records.csv --out analysis_out/selector
python3 tools/analysis/sil_report_tables.py analysis_in/*.records.csv --selector analysis_out/selector \
  --out analysis_out/sil_tables.md
```

Because the profile RNG is re-seeded per run (section 4), a rerun reproduces the same injected draws.
Measured latencies still vary with emulator and host timing.

## 8. Files

| Path | Content |
|---|---|
| `analysis_in/*.{records.csv,session.json,summary.txt}` | 36 session exports (24 FIXED, 12 NAIVE_FAILOVER) |
| `analysis_in/pilot/` | the pilot `sil_baseline` run |
| `analysis_out/recompute/` | per-session independent recomputation (36 × OK) |
| `analysis_out/selector/` | `sil_selector.py` outputs |
| `analysis_out/sil_tables.md`, `sil_*_per_run.csv`, `mqtt_device_correlation.txt` | tables and checks in this document |
| `build_logs/sil/` | broker, simulator, emulator, build and driver logs; `batch_runs.jsonl` (per-run status) |
