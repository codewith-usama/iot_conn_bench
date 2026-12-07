# E8 variants (RQ3: abstraction cost, development side)

Standalone Gradle build, **not part of the app or of the hardware build**. Nothing here is linked into
any APK. Build and test with the app's wrapper and Android Studio's JDK:

```
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ANDROID_HOME=~/Library/Android/sdk
android/gradlew -p variants/e8 assembleDebug testDebugUnitTest      # build + JVM tests
android/gradlew -p variants/e8 apiDump                              # refresh <module>/api/*.api
```

Results: [docs/E8_RESULTS.md](../../docs/E8_RESULTS.md). Metrics: `tools/e8/metrics.py`. Change
scenarios: `tools/e8/scenarios.py` + `tools/e8/run_scenarios.sh`.

## The demo every variant implements

connect → WRITE_STATE(value) → READ_STATE, against the **same real libraries the app uses**:
Android `BluetoothGatt` (BLE), HiveMQ MQTT 5 client 1.3.7, connectedhomeip Android controller
(`matter-android-demo-sdk` 1.0). Same device protocol as the app: JSON command `{"id","op","v"}`,
acknowledgement `{"id","st":"ok"|…,"v"}` correlated by id; Matter = OnOff On/Off invoke and OnOff
attribute read. Per op: success, value, RTT (monotonic, dispatch → matching device response),
failure kind (timeout, not connected, rejected, protocol error, link lost).

| Variant | Module(s) | Structure |
|---|---|---|
| (a) fixed single-path | `a-ble`, `a-mqtt`, `a-matter` | one class per protocol calling its library directly; no shared contract, registry or selector |
| (b) ad hoc multipath | `b-multipath` | one class holding all three clients; `when (path)` dispatch; **inline naive failover** (priority BLE → MQTT → MATTER; after a failure later ops use the next connected path; the failed op is not retried) |
| (c) abstraction | `c-abstraction` | the app's core slice, **byte-identical snapshot** of commit `089b05d` (unchanged at the E8 base): `ConnectivityAdapter` contract + `AdapterRegistry` + `SelectionPolicy` (`FixedPolicy`, `NaiveFailoverPolicy`) + `TemplatePayloadCodec` / `AckCorrelator` + the three adapters, plus a thin `e8/c/AbstractionDemo.kt` |

(c) excludes the runner, persistence, export, UI and Flutter bridge. `platform/Permissions.kt` is an
extract of `AndroidSupport.kt` lines 86–99 (the permission helper the BLE adapter needs).
`tools/e8/check_snapshot.sh` verifies the snapshot.

**Scope difference (validity threat, stated in E8_RESULTS):** (c) carries features the (a)/(b) demo
does not implement — lifecycle events, capabilities, config validation and metadata, BLE scan and
Matter discovery, GATT_READ mode, payload padding, MQTT 5 request/response properties, Matter
commissioning. (a)/(b) connect to a known address / topic / commissioned node.

## Functional checklist (JVM unit tests)

| Id | Behaviour | (a) | (b) | (c) |
|---|---|---|---|---|
| W1–W5 | encode WRITE (id, op, v); encode READ (no v); decode ok ack with value; decode rejected ack; garbage is not an ack | BLE, MQTT | ✓ | ✓ (codec) |
| M1 | Matter error text → TIMEOUT / REJECTED | ✓ | — (inline) | — |
| F1–F4 | failover: next path after failure; skip path that is down; stay if only the failed path is up; no path when none is up | n/a | ✓ (`Wire.nextPath`) | ✓ (demo + policy, fake adapters) |

GATT callbacks, HiveMQ I/O and the CHIP controller need a device or instrumented tests; they are
compile-checked only here. The BLE and Matter variants are **compile-and-unit-test only** (no device run).

## Change scenarios (one branch per variant × scenario, from the E8 base commit)

1. `toggle` — new operation TOGGLE_STATE (BLE/MQTT: new op name on the wire; Matter: OnOff Toggle).
2. `stub` — a fourth, in-memory STUB path.
3. `failover` — switch only after **2 consecutive** failures (not applicable to (a)).

Branches `e8/<a|b|c>/<scenario>`; each must build and pass its tests before its diff is counted.
