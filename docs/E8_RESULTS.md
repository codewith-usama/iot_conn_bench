# E8 results — abstraction cost, development side (RQ3)

Implementation guide §14, E8. Static code measurements of three implementations of the same demo
plus three change scenarios. **No device runs are involved; nothing here is a runtime measurement.**
All numbers below are produced by the scripts named next to them and can be regenerated.

## 1. Variants

Code: [`variants/e8/`](../variants/e8/README.md), a standalone Gradle build that is **not part of the app or the
hardware build**. Demo in every variant: connect → WRITE_STATE → READ_STATE over the same real
libraries the app uses (Android `BluetoothGatt`, HiveMQ MQTT 5 1.3.7, CHIP controller
`matter-android-demo-sdk` 1.0), the same JSON command/ack protocol and the same failure kinds.

| | Variant | What it is |
|---|---|---|
| (a) | fixed single-path ×3 (`a-ble`, `a-mqtt`, `a-matter`) | one class per protocol calling its library directly |
| (b) | ad hoc multipath (`b-multipath`) | one class owning all three clients, `when (path)` dispatch, inline naive failover; no `ConnectivityAdapter`, no selector |
| (c) | abstraction slice (`c-abstraction`) | **byte-identical snapshot** of the app's contract + registry + selector + codec/correlator + 3 adapters (commit `089b05d`; app core unchanged since — `tools/e8/check_snapshot.sh`) + a 60-line demo driver |

(c) excludes runner, persistence, export, UI and bridge. BLE and Matter variants are
**compile-and-unit-test only**. Build + tests: `android/gradlew -p variants/e8 assembleDebug testDebugUnitTest`
→ all modules build, all tests pass (`build_logs/e8/build_variants.log`).

## 2. Static metrics (E8 base commit)

`python3 tools/e8/metrics.py` → `analysis_out/e8/e8_metrics.json`. Tools: cloc 2.12, detekt 1.23.8
(CLI, default rule set + `CyclomaticComplexMethod` threshold 1 so every function is reported), PMD CPD
7.30.0 (Kotlin, minimum 50 tokens), binary-compatibility-validator 0.18.1 (`apiDump`), d8 from
build-tools 36.0.0.

| metric | (a) single-path x3 | (b) ad hoc multipath | (c) abstraction slice |
|---|---:|---:|---:|
| Kotlin files (main) | 3 | 1 | 14 |
| Non-comment LOC, main (cloc) | 372 | 330 | 1937 |
| Non-comment LOC, tests (cloc) | 63 | 38 | 90 |
| Logical LOC (detekt lloc) | 277 | 256 | 1510 |
| Cyclomatic complexity, total (detekt mcc) | 99 | 92 | 487 |
| Functions | 32 | 26 | 132 |
| mcc per function, mean / max | 3.09 / 13 | 3.54 / 13 | 3.68 / 24 |
| Cognitive complexity, total (detekt) | 50 | 53 | 362 |
| Clone groups / duplicated lines (CPD, 50 tokens) | 1 / 15 | 1 / 5 | 1 / 6 |
| Gradle artifacts | 3 | 3 | 3 |
| External packages imported | 18 | 18 | 20 |
| Public types | 17 | 7 | 65 |
| Public members (all / excl. data-class boilerplate) | 146 / 90 | 72 / 46 | 603 / 391 |
| JVM unit tests (pass) | 12 (12) | 9 (9) | 9 (9) |
| Own-code dex bytes (d8 --release, no deps) | 81324 | 61616 | 252020 |

Definitions:
* **LOC** = cloc non-blank, non-comment Kotlin lines. **lloc** = detekt logical lines.
* **Cyclomatic complexity** = detekt McCabe (`mcc`), summed over the variant; per-function values from
  `CyclomaticComplexMethod`. Highest functions: (a) `BleDemo.connect` 13, `MqttDemo.command` 11,
  `BleDemo.command` 11; (b) `connectBle` 13, `run` 9; (c) `BleGattAdapter.connect` 24, `Json.writeTo` 19,
  `BleGattAdapter.commandOp` 18, `Json.readString` 16, `MqttV5Adapter.execute` 15.
* **Duplication**: detekt has **no clone detector** (only `StringLiteralDuplication`), so duplication is
  measured with PMD CPD; duplicated lines = lines of every clone occurrence beyond the first. Clones found:
  (a) the JSON wire object, identical in `BleDemo.kt` and `MqttDemo.kt` (15 lines, 166 tokens — each
  single-path variant carries its own copy); (b) the Matter success/error callback pair in the write
  and read paths (5 lines); (c) the request-encoding preamble of the BLE and MQTT adapters' `execute`
  (6 lines). Below 50 tokens CPD also matches the ack-wait and fail-pending blocks of (a)'s BLE and MQTT
  classes (42 and 37 tokens).
* **Dependencies**: Gradle artifacts on the main classpath (identical for all three: coroutines,
  HiveMQ, CHIP SDK; (a)'s three modules together use all three) and distinct external packages
  imported by main sources (own packages excluded).
* **Public API surface**: from the `apiDump` files (`variants/e8/*/api/*.api`): public types and public
  non-synthetic members; second number excludes data-class generated members (`componentN`, `copy`,
  `equals`, `hashCode`, `toString`).
* **Tests**: JVM unit tests written to one functional checklist (variants/e8/README.md); counts differ
  because the checklist maps onto different units (e.g. (a) repeats the wire tests for BLE and MQTT;
  (a) has no failover). They measure what was written, not achievable coverage.
* **Own-code dex**: `d8 --release --min-api 27` on each module's `classes.jar` (no dependencies) —
  a size proxy for the variant's own code. Library code (HiveMQ, CHIP) is the same for all variants
  and dominates any real APK.

Where the (c) lines are (cloc): adapters 1,110 (BLE 439, Matter 417, MQTT 254) + Matter control/
permission glue 52; codec + correlator + JSON 321; domain types, configs (with validation) and events
276; contract + selector + demo driver 178 (`ConnectivityAdapter` 37, `SelectionPolicy` 81,
`AbstractionDemo` 60).

## 3. Change scenarios

Each scenario was applied by `tools/e8/scenarios.py` (exact, scripted edits) on its own branch
`e8/<variant>/<scenario>` from the E8 base commit (`tools/e8/run_scenarios.sh`). Every branch builds
and passes its tests before its diff is counted (`build_logs/e8/scenarios/build_*.log`). Counts are
from `git diff --numstat <base> <branch> -- variants/e8` (`build_logs/e8/scenarios/numstat_*.txt`,
full patches `diff_*.patch`; table: `python3 tools/e8/scenario_table.py`). Lines = added/deleted,
comments included (they are part of the edit). Generated `api/*.api` dumps are not part of the diffs.

1. **toggle** — new operation TOGGLE_STATE (BLE/MQTT: new op on the wire; Matter: OnOff Toggle invoke).
2. **stub** — fourth path: an in-memory STUB device.
3. **failover** — switch path only after **2 consecutive** failures (instead of 1). Not applicable to (a).

| Scenario | Variant | Main files changed (new) | Main lines +/− | Test files | Test lines +/− | Build files | Build lines +/− |
|---|---|---:|---:|---:|---:|---:|---:|
| toggle | (a) | 3 (0) | +15/−0 | 2 | +10/−0 | 0 | +0/−0 |
| toggle | (b) | 1 (0) | +18/−1 | 1 | +5/−0 | 0 | +0/−0 |
| toggle | (c) | 6 (0) | +17/−5 | 1 | +5/−0 | 0 | +0/−0 |
| stub | (a) | 1 (1) | +26/−0 | 1 | +15/−0 | 2 | +2/−1 |
| stub | (b) | 1 (0) | +12/−1 | 1 | +2/−0 | 0 | +0/−0 |
| stub | (c) | 2 (1) | +56/−1 | 1 | +10/−0 | 0 | +0/−0 |
| failover | (a) | n/a | n/a | n/a | n/a | n/a | n/a |
| failover | (b) | 1 (0) | +11/−1 | 1 | +6/−0 | 0 | +0/−0 |
| failover | (c) | 1 (0) | +4/−2 | 1 | +9/−1 | 0 | +0/−0 |

What each change touched:
* **toggle** — (a): one method in each of the 3 classes (Matter needs a new 10-line invoke).
  (b): one method + the Matter branch of the dispatch + a new Matter invoke, all in the one class.
  (c): `OperationType` enum, codec template mapping, the 3 adapters' `supportedOperations`, a new
  `MatterImpl` branch, and the demo method — 6 files, mostly 1-line edits, because the operation set is
  part of the shared contract and every adapter declares its capabilities.
* **stub** — (a): new module (class + build file + settings entry). (b): enum value, connect line,
  dispatch branch and stub handler inside the one class. (c): `ProtocolType` enum + a new
  `StubAdapter` implementing the full contract (capabilities, discover/connect/disconnect/state/
  metadata) — the largest added code, but the demo driver, registry and policy needed **no** change.
* **failover** — (b): a pure `afterOutcome` rule + counter in the class. (c): the change is local to
  `NaiveFailoverPolicy` (constructor parameter + counter); existing failover tests had to be updated
  because the behaviour they pin changed.

## 4. Reading the results (what the numbers support)

* Size and complexity: the abstraction slice (c) has 5–6× the non-comment LOC of (a) or (b) and has more public
  surface, because it implements more than the demo (see threats). For the demo scope alone, (b) is
  the smallest — one class, but every path's state and every op live in it (largest single file).
* Change effort: for **new operation**, (c) touches the most files (6 vs 3 vs 1) with similar line
  counts; for **new path**, (c) adds the most lines but no existing logic changes (open/closed); (a)
  needs a new module; (b) edits the shared class in four places. For **failover policy**, (c) changes
  one class (4+/2−) vs (b) 11+/1− in the shared class.
* These are single-author, single-sample measurements on one demo; they describe these
  implementations and do not establish a general trend.

## 5. Threats to validity

* **Feature mismatch.** (c) is the app's production slice and includes lifecycle events, capability
  declarations, config validation/metadata, BLE scan and Matter discovery, GATT_READ mode, payload
  padding, MQTT 5 request/response properties and Matter commissioning; (a)/(b) implement only the demo
  (known address/topic/commissioned node). LOC, complexity and API differences therefore overstate the
  cost of the abstraction itself. The contract + selector + driver part is 178 LOC.
* **Slice vs app.** Outside the slice, adding an operation or protocol in the full app would also touch
  the runner/experiment validation (`BenchmarkRunner.kt`, `Experiment.kt`), the bridge
  (`ResearchService.kt`) and the Flutter models/screens (`lib/api/models.dart`, `setup_screen.dart`,
  `benchmark_screen.dart`); those are not counted for any variant.
* **Author bias.** (a), (b) and the scenario edits were written by the same author (with knowledge of
  (c)) for this experiment; another developer could write them differently. Scenario edits are
  minimal and scripted for reproducibility, which may understate real-world change effort.
* **Untested callbacks.** Android/HiveMQ/CHIP callback paths are compile-checked only; behaviour
  equivalence of (a)/(b) with (c) on real devices was not tested.
* **Tool choices.** Duplication uses PMD CPD (detekt has no clone detection); results depend on the
  50-token threshold. Public API is binary (JVM) API, which counts Kotlin property accessors and
  data-class members.
