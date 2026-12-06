# Software-in-the-loop (SIL) build — Thesis Part 1

The SIL build runs the whole benchmark harness without ESP32 hardware. It is selected at build time
and never mixes with the hardware build.

| Path | SIL build | Execution mode in every record |
|---|---|---|
| BLE | `SimulatedPathAdapter`: seeded log-normal latency + profile; no radio | `SIMULATED` |
| MQTT v5 | **real** HiveMQ client + **real** Mosquitto broker on the Mac; device = `tools/sil/mqtt_device_sim.py` | `SIMULATED` |
| Matter | `SimulatedPathAdapter`; no Matter stack or controller | `SIMULATED` |

Hardware builds (default, `silMode=false`) compile `src/hw/` and contain no simulation code.

**What SIL data is for:** validating timing, correlation, failure accounting, export, and the
selector training/evaluation pipeline (E0). **What it is not:** evidence about BLE, Wi-Fi or Matter
behaviour. Base latencies in `tools/sil/profiles.json` are assumptions, not measurements.

## 1. Build and install the SIL app

```bash
cd ~/development/iot_conn_bench
~/development/flutter/bin/flutter build apk --debug --android-project-arg=silMode=true
adb install -r build/app/outputs/flutter-apk/app-debug.apk
```
The dashboard shows every adapter's execution mode as `SIMULATED`.

## 2. Start the broker and the device simulator (two Terminal tabs)

```bash
mosquitto -c ~/mosquitto/lab.conf -v          # see docs/MQTT_BROKER.md
source ~/thesis-venv/bin/activate
python3 tools/sil/mqtt_device_sim.py --host 127.0.0.1 --cmd-topic thesis/sil/cmd --ack-topic thesis/sil/ack
```
Check the broker log shows the app connecting with `p5` (MQTT 5).

## 3. Configure the app (Setup)

- **MQTT v5:** host `10.0.2.2` (Android emulator → Mac), port 1883, `allowInsecureLab` on, client id
  `iotbench-sil`, command topic `thesis/sil/cmd`, ack topic `thesis/sil/ack`, QoS 1, codec as in
  `docs/DEVICE_CONTRACT.md` (`{"id":"{op_id}","op":"{op}","v":{value},"pad":"{pad}"}`, ack fields
  `id` / `st` = `ok` / `v`). Connect.
- **BLE, Matter:** Scan/Connect selects the simulated device; no contract values needed.

## 4. Runs

The **first condition label starting with `sil_`** selects the injected profile
(`tools/sil/profiles.json`). A run with an unknown `sil_` label is rejected.

| Profile | What is injected | Use |
|---|---|---|
| `sil_baseline` | nothing | reference |
| `sil_delay` | +80 ms (+0–40 ms jitter) on all paths | timing check |
| `sil_loss` | 10 % no-response on all paths | failure accounting |
| `sil_outage_ble` / `sil_outage_wifi` | outage for sequence 40–79 on BLE / on MQTT+Matter | recovery |
| `sil_scen_ble_degrade` | BLE slower and 20 % loss from sequence 50 | selector scenario |
| `sil_scen_wifi_congestion` | MQTT+Matter +150 ms, 10 % loss, sequence 40–139 | selector scenario |
| `sil_scen_alternating` | BLE outage 30–69, then MQTT+Matter outage 110–149 | selector scenario |

Sequence numbers are the run's schedule index (warm-up included).

Recommended settings: protocols BLE + MQTT_V5 + MATTER, operation WRITE_STATE, warm-up 10,
measured 60 per path, timeout 1000 ms, delay 100 ms, order **round robin**, selection FIXED.
Do **3 runs per profile** (separate sessions = independent replicates). Then repeat the four
`sil_scen_*` / baseline profiles with selection **Naive failover** (tick *multipath declared*) for an
online comparison, with **measured 200** (warm-up 10).

Why 200: impairment windows are keyed to the schedule **sequence number**. A FIXED round-robin run
over 3 paths has sequences 0–209 (3 × 70; one round = three sequences), but a multi-path run executes
one operation per sequence (one sequence = one selection decision), so with measured 60 it would end at
sequence 69 and never reach the later windows. Warm-up 10 + measured 200 covers 0–209. Even so, a
window spans 3× fewer rounds offline than decisions online, so online-vs-offline comparisons are exact
only for `sil_baseline` (see `docs/SIL_RESULTS.md`). Part 2 improvement: key impairments to elapsed
time since run start instead of sequence number.

Automated alternative (SIL debug build only): `python3 tools/sil/sil_driver.py setup` then
`python3 tools/sil/sil_driver.py batch --reps 3` drives the same channel methods the UI calls via a
debug-only adb broadcast hook and exports every session into `analysis_in/`.

Export each session (Results → Export CSV + JSON) into `analysis_in/`.

## 5. Analysis

```bash
source ~/thesis-venv/bin/activate
python3 tools/analysis/recompute_metrics.py analysis_in/<session>.records.csv     # summary check
python3 tools/analysis/sil_selector.py analysis_in/*.records.csv --out analysis_out/selector
```
`sil_selector.py` replays fixed paths, naive failover, a rule-based policy, a depth-3 decision tree
and logistic regression on the round-robin rounds, validates leave-one-condition-out, reports success
rate / mean time-to-success / regret vs the offline oracle, and freezes the tree in
`frozen_selector.json`. With SIL data this demonstrates the pipeline; the thesis selector is trained
on hardware data in Part 2.

## 6. Fault checks for the correlator (E0)

Restart the simulator with `--dup-ack-prob 0.2`, `--wrong-id-prob 0.1` or `--wrong-state-prob 0.1`
and confirm in the export: duplicates never create a second success, wrong ids time out, wrong
states are recorded as `VALIDATION_FAILED`.

## Seeding

Each simulated path draws from its own RNG, seeded at run start with
`profiles.json seed + hash(profile name) + run randomSeed` (+ a per-path offset). Replicates must use
different `randomSeed` values (the driver uses 1, 2, 3) to get different, reproducible injected draws.
The seeds are stored in the run's adapter metadata: `sil.seed.profile`, `sil.seed.run`,
`sil.seed.effective`, `sil.<PATH>.rng_seed`.

## Editing profiles

Edit `tools/sil/profiles.json`, run `python3 tools/sil/sync_profiles.py`, rebuild with `silMode=true`.
