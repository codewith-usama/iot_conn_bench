# E7 results — runtime abstraction overhead (RQ3) — **SIMULATED / emulator**

> **Every number in this document is SIMULATED.** It comes from the SIL build (`silMode=true`) running
> on the Android emulator against simulated paths (BLE = in-app `SimulatedPathAdapter`; MQTT = the real
> HiveMQ adapter to a local Mosquitto broker and the Python device simulator, `sil_baseline`
> impairment profile). They measure the **software cost of the call path inside the app on an emulator**,
> not radio or network behaviour, and are not hardware results.

Implementation guide §14, E7. Raw data: `analysis_in/e7/` (one CSV row per operation + one JSON per
block). Analysis: `python3 tools/analysis/e7_report.py` → `analysis_out/e7/` (full text output:
`analysis_out/e7/e7_report.md`). Logs: `build_logs/e7/`.

## 1. What was measured

**Call-mode switch (SIL only).** `android/app/src/sil/.../paths/E7Harness.kt`, reached only through the SIL
debug adb hook (`e7.start` / `e7.status`). Each operation is recorded with its `call_mode`:

| Mode | How the WRITE_STATE reaches the adapter |
|---|---|
| `DIRECT` | the harness holds the concrete SIL adapter class (`SimulatedPathAdapter` / `SilMqttWrapper`) and calls it directly — no registry, no interface |
| `ABSTRACTION` | `AdapterRegistry.require(protocol)` → `ConnectivityAdapter.execute()` (interface call) |
| `ABSTRACTION_SELECTOR` | as ABSTRACTION, plus building the `SelectionContext` over all 3 registered paths, `NaiveFailoverPolicy.select()` and `onOutcome()` (target path first in priority) |

Request construction, the CONNECTED check, 1,000 ms timeout and 100 ms inter-op delay are identical
in all modes. The same adapter instances the app registers are used (via the SIL `PathFactory`).

**Timing per operation** (monotonic `SystemClock.elapsedRealtimeNanos`):
* `call_ns` — around the whole dispatch path in the harness (incl. lookup / selector).
* `adapter_ns` — the adapter's own `tEnd − tStart` (the benchmark RTT). It starts *inside* the adapter,
  so it cannot see dispatch cost by design.
* `dispatch_ns = call_ns − adapter_ns` — everything outside the adapter's measured interval. **This is
  the sensitive measure of abstraction overhead**; `call_ns` is dominated by the simulated delay
  (BLE ≈ 27 ms, MQTT ≈ 4–5 ms median) and its spread.
* `decision_ns` — around `select()` only.

**Per block**: process CPU (`Process.getElapsedCpuTime`), harness-thread CPU
(`Debug.threadCpuTimeNanos`; the harness runs on one dedicated thread), ART GC count, Java heap in use,
PSS at block end (`Debug.getPss`). Host side: `dumpsys meminfo` TOTAL PSS every 30 s and
`dumpsys cpuinfo` at each block change (`build_logs/e7/dumpsys_samples.jsonl`). Rows are buffered and
written after the block, so file I/O never overlaps a measured operation.

**Protocol.** Emulator cold boot (no snapshot), Mosquitto + device simulator started, SIL APK
installed, `sil_driver.py setup` (all three paths CONNECTED, SIMULATED). Then an **unscored warm-up**:
200 ops per path × mode (label `warmup`, excluded from analysis). Then **3 runs** (seed 1, 2, 3 →
`PathFactory.applyConditions(["sil_baseline"], seed)`), each with **1,000 measured ops** per
path × mode block on BLE (simulated) and MQTT. Block order is counterbalanced (Latin square):

| Run | Order |
|---|---|
| 1 | BLE: D, A, S → MQTT: D, A, S |
| 2 | MQTT: A, S, D → BLE: A, S, D |
| 3 | BLE: S, D, A → MQTT: S, D, A |

(D = DIRECT, A = ABSTRACTION, S = ABSTRACTION_SELECTOR.) Result: 18 blocks, **18,000 measured
operations, 18,000 successful, 0 failures**; the selector never left the target path (0 of 6,000),
so ABSTRACTION_SELECTOR measures the cost of a decision, not of a failover.

```
python3 tools/sil/e7_driver.py warmup
python3 tools/sil/e7_driver.py run --run 1     # likewise 2, 3
python3 tools/sil/e7_driver.py pull            # -> analysis_in/e7/
python3 tools/analysis/e7_report.py
```

Environment: Android emulator 36.6.11.0, AVD Medium_Phone_API_36 (Android 16 / API 36, arm64-v8a,
**1 vCPU, 2 GB** — the same AVD settings as the SIL campaign), host Apple M2 / 8 GB / macOS 26.0.1;
Mosquitto 2.1.4. **Debuggable** debug APK (as for all SIL runs).

## 2. Latency per path and mode (pooled over 3 runs, n = 3,000 each; µs)

| Path | Mode | call median | call P95 | dispatch median | dispatch P95 | adapter median | adapter P95 |
|---|---|---:|---:|---:|---:|---:|---:|
| BLE (sim) | DIRECT | 27,376.2 | 48,053.9 | 390.2 | 922.3 | 26,953.9 | 47,356.7 |
| BLE (sim) | ABSTRACTION | 27,072.8 | 47,817.3 | 377.3 | 820.5 | 26,654.7 | 47,297.9 |
| BLE (sim) | ABSTRACTION_SELECTOR | 26,786.4 | 46,431.8 | 513.3 | 1,112.0 | 26,192.3 | 45,905.8 |
| MQTT | DIRECT | 4,995.4 | 9,931.5 | 804.9 | 2,017.3 | 4,094.3 | 8,134.3 |
| MQTT | ABSTRACTION | 5,118.5 | 9,912.0 | 831.9 | 1,852.0 | 4,203.5 | 8,377.5 |
| MQTT | ABSTRACTION_SELECTOR | 5,174.6 | 9,968.5 | 982.3 | 2,132.3 | 4,088.0 | 8,119.6 |

The DIRECT-mode dispatch time (≈0.4 ms BLE, ≈0.8 ms MQTT) is harness + adapter work outside the
adapter's timed interval that is common to all modes (e.g. the SIL draw before `tStart`, coroutine
resumption after the delay/ack); only the **differences between modes** are the abstraction cost.

## 3. Mode differences (X − Y; µs; 95% CI by stratified bootstrap, B = 2,000)

Bootstrap resamples operations with replacement within each run × mode block (keeps run structure);
percentile CIs. Test: two-sided **Wilcoxon rank-sum (Mann–Whitney U)** — modes are independent samples
of operations, not pairs; p values Holm-adjusted over all 12 tests. PS = probability of superiority
P(X > Y) (0.5 = no shift).

| Path | Metric | X − Y | Δ median [95% CI] | Δ P95 [95% CI] | per-run Δ median | p (Holm) | PS |
|---|---|---|---:|---:|---|---:|---:|
| BLE | dispatch | A − D | −12.9 [−25.3, 1.5] | −101.8 [−191.7, −38.7] | −0.6, −17.3, −21.9 | 0.20 | 0.483 |
| BLE | dispatch | S − D | **123.2 [106.6, 140.5]** | 189.8 [88.2, 252.2] | 124.7, 161.6, 91.1 | 3.0e−67 | 0.630 |
| BLE | dispatch | S − A | **136.0 [118.7, 152.1]** | 291.5 [218.4, 349.2] | 125.3, 178.9, 113.1 | 7.0e−86 | 0.647 |
| MQTT | dispatch | A − D | 26.9 [1.5, 51.2] | −165.3 [−324.4, −18.7] | −136.8, 68.3, 71.9 | 1.00 | 0.503 |
| MQTT | dispatch | S − D | **177.4 [148.8, 207.7]** | 115.0 [−67.3, 239.8] | 18.5, 224.2, 218.1 | 2.0e−31 | 0.588 |
| MQTT | dispatch | S − A | **150.4 [122.2, 179.8]** | 280.3 [124.0, 395.1] | 155.3, 155.9, 146.2 | 8.3e−30 | 0.586 |
| BLE | call | A − D | −303.4 [−878.8, 281.3] | −236.5 [−1,803.3, 1,652.2] | 446.0, −132.1, −1,247.8 | 1.00 | 0.493 |
| BLE | call | S − D | −589.8 [−1,227.4, 23.7] | −1,622.1 [−2,850.1, 676.2] | −170.8, 93.7, −1,779.0 | 0.20 | 0.484 |
| BLE | call | S − A | −286.4 [−917.8, 254.0] | −1,385.6 [−2,803.7, 719.1] | −616.8, 225.8, −531.1 | 1.00 | 0.491 |
| MQTT | call | A − D | 123.0 [18.2, 247.6] | −19.5 [−806.4, 635.1] | −505.7, 374.9, 275.5 | 1.00 | 0.507 |
| MQTT | call | S − D | 179.2 [69.0, 304.8] | 37.0 [−599.6, 654.8] | −757.5, 394.7, 572.0 | 0.48 | 0.513 |
| MQTT | call | S − A | 56.2 [−72.2, 183.1] | 56.5 [−655.0, 834.3] | −251.8, 19.8, 296.6 | 1.00 | 0.506 |

## 4. Selector decision time (`NaiveFailoverPolicy.select`, 3 paths)

| Path | n | median | P95 | P99 | max |
|---|---:|---:|---:|---:|---:|
| BLE | 3,000 | 128.3 µs | 308.8 µs | 682.2 µs | 62,148.9 µs |
| MQTT | 3,000 | 120.6 µs | 336.0 µs | 761.6 µs | 11,826.9 µs |

The selector's total dispatch cost (S − A ≈ 136–150 µs median) is mostly `select()` itself
(≈121–128 µs median); the rest is building the `SelectionContext` and `onOutcome`. `select()`
builds two string-keyed feature maps per call (exported with every decision in the app), which
is most of its work. The maxima are single outliers (a scheduler/GC pause on the 1-vCPU emulator).

## 5. CPU and memory per path and mode (mean over 3 blocks [min, max])

| Path | Mode | process CPU ms/op | harness-thread CPU µs/op | GC/block | heap at end (MB) | PSS at end (MB) |
|---|---|---:|---:|---:|---:|---:|
| BLE | DIRECT | 2.71 [1.62, 4.78] | 846.6 [740.3, 1,025.5] | 4.0 | 5.2 | 273.5 |
| BLE | ABSTRACTION | 1.89 [1.68, 2.21] | 793.1 [713.0, 898.1] | 4.3 | 5.0 | 273.2 |
| BLE | ABSTRACTION_SELECTOR | 2.02 [1.76, 2.39] | 916.0 [830.0, 998.2] | 4.3 | 5.2 | 272.9 |
| MQTT | DIRECT | 4.11 [3.28, 5.04] | 1,196.8 [982.1, 1,468.6] | 3.3 | 6.2 | 273.8 |
| MQTT | ABSTRACTION | 4.04 [3.66, 4.38] | 1,172.9 [1,123.6, 1,251.3] | 3.7 | 6.2 | 274.0 |
| MQTT | ABSTRACTION_SELECTOR | 4.08 [3.79, 4.43] | 1,272.3 [1,187.0, 1,381.3] | 3.3 | 6.6 | 274.4 |

Host `dumpsys meminfo` TOTAL PSS during blocks: 272.9–275.9 MB in every path × mode (10–13 samples
each; table in `analysis_out/e7/e7_report.md`). **No memory difference between modes is visible.**
Process CPU includes the whole app (Flutter UI, MQTT client threads), so it is noisy: the BLE DIRECT
mean is raised by run 1's first block (4.78 ms/op, the first block after the warm-up), while the other
two BLE DIRECT blocks (1.62, 1.73) are the lowest. With three blocks per cell, no CPU difference between
modes can be resolved. `dumpsys cpuinfo` snapshots were also logged but the service refreshes its
rolling window on its own schedule (consecutive snapshots repeat across blocks), so they cannot be
attributed to a mode and are not used.

## 6. APK size

The call mode is a **runtime switch in one APK**, so APK size is identical across the three modes.

| Build | APK bytes | dex (14 files) compressed / uncompressed |
|---|---:|---:|
| Hardware debug APK (no SIL, no E7) | 261,277,415 | 7,415,737 / 19,310,512 |
| SIL debug APK (with SIL paths + E7 harness) | 261,277,415 | 7,451,375 / 19,385,676 |

The two APK files have the same total byte size but different contents (different SHA-1, dex differs
by 35,638 B compressed / 75,164 B uncompressed); the equal total is presumably zip alignment/padding
(not investigated). Native libraries (Flutter engine, CHIP controller) dominate the APK.
Per-variant code size of the abstraction itself comes from E8 (own code only, `d8 --release`, no
libraries): (a) 3 single-path classes 81,324 B, (b) ad hoc multipath 61,616 B, (c) abstraction slice
252,020 B — see [E8_RESULTS.md](E8_RESULTS.md).

## 7. Findings (SIMULATED, emulator)

* **Registry + interface call (ABSTRACTION vs DIRECT): no consistent overhead resolved.** Median
  dispatch differences are −12.9 µs (BLE) and +26.9 µs (MQTT), not significant after Holm correction,
  with per-run differences changing sign. Any cost is below what this setup can resolve (tens of µs).
* **Selector (ABSTRACTION_SELECTOR): +123–177 µs median dispatch time vs DIRECT** (+136–150 µs vs
  ABSTRACTION), consistent in sign across all runs on both paths, about 0.5% of the simulated
  BLE median RTT and about 3.5% of the simulated MQTT median RTT here. Median decision time about
  120–130 µs.
* **End-to-end `call_ns`: no significant difference between modes** on either path; the selector
  cost is within the run-to-run spread of the simulated delays.
* Memory: no difference. CPU: not resolvable with 3 blocks per cell.

## 8. Threats to validity

* **Emulator, 1 vCPU, debuggable build.** Absolute µs values (especially decision time) are much
  higher than they would be in a release (R8/AOT-optimised) build on a phone CPU; the relative
  ordering is the result, not the absolute values.
* **Selector never switched.** All paths stayed CONNECTED and all ops succeeded, so the cost of an
  actual failover decision path is not measured here (see the SIL naive-failover runs).
* **Dispatch measure.** `dispatch_ns` includes work common to all modes (SIL draw, coroutine
  resumption); it isolates mode differences only because that common work is the same code in each mode.
* **Process CPU and PSS are whole-app** (UI and other threads included); the harness-thread CPU also
  includes the adapter's own work on that thread.
* **Block order.** Counterbalanced over 3 runs, but each cell has only 3 blocks; drift within a run
  (e.g. run 1 block 1) affects block-level metrics more than per-op latency.
* Operations within a block are treated as independent samples (100 ms spacing); autocorrelation would
  make the p values and CIs optimistic. The per-run columns show the across-run consistency directly.

## 9. Hardware build unchanged

All E7 code is in `android/app/src/sil/` (`E7Harness.kt` new; `PathFactory.kt` adapter accessors;
`SilDebugHook.kt` routes `e7.*`). `git diff` of `src/main`, `src/hw` and `build.gradle.kts` is empty.
Hardware APK check (`build_logs/e7/hw_dex_check.txt`): `SIL_MODE = false`; 0 occurrences of
`E7Harness`, `SimulatedPathAdapter`, `SIL_CMD`, `e7-harness` in its dex (the SIL dex contains `E7Harness`).
