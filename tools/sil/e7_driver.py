#!/usr/bin/env python3
"""E7 (RQ3) runtime abstraction overhead — drive the SIL build's E7 harness over adb. SIMULATED data.

  python3 tools/sil/e7_driver.py warmup            # unscored warm-up after boot (all paths x modes)
  python3 tools/sil/e7_driver.py run --run 1       # one replicate (seed = run), 1000 ops per block
  python3 tools/sil/e7_driver.py pull              # copy the app's e7/ output into analysis_in/e7/

Requires: SIL debug APK installed and configured (tools/sil/sil_driver.py setup), broker + device
simulator running (MQTT path). Block order is counterbalanced across runs (Latin square) so drift
over time does not line up with one call mode. While a block runs, the host samples
`dumpsys meminfo <pkg>` (TOTAL PSS) every --sample-s seconds and takes a `dumpsys cpuinfo`
snapshot at each block change; samples go to build_logs/e7/dumpsys_<label>.jsonl.
"""
import argparse, json, os, re, subprocess, sys, time

sys.path.insert(0, os.path.dirname(__file__))
import sil_driver as d  # noqa: E402

MODES = ["DIRECT", "ABSTRACTION", "ABSTRACTION_SELECTOR"]
# Latin square over runs 1-3: mode order rotates, path order alternates.
ORDERS = {
    1: (["BLE", "MQTT_V5"], [0, 1, 2]),
    2: (["MQTT_V5", "BLE"], [1, 2, 0]),
    3: (["BLE", "MQTT_V5"], [2, 0, 1]),
}


def blocks_for(run):
    paths, rot = ORDERS[run]
    return [{"protocol": p, "mode": MODES[i]} for p in paths for i in rot]


def pid():
    return d.adb("shell", "pidof", d.PKG).strip()


def meminfo_total_pss_kb():
    out = d.adb("shell", "dumpsys", "meminfo", d.PKG)
    m = re.search(r"TOTAL PSS:\s+(\d+)", out) or re.search(r"^\s*TOTAL\s+(\d+)", out, re.M)
    return int(m.group(1)) if m else None


def cpuinfo_line():
    p = pid()
    for line in d.adb("shell", "dumpsys", "cpuinfo").splitlines():
        if f"{p}/{d.PKG}" in line:
            return line.strip()
    return None


def start_and_wait(label, seed, blocks, ops, sample_s, log_path):
    d.precheck()
    d.ensure_connected()
    r = d.call("e7.start", {"label": label, "seed": seed, "ops": ops, "timeoutMs": 1000, "delayMs": 100, "blocks": blocks})
    print(json.dumps({"started": label, "seed": seed, "blocks": blocks, "ops": ops, "outDir": r["outDir"]}), flush=True)
    last_block, t_sample = None, 0.0
    with open(log_path, "a") as log:
        while True:
            st = d.call("e7.status")
            now = time.time()
            if st.get("block") != last_block:
                log.write(json.dumps({"t": now, "label": label, "event": "block", "status": st, "cpuinfo": cpuinfo_line()}) + "\n")
                last_block = st.get("block")
            if now - t_sample >= sample_s:
                log.write(json.dumps({"t": now, "label": label, "block": st.get("block"), "protocol": st.get("protocol"),
                                      "mode": st.get("mode"), "total_pss_kb": meminfo_total_pss_kb()}) + "\n")
                log.flush()
                t_sample = now
            if st["state"] in ("DONE", "FAILED"):
                log.write(json.dumps({"t": now, "label": label, "event": "end", "status": st, "cpuinfo": cpuinfo_line()}) + "\n")
                print(json.dumps({"finished": label, "status": st}), flush=True)
                return st
            time.sleep(5)


def pull(dest="analysis_in/e7"):
    os.makedirs(dest, exist_ok=True)
    src = f"{d.DEV_DIR}/e7"
    names = [n for n in d.adb("shell", f"ls {src}").split() if n.endswith((".csv", ".json"))]
    for n in names:
        d.adb("pull", f"{src}/{n}", os.path.join(dest, n))
    print(f"pulled {len(names)} files to {dest}")


def main():
    ap = argparse.ArgumentParser()
    sp = ap.add_subparsers(dest="cmd", required=True)
    w = sp.add_parser("warmup"); w.add_argument("--ops", type=int, default=200)
    r = sp.add_parser("run"); r.add_argument("--run", type=int, required=True, choices=[1, 2, 3]); r.add_argument("--ops", type=int, default=1000)
    for x in (w, r):
        x.add_argument("--sample-s", type=float, default=30)
        x.add_argument("--log", default="build_logs/e7/dumpsys_samples.jsonl")
    sp.add_parser("pull")
    a = ap.parse_args()
    if a.cmd == "warmup":
        blocks = [{"protocol": p, "mode": m} for p in ("BLE", "MQTT_V5") for m in MODES]
        st = start_and_wait("warmup", 0, blocks, a.ops, a.sample_s, a.log)
    elif a.cmd == "run":
        st = start_and_wait(f"run{a.run}", a.run, blocks_for(a.run), a.ops, a.sample_s, a.log)
    else:
        return pull()
    return 0 if st["state"] == "DONE" else 1


if __name__ == "__main__":
    sys.exit(main())
