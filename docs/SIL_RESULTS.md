# SIL results — Thesis Part 1 (ALL DATA SIMULATED)

> **Everything in this document is SIMULATED.** It comes from the software-in-the-loop build
> (`silMode=true`): BLE and Matter are `SimulatedPathAdapter`s (seeded log-normal latency + injected
> profile, no radio, no Matter stack); MQTT v5 uses the real HiveMQ client and a real Mosquitto broker
> on the Mac, talking to a Python device simulator. Every exported record has
> `execution_mode = SIMULATED`. These data validate the harness (timing, correlation, failure
> accounting, export, selector pipeline). **They are not evidence about BLE, Wi-Fi or Matter behaviour,
> and no number here is a thesis finding about connectivity.**

Run date: 2026-12-07 (local time). Data in this document: the **seeded batch** (36 sessions, 02:56–03:23), committed with this file.

> The first batch (02:08–02:36, commit `ec5130a`) is superseded: its SIL RNG was re-seeded identically for every run, so the 3 replicates of each profile replayed the same injected draws; it is kept in `analysis_in/superseded_same_seed/` and `analysis_out/superseded_same_seed/`.

## 1. What ran

| Item | Value |
|---|---|
| Host | MacBook (Apple silicon), macOS (Darwin 25.0.0) |
| Emulator | AVD `Medium_Phone_API_36`, `sdk_gphone64_arm64`, Android 16 (API 36) |
| App | SIL debug APK, `flutter build apk --debug --android-project-arg=silMode=true` (Flutter 3.44.6, Matter enabled as in the default build); SHA-1 `59a0fd3bb32425a05562f5ee23dce834e7328ac9` |
| Broker | Mosquitto 2.1.4, `~/mosquitto/lab.conf` as in `docs/MQTT_BROKER.md` (plain TCP 1883, anonymous, lab only); app reached it at `10.0.2.2` |
| MQTT 5 evidence | broker log `New client connected ... as iotbench-sil (p5, c1, k60)`; app `mqtt.negotiatedVersion = MQTT_5_0`, `mqtt.connackReason = SUCCESS` (`build_logs/sil/setup*.log`, `mosquitto.log`) |
| Device | `tools/sil/mqtt_device_sim.py` (paho-mqtt 2.2.0, MQTTv5), no fault injection (`--dup-ack-prob/--wrong-id-prob/--wrong-state-prob` = 0) |
| Profiles | `tools/sil/profiles.json` (`seed` 20261207), unchanged during all runs; per-run seeding in section 1a |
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
| `randomSeed` | 1, 2, 3 for replicates 1–3 | 1, 2, 3 for replicates 1–3 |

The failover runs use measured 200 so that their schedule covers the same sequence range (0–209) as a
FIXED 3-path run; see section 5. With ROUND_ROBIN order the run's `randomSeed` does not change the
schedule; it only seeds the SIL injection (section 1a).

### 1a. Seeding

Each simulated path draws from its own RNG, seeded at run start with
**effective seed = profile seed + run `randomSeed`**, where profile seed = `profiles.json` seed (20261207)
+ hash of the profile name, and each path's stream adds a fixed per-path offset
(`PathFactory.applyConditions(labels, randomSeed)`). Replicates 1–3 use `randomSeed` 1, 2, 3, so
their injected loss, jitter and base-latency draws differ and every run can be reproduced exactly. Every
run records `sil.seed.profile`, `sil.seed.run`, `sil.seed.effective` and `sil.<PATH>.rng_seed` in its
adapter metadata (session JSON). The "Replicate seeding check" table in section 2 confirms this from the
exports. The BLE model draws (`sil.base_ms` per operation) differ in all 3 runs of every profile.
Failure patterns differ wherever loss is random. They are identical only where failures come from
fixed outage windows (deterministic by design) or where nothing fails. On the superseded batch the same
check gives "1 of 3" for both columns in every profile.

### How many runs

| Block | Profiles | Runs | Status |
|---|---|---|---|
| Pilot (test run before batch 1, not a replicate) | `sil_baseline` FIXED, labels `sil_baseline;pilot` | 1 | COMPLETED; `analysis_in/pilot/`, not in any table |
| Host warm-up (after the emulator reboot, not a replicate) | `sil_baseline` FIXED, `randomSeed` 0, labels `sil_baseline;host_warmup` | 1 | COMPLETED; `analysis_in/host_warmup/`, not in any table |
| FIXED (seeded) | all 8 profiles | 24 (8 × 3) | 24 COMPLETED, first attempt |
| NAIVE_FAILOVER (seeded) | `sil_baseline`, `sil_scen_ble_degrade`, `sil_scen_wifi_congestion`, `sil_scen_alternating` | 12 (4 × 3) | 12 COMPLETED, first attempt |
| Superseded batch 1 (same seed every run) | same 36 | 36 | all COMPLETED; kept, not used (see note at top) |

Seeded FIXED runs: 02:56–03:17; seeded failover runs: 03:16–03:23. One run per session.

### Failures and interruptions

- **No seeded run failed, was interrupted or was rerun.** `analysis_in/failed/` does not exist
  because nothing had to go there. Per-run status, seed, wall time and load:
  `build_logs/sil/batch_runs_seeded.jsonl` (batch 1: `batch_runs.jsonl`).
- **Emulator storage (before the seeded batch).** Installing the rebuilt APK failed with
  `INSUFFICIENT_STORAGE` (about 500 MB free on a 5.8 GB `/data`, below Android's low-storage threshold).
  First the app's database, preferences and on-device exports were backed up to
  `build_logs/sil/device_backup_before_reinstall/`. Then, with the researcher's approval, the thesis
  app was uninstalled, the emulator rebooted (no wipe) and two unrelated apps (`com.example.netpulse`,
  `dev.fileworkbench.local`) were uninstalled, which gave 1.0 GB free. The SIL APK was then installed
  fresh and configured again with `sil_driver.py setup`. One unscored `host_warmup` run followed the
  reboot.
- Emulator state before every run (checked by the driver): screen awake, app resumed in the foreground,
  all three adapters CONNECTED (reconnect if not; never needed). No other work was started on the Mac
  during runs. The host's 1-min load average just before each run was 2.1–6.6 for FIXED runs and
  2.5–9.1 for failover runs (cause of the peaks not identified). It is logged per run.

### Integrity checks

- `recompute_metrics.py` on all 36 seeded sessions (CSV against the app's JSON summaries): **36/36
  reproduced exactly** (`analysis_out/recompute/`).
- MQTT correlation (36 seeded sessions): every MQTT_V5 success has a matching command in the device
  simulator's log, and no injected MQTT failure reached the device (`analysis_out/mqtt_device_correlation.txt`):

```
SIMULATED: seeded batch, 36 sessions; MQTT_V5 records incl. warm-up: 2386
MQTT_V5 successes: 2270 | with a matching command in the device simulator log: 2270
MQTT_V5 failures: 116 | of which reached the device simulator: 0
```

- Hardware build isolation, rechecked after the seeding change: `flutter build apk --debug` (no
  `silMode`) builds; `BuildConfig.SIL_MODE = false`; the dex has no `SimulatedPathAdapter`,
  `SilProfiles`, `SilMqttWrapper`, `SIL_CMD` or `sil.seed.effective`
  (`build_logs/sil/hw_buildconfig_seeded.txt`, `hw_dex_check_seeded.txt`; first check:
  `hw_buildconfig.txt`, `hw_dex_check.txt`). The SIL APK was then rebuilt (`SIL_MODE = true`).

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

### Replicate seeding check (SIMULATED)

Run seed / effective seed from each run's adapter metadata. 'Distinct failure patterns' = number of different sets of failed (path, sequence) among the runs; 'distinct BLE model draws' compares the per-operation model latency `sil.base_ms` recorded in diagnostics_json (the seeded draw, independent of emulator timing).

| Profile | Selection | Run seeds (rep 1, 2, 3) | Effective seeds | Distinct failure patterns | Distinct BLE model draws |
|---|---|---|---|---|---|
| `sil_baseline` | FIXED | 1, 2, 3 | 899650790, 899650791, 899650792 | 1 of 3 | 3 of 3 |
| `sil_baseline` | NAIVE_FAILOVER | 1, 2, 3 | 899650790, 899650791, 899650792 | 1 of 3 | 3 of 3 |
| `sil_delay` | FIXED | 1, 2, 3 | 809273906, 809273907, 809273908 | 1 of 3 | 3 of 3 |
| `sil_loss` | FIXED | 1, 2, 3 | 461603396, 461603397, 461603398 | 3 of 3 | 3 of 3 |
| `sil_outage_ble` | FIXED | 1, 2, 3 | 1296509806, 1296509807, 1296509808 | 1 of 3 | 3 of 3 |
| `sil_outage_wifi` | FIXED | 1, 2, 3 | 929884946, 929884947, 929884948 | 1 of 3 | 3 of 3 |
| `sil_scen_alternating` | FIXED | 1, 2, 3 | -1027673070, -1027673069, -1027673068 | 1 of 3 | 3 of 3 |
| `sil_scen_alternating` | NAIVE_FAILOVER | 1, 2, 3 | -1027673070, -1027673069, -1027673068 | 1 of 3 | 3 of 3 |
| `sil_scen_ble_degrade` | FIXED | 1, 2, 3 | 1153090157, 1153090158, 1153090159 | 3 of 3 | 3 of 3 |
| `sil_scen_ble_degrade` | NAIVE_FAILOVER | 1, 2, 3 | 1153090157, 1153090158, 1153090159 | 3 of 3 | 3 of 3 |
| `sil_scen_wifi_congestion` | FIXED | 1, 2, 3 | -839761044, -839761043, -839761042 | 3 of 3 | 3 of 3 |
| `sil_scen_wifi_congestion` | NAIVE_FAILOVER | 1, 2, 3 | -839761044, -839761043, -839761042 | 1 of 3 | 3 of 3 |

### FIXED round-robin runs: per profile and path (SIMULATED; mean of 3 runs, [min–max])

| Profile | Path | Success rate | Timeouts / run | p50 ms | p95 ms |
|---|---|---|---|---|---|
| `sil_baseline` | BLE | 1.000 [1.000–1.000] | 0.0 [0.0–0.0] | 25.8 [24.2–28.2] | 45.7 [42.0–47.6] |
| `sil_baseline` | MQTT_V5 | 1.000 [1.000–1.000] | 0.0 [0.0–0.0] | 2.4 [2.1–2.7] | 5.9 [3.0–10.5] |
| `sil_baseline` | MATTER | 1.000 [1.000–1.000] | 0.0 [0.0–0.0] | 45.1 [43.7–46.5] | 96.1 [82.6–116.6] |
| `sil_delay` | BLE | 1.000 [1.000–1.000] | 0.0 [0.0–0.0] | 128.6 [127.8–129.5] | 155.1 [149.2–158.7] |
| `sil_delay` | MQTT_V5 | 1.000 [1.000–1.000] | 0.0 [0.0–0.0] | 106.1 [101.9–113.0] | 122.3 [121.3–123.1] |
| `sil_delay` | MATTER | 1.000 [1.000–1.000] | 0.0 [0.0–0.0] | 147.3 [144.6–152.1] | 197.0 [190.5–209.0] |
| `sil_loss` | BLE | 0.900 [0.850–0.950] | 6.0 [3.0–9.0] | 27.6 [25.2–31.3] | 45.0 [43.4–46.3] |
| `sil_loss` | MQTT_V5 | 0.917 [0.900–0.933] | 5.0 [4.0–6.0] | 2.5 [2.4–2.5] | 7.3 [5.8–10.1] |
| `sil_loss` | MATTER | 0.867 [0.817–0.900] | 8.0 [6.0–11.0] | 45.1 [43.0–49.4] | 86.7 [81.5–96.1] |
| `sil_outage_ble` | BLE | 0.783 [0.783–0.783] | 13.0 [13.0–13.0] | 26.5 [26.0–26.7] | 49.8 [43.0–61.5] |
| `sil_outage_ble` | MQTT_V5 | 1.000 [1.000–1.000] | 0.0 [0.0–0.0] | 2.3 [2.3–2.4] | 4.5 [3.8–5.1] |
| `sil_outage_ble` | MATTER | 1.000 [1.000–1.000] | 0.0 [0.0–0.0] | 48.5 [47.3–49.4] | 88.9 [86.9–90.0] |
| `sil_outage_wifi` | BLE | 1.000 [1.000–1.000] | 0.0 [0.0–0.0] | 26.1 [23.7–29.2] | 44.1 [42.3–47.7] |
| `sil_outage_wifi` | MQTT_V5 | 0.767 [0.767–0.767] | 14.0 [14.0–14.0] | 2.2 [2.2–2.3] | 4.0 [3.9–4.2] |
| `sil_outage_wifi` | MATTER | 0.783 [0.783–0.783] | 13.0 [13.0–13.0] | 46.6 [44.5–48.5] | 87.9 [81.8–97.3] |
| `sil_scen_ble_degrade` | BLE | 0.822 [0.817–0.833] | 10.7 [10.0–11.0] | 177.5 [174.1–181.8] | 221.3 [217.8–226.6] |
| `sil_scen_ble_degrade` | MQTT_V5 | 1.000 [1.000–1.000] | 0.0 [0.0–0.0] | 2.4 [2.3–2.5] | 5.1 [3.8–7.3] |
| `sil_scen_ble_degrade` | MATTER | 1.000 [1.000–1.000] | 0.0 [0.0–0.0] | 43.5 [42.4–44.6] | 76.9 [74.8–78.2] |
| `sil_scen_wifi_congestion` | BLE | 1.000 [1.000–1.000] | 0.0 [0.0–0.0] | 25.8 [24.6–27.5] | 41.3 [35.9–50.7] |
| `sil_scen_wifi_congestion` | MQTT_V5 | 0.928 [0.917–0.933] | 4.3 [4.0–5.0] | 162.0 [157.5–167.5] | 251.6 [249.6–255.2] |
| `sil_scen_wifi_congestion` | MATTER | 0.950 [0.883–0.983] | 3.0 [1.0–7.0] | 166.7 [107.8–201.0] | 310.0 [289.1–333.5] |
| `sil_scen_alternating` | BLE | 0.767 [0.767–0.767] | 14.0 [14.0–14.0] | 26.0 [24.3–27.4] | 45.1 [40.8–51.3] |
| `sil_scen_alternating` | MQTT_V5 | 0.783 [0.783–0.783] | 13.0 [13.0–13.0] | 2.4 [2.3–2.5] | 5.4 [4.3–6.5] |
| `sil_scen_alternating` | MATTER | 0.767 [0.767–0.767] | 14.0 [14.0–14.0] | 45.1 [43.5–48.2] | 86.2 [82.5–89.9] |

### Emulator/app overhead on `sil_baseline` (observed p50 − model median, SIMULATED)

| Path | Model median ms | Observed p50 per run (ms) | Overhead per run (ms) | Overhead mean [min–max] ms |
|---|---|---|---|---|
| BLE | 25 | 25.20, 24.16, 28.20 | 0.20, -0.84, 3.20 | 0.85 [-0.84–3.20] |
| MQTT_V5 | 0 | 2.74, 2.33, 2.14 | 2.74, 2.33, 2.14 | 2.40 [2.14–2.74] |
| MATTER | 45 | 45.04, 43.72, 46.45 | 0.04, -1.28, 1.45 | 0.07 [-1.28–1.45] |

### Injection check (FIXED runs): inside vs outside each profile's sequence window (pooled over 3 runs)

| Profile | Path | Ops in window | Success in window | p50 in window ms | Ops outside | Success outside | p50 outside ms |
|---|---|---|---|---|---|---|---|
| `sil_delay` | BLE | 180 | 1.000 | 128.3 | 0 | – | – |
| `sil_delay` | MQTT_V5 | 180 | 1.000 | 106.0 | 0 | – | – |
| `sil_delay` | MATTER | 180 | 1.000 | 149.5 | 0 | – | – |
| `sil_loss` | BLE | 180 | 0.900 | 26.8 | 0 | – | – |
| `sil_loss` | MQTT_V5 | 180 | 0.917 | 2.5 | 0 | – | – |
| `sil_loss` | MATTER | 180 | 0.867 | 43.7 | 0 | – | – |
| `sil_outage_ble` | BLE | 39 | 0.000 | – | 141 | 1.000 | 26.7 |
| `sil_outage_wifi` | MQTT_V5 | 42 | 0.000 | – | 138 | 1.000 | 2.2 |
| `sil_outage_wifi` | MATTER | 39 | 0.000 | – | 141 | 1.000 | 46.9 |
| `sil_scen_ble_degrade` | BLE | 159 | 0.799 | 191.5 | 21 | 1.000 | 25.6 |
| `sil_scen_wifi_congestion` | MQTT_V5 | 102 | 0.873 | 208.1 | 78 | 1.000 | 2.1 |
| `sil_scen_wifi_congestion` | MATTER | 99 | 0.909 | 249.9 | 81 | 1.000 | 49.2 |
| `sil_scen_alternating` | BLE | 42 | 0.000 | – | 138 | 1.000 | 26.3 |
| `sil_scen_alternating` | MQTT_V5 | 39 | 0.000 | – | 141 | 1.000 | 2.4 |
| `sil_scen_alternating` | MATTER | 42 | 0.000 | – | 138 | 1.000 | 44.2 |

### Online NAIVE_FAILOVER runs vs offline replay of NAIVE_FAILOVER (SIMULATED; failure cost 1032 ms as in sil_selector.py)

Online: 3 runs per profile, 200 measured decisions each (mean [min–max]). Offline: sil_selector.py replay on the 3 FIXED runs of the same profile (60 rounds each). Exact comparison only for `sil_baseline` (see text).

| Profile | Online success | Offline success | Online mean cost ms | Offline mean cost ms | Online switches / run | Offline switches / run | Online path share BLE / MQTT / MATTER |
|---|---|---|---|---|---|---|---|
| `sil_baseline` | 1.000 [1.000–1.000] | 1.000 | 30.8 [28.4–33.2] | 27.6 | 0.0 [0.0–0.0] | 0.0 | 1.00 / 0.00 / 0.00; 1.00 / 0.00 / 0.00; 1.00 / 0.00 / 0.00 |
| `sil_scen_alternating` | 0.985 [0.985–0.985] | 0.950 | 34.5 [34.4–34.7] | 67.6 | 3.0 [3.0–3.0] | 3.0 | 0.59 / 0.40 / 0.01; 0.59 / 0.40 / 0.01; 0.59 / 0.40 / 0.01 |
| `sil_scen_ble_degrade` | 0.995 [0.995–0.995] | 0.983 | 17.1 [13.2–21.1] | 35.4 | 1.0 [1.0–1.0] | 1.7 | 0.22 / 0.78 / 0.00; 0.24 / 0.76 / 0.00; 0.20 / 0.80 / 0.00 |
| `sil_scen_wifi_congestion` | 1.000 [1.000–1.000] | 1.000 | 30.5 [29.6–31.8] | 27.4 | 0.0 [0.0–0.0] | 0.0 | 1.00 / 0.00 / 0.00; 1.00 / 0.00 / 0.00; 1.00 / 0.00 / 0.00 |

### Sequence-aligned injection check: online failover ops vs FIXED ops of the same path, inside/outside the window (SIMULATED)

| Profile | Path | Online ops in window | Online success in window | FIXED success in window | Online ops outside | Online success outside | FIXED success outside | Online p50 outside ms | FIXED p50 outside ms |
|---|---|---|---|---|---|---|---|---|---|
| `sil_baseline` | BLE | 0 | – | – | 600 | 1.000 | 1.000 | 27.0 | 25.4 |
| `sil_scen_alternating` | BLE | 3 | 0.000 | 0.000 | 354 | 1.000 | 1.000 | 26.4 | 26.3 |
| `sil_scen_alternating` | MQTT_V5 | 3 | 0.000 | 0.000 | 237 | 1.000 | 1.000 | 2.4 | 2.4 |
| `sil_scen_alternating` | MATTER | 3 | 0.000 | 0.000 | 0 | – | 1.000 | – | 44.2 |
| `sil_scen_ble_degrade` | BLE | 14 | 0.786 | 0.799 | 120 | 1.000 | 1.000 | 25.7 | 25.6 |
| `sil_scen_ble_degrade` | MQTT_V5 | 0 | – | – | 466 | 1.000 | 1.000 | 2.3 | 2.4 |
| `sil_scen_wifi_congestion` | BLE | 0 | – | – | 600 | 1.000 | 1.000 | 26.2 | 26.3 |

### Emulator/app overhead (SIMULATED)

**All simulated latencies are model + emulator/app overhead.** For BLE and Matter the latency is a
sampled model value plus everything the emulator, the coroutine scheduler and the app add around it.
For MQTT the model median is 0: its latency is entirely the real client → broker → Python device →
broker → client loop through the emulator's NAT, so on MQTT "overhead" is the whole value. The
overhead table above uses the three FIXED `sil_baseline` runs (`randomSeed` 1–3):

- BLE: +0.20, −0.84, +3.20 ms (mean +0.85). Matter: +0.04, −1.28, +1.45 ms (mean +0.07). These are
  within the run-to-run spread of the p50 of 60 log-normal samples. MQTT: the whole p50 is overhead,
  2.14–2.74 ms.
- Overhead is not always this small. The batch 1 **pilot** (first run, about 5 minutes after a cold
  emulator boot) had BLE p50 37.53 ms (+12.5), Matter 59.33 ms (+14.3) and MQTT 57.13 ms
  (`build_logs/sil/pilot_recompute.log`). The superseded batch's first baseline run had Matter +9.1 and
  MQTT 16.9 ms. The **host warm-up** after this batch's emulator reboot did *not* show it (BLE 26.83,
  MQTT 2.85, Matter 43.82 ms), so the cause is not established. Treat early runs after a boot with
  suspicion, and keep an unscored warm-up run.
- With per-run seeds, the spread between replicates now combines model sampling and emulator/app timing.

## 3. Offline selector replay (`sil_selector.py`) — SIMULATED, pipeline demonstration only

**This is a demonstration that the selector pipeline works end to end on injected profiles. It is not a
thesis finding.** The models learn the profiles we wrote into `profiles.json`. Every number depends on
assumed base latencies and hand-made impairment windows, and the thesis selector will be trained on
hardware data in Part 2.

Input: the 24 seeded FIXED runs (the script ignores non-FIXED records), 1440 complete round-robin rounds.
Failure cost = 1032 ms (longest failed operation, the script's default). TREE and LOGREG are scored
leave-one-condition-out. Full output: `analysis_out/selector/` (`selector_report.md`,
`selector_results.csv`, `selector_rounds.csv`, `frozen_selector.json`, `stdout.txt`).

All conditions pooled:

```
cond         policy  rounds  success_rate  mean_cost_ms  median_cost_ms  regret_ms  switches
 ALL      FIXED_BLE    1440         0.909       145.709          32.443    126.795         0
 ALL  FIXED_MQTT_V5    1440         0.924       106.451           2.668     87.537         0
 ALL   FIXED_MATTER    1440         0.921       152.739          55.683    133.825         0
 ALL NAIVE_FAILOVER    1440         0.973        61.155          22.861     42.241        46
 ALL          RULES    1440         0.981        42.076           2.828     23.162        93
 ALL           TREE    1440         0.967        67.159           2.686     48.245        62
 ALL         LOGREG    1440         0.966        64.825           2.683     45.911        56
 ALL         ORACLE    1440         1.000        18.914           2.668      0.000       112
```

Success rate per condition:

```
policy                    FIXED_BLE  FIXED_MQTT_V5  FIXED_MATTER  NAIVE_FAILOVER  RULES   TREE  LOGREG  ORACLE
cond                                                                                                          
sil_baseline                  1.000          1.000         1.000           1.000  1.000  1.000   1.000     1.0
sil_delay                     1.000          1.000         1.000           1.000  1.000  1.000   1.000     1.0
sil_loss                      0.900          0.917         0.867           0.867  0.894  0.906   0.906     1.0
sil_outage_ble                0.783          1.000         1.000           0.983  1.000  1.000   1.000     1.0
sil_outage_wifi               1.000          0.767         0.783           1.000  0.983  0.917   0.917     1.0
sil_scen_alternating          0.767          0.783         0.767           0.950  0.967  0.983   0.978     1.0
sil_scen_ble_degrade          0.822          1.000         1.000           0.983  1.000  1.000   1.000     1.0
sil_scen_wifi_congestion      1.000          0.928         0.950           1.000  1.000  0.928   0.928     1.0
```

Mean regret vs the offline oracle per condition (ms):

```
policy                    FIXED_BLE  FIXED_MQTT_V5  FIXED_MATTER  NAIVE_FAILOVER  RULES   TREE  LOGREG  ORACLE
cond                                                                                                          
sil_baseline                   24.2            0.6          47.6            24.2    1.0    0.6     0.6     0.0
sil_delay                      24.4            1.6          47.9            24.4    3.3   23.9     1.6     0.0
sil_loss                      123.0           83.2         174.0           147.7  113.7   97.7    97.0     0.0
sil_outage_ble                242.6            0.0          49.4            19.2    0.6    0.0     0.0     0.0
sil_outage_wifi                19.2          234.3         254.6            19.2   18.9   83.5    83.8     0.0
sil_scen_alternating          253.8          217.5         269.2            59.3   36.5   17.1    22.7     0.0
sil_scen_ble_degrade          316.0            0.0          44.7            32.7    0.4    0.0     0.0     0.0
sil_scen_wifi_congestion       11.2          163.2         183.2            11.2   11.1  163.2   161.5     0.0
```

## 4. Limitations found in this SIMULATED campaign

1. **Outage windows are deterministic.** Outage segments fail every operation in the window whatever
   the seed, so outage profiles (and `sil_scen_alternating`) give the same failure pattern in every
   replicate by design. Only loss, jitter and base latency vary with the seed. (Batch 1's identical
   replicates are fixed: section 1a.)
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
injection check" in section 2):

- `sil_baseline` (exact): online and offline both have success 1.000 and 0 switches, and stay on BLE
  all run. Mean cost is 30.8 [28.4–33.2] ms online vs 27.6 ms offline. That is a difference in mean BLE
  latency between the two sets of runs (cause not investigated), not a difference in behaviour.
- `sil_scen_wifi_congestion`: the window only affects MQTT and Matter. Both modes stay on BLE all run
  (success 1.000, 0 switches), so the behaviour matches (cost 30.5 vs 27.4 ms, BLE latency only).
- `sil_scen_ble_degrade` and `sil_scen_alternating`: both modes leave a failing path and recover
  success on the next one. Online success is 0.995 and 0.985, offline 0.983 and 0.950. Online mean cost
  is 17.1 and 34.5 ms, offline 35.4 and 67.6 ms. Switches per run are 1.0 vs 1.7 and 3.0 vs 3.0. The
  rates and costs are not expected to match: a window covers 3× more online decisions than offline
  rounds, and the failure cost is paid once per failover, not per round.
- Sequence-aligned check: for the same path and the same window, online and FIXED operations agree.
  Outages give 0.000 success in both. Outside the windows success is 1.000 in both, with p50 within
  about 1.6 ms. BLE inside the `sil_scen_ble_degrade` window: online 0.786 (14 operations, pooled over
  3 runs) vs FIXED 0.799 (159 operations). Online failover only stays on BLE until its first failure
  there, so its in-window sample is small and selected.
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
python3 tools/sil/sil_driver.py run sil_baseline --tag host_warmup --rep 0 --out analysis_in/host_warmup
python3 tools/sil/sil_driver.py batch --reps 3      # 24 FIXED + 12 NAIVE_FAILOVER (measured 200); randomSeed = rep

# 4. analysis
mkdir -p analysis_out/recompute
for c in analysis_in/*.records.csv; do b=$(basename $c .records.csv)
  python3 tools/analysis/recompute_metrics.py $c analysis_in/$b.session.json > analysis_out/recompute/$b.txt; done
python3 tools/analysis/sil_selector.py analysis_in/*.records.csv --out analysis_out/selector
python3 tools/analysis/sil_report_tables.py analysis_in/*.records.csv --selector analysis_out/selector \
  --out analysis_out/sil_tables.md
```

A rerun with the same `randomSeed` values reproduces the same injected draws (section 1a). Measured
latencies still vary with emulator and host timing. If the emulator is short of storage, see section 1.

## 8. Files

| Path | Content |
|---|---|
| `analysis_in/*.{records.csv,session.json,summary.txt}` | 36 seeded session exports (24 FIXED, 12 NAIVE_FAILOVER) |
| `analysis_in/pilot/`, `analysis_in/host_warmup/` | pilot (before batch 1) and host warm-up (after the reboot); unscored |
| `analysis_in/superseded_same_seed/`, `analysis_out/superseded_same_seed/` | superseded batch 1 (same seed every run) and its analysis |
| `build_logs/sil/device_backup_before_reinstall/` | app DB, preferences and on-device exports saved before the uninstall |
| `analysis_out/recompute/` | per-session independent recomputation (36 × OK) |
| `analysis_out/selector/` | `sil_selector.py` outputs |
| `analysis_out/sil_tables.md`, `sil_*_per_run.csv`, `mqtt_device_correlation.txt` | tables and checks in this document |
| `build_logs/sil/` | broker, simulator, emulator, build and driver logs; `batch_runs.jsonl` (per-run status) |
