#!/usr/bin/env python3
"""Drive the SIL debug build over adb (SIMULATED data only).

Uses the SIL+DEBUG-only broadcast hook (android/app/src/sil/.../SilDebugHook.kt), which calls the
same method-channel handler as the Flutter UI. Nothing here measures anything: all timing comes from
the app's Kotlin core.

  python3 tools/sil/sil_driver.py setup                      # docs/SIL.md section 3
  python3 tools/sil/sil_driver.py run sil_baseline [--selection NAIVE_FAILOVER] [--tag pilot]
  python3 tools/sil/sil_driver.py model-batch      # MODEL_BASED_SELECTOR, 4 profiles x 3 seeds
        -> new session, one run (docs/SIL.md section 4 settings), wait, export, pull to --out
  python3 tools/sil/sil_driver.py batch --reps 3             # all SIL.md section 4 runs
  python3 tools/sil/sil_driver.py status
"""
import argparse, base64, json, os, subprocess, sys, time, uuid

PKG = "com.thesis.iotconnbench"
ADB = os.environ.get("ADB", os.path.expanduser("~/Library/Android/sdk/platform-tools/adb"))
DEV_DIR = f"/storage/emulated/0/Android/data/{PKG}/files"

# docs/SIL.md section 3
MQTT_CFG = {
    "host": "10.0.2.2", "port": 1883, "useTls": False, "allowInsecureLab": True,
    "clientId": "iotbench-sil", "commandTopic": "thesis/sil/cmd", "ackTopic": "thesis/sil/ack",
    "qos": 1, "keepAliveSeconds": 60, "cleanStart": True,
    "codec": {
        "writeTemplate": '{"id":"{op_id}","op":"{op}","v":{value},"pad":"{pad}"}',
        "readTemplate": '{"id":"{op_id}","op":"{op}","pad":"{pad}"}',
        "ackOpIdField": "id", "ackStatusField": "st", "ackOkValue": "ok", "ackValueField": "v",
    },
}

# docs/SIL.md section 4 (recommended settings)
RUN_CFG = {
    "protocols": ["BLE", "MQTT_V5", "MATTER"], "operation": "WRITE_STATE", "writeValues": [1, 0],
    "warmupCount": 10, "measuredCount": 60, "timeoutMs": 1000, "interOperationDelayMs": 100,
    "order": "ROUND_ROBIN", "randomSeed": 42, "selectionMode": "FIXED", "multipathDeclared": False,
    "reconnectBetweenOps": False,
}
# Multi-path (failover) runs execute ONE operation per schedule sequence, FIXED round-robin runs execute
# one per path. SIL impairments are keyed to the sequence number, so failover runs use 200 measured ops:
# warm-up 10 + 200 = sequences 0-209, the same range as a FIXED 3-path run (3 x 70).
MULTIPATH_MEASURED = 200


def adb(*a, check=True):
    return subprocess.run([ADB, *a], capture_output=True, text=True, check=check).stdout


def call(method, args=None, timeout=60):
    rid = uuid.uuid4().hex[:12]
    b64 = base64.b64encode(json.dumps(args or {}).encode()).decode()
    adb("shell", "am", "broadcast", "-a", f"{PKG}.SIL_CMD", "-p", PKG,
        "--es", "id", rid, "--es", "method", method, "--es", "b64", b64)
    path = f"{DEV_DIR}/sil_hook/{rid}.json"
    end = time.time() + timeout
    while time.time() < end:
        out = adb("shell", f"cat {path} 2>/dev/null; true")
        if out.strip():
            adb("shell", f"rm -f {path}")
            r = json.loads(out)
            if not r.get("ok"):
                raise RuntimeError(f"{method}: {r.get('code')}: {r.get('message')}")
            return r.get("value")
        time.sleep(0.3)
    raise TimeoutError(f"{method}: no reply in {timeout}s (is the app in the foreground?)")


def setup():
    print("MQTT saveConfig:", json.dumps(call("saveConfig", {"protocol": "MQTT_V5", "config": MQTT_CFG})))
    print("MQTT connect:", json.dumps(call("connect", {"protocol": "MQTT_V5"}, timeout=30)))
    for p in ("BLE", "MATTER"):
        devs = call("discover", {"protocol": p, "timeoutMs": 2000})
        print(f"{p} discover:", json.dumps(devs))
        call("selectDevice", {"protocol": p, "device": devs[0]})
        print(f"{p} connect:", json.dumps(call("connect", {"protocol": p}, timeout=30)))
    status()


def status():
    s = call("getStatus")
    for p, a in s["adapters"].items():
        print(f"  {p:8s} state={a['state']} mode={a['capabilities'].get('executionMode')} device={(a.get('device') or {}).get('logicalId')}")
    return s


def ensure_connected():
    s = call("getStatus")
    for p, a in s["adapters"].items():
        if a["state"] != "CONNECTED":
            print(f"  {p} is {a['state']}; reconnecting", flush=True)
            call("connect", {"protocol": p}, timeout=30)


def precheck():
    """Same emulator state for every run: screen on, unlocked, app resumed in the foreground."""
    adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
    if "mWakefulness=Awake" not in adb("shell", "dumpsys", "power"):
        raise RuntimeError("emulator screen is not awake")
    if PKG not in adb("shell", "dumpsys activity activities | grep -E 'topResumedActivity|mResumedActivity'"):
        adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity")
        time.sleep(3)
        if PKG not in adb("shell", "dumpsys activity activities | grep -E 'topResumedActivity|mResumedActivity'"):
            raise RuntimeError("app is not in the foreground")
    return os.getloadavg()


def export(sid, out):
    exp = call("exportSession", {"sessionId": sid, "pickFolder": False}, timeout=120)
    os.makedirs(out, exist_ok=True)
    for f in exp["files"]:
        adb("pull", f"{exp['appStorageDir']}/{f}", os.path.join(out, f))
    return exp["files"]


def run(profile, selection, tag, out, rep, failed_out="analysis_in/failed", measured=None):
    """One session with one run. Returns a result dict; status != COMPLETED means the run is kept
    (exported to failed_out, never deleted) and marked failed so the caller can rerun it."""
    load = precheck()
    ensure_connected()
    labels = [profile] + ([f"sel_{selection.lower()}"] if selection != "FIXED" else []) + ([tag] if tag else [])
    meta = {
        "device.boardModel": "NONE (SIL: no hardware)", "device.firmwareVersion": "tools/sil/mqtt_device_sim.py",
        "device.firmwareHash": "n/a", "network.routerModel": "n/a (emulator -> host loopback)",
        "network.ssidLabel": "n/a", "broker.version": subprocess.run(["mosquitto", "-h"], capture_output=True, text=True).stdout.splitlines()[0],
        "broker.location": "Mac host (emulator 10.0.2.2)",
        "operator.notes": f"SIMULATED SIL run; profile={profile}; selection={selection}; replicate={rep}; driven by tools/sil/sil_driver.py",
    }
    t0 = time.time()
    sid, status, err, files = None, "DRIVER_ERROR", "", []
    try:
        sid = call("startSession", {"metadata": meta})
        # randomSeed = replicate number: mixed into the SIL profile seed in the app (varied, reproducible draws)
        cfg = dict(RUN_CFG, name=f"{profile}-{selection.lower()}-r{rep}", conditionLabels=labels, randomSeed=rep,
                   operatorNotes=meta["operator.notes"], selectionMode=selection,
                   multipathDeclared=selection != "FIXED",
                   measuredCount=measured or (RUN_CFG["measuredCount"] if selection == "FIXED" else MULTIPATH_MEASURED))
        call("startRun", {"config": cfg})
        while True:
            time.sleep(2)
            if not call("getStatus")["running"]:
                break
            if time.time() - t0 > 900:
                call("cancelRun"); raise TimeoutError("run exceeded 15 min; cancelled")
        runs = call("listRuns", {"sessionId": sid})
        status = runs[0]["status"] if len(runs) == 1 else f"UNEXPECTED_RUN_COUNT_{len(runs)}"
        err = runs[0].get("statusDetail", "") if runs else ""
    except Exception as e:
        err = repr(e)
    finally:
        if sid:
            try:
                call("endSession")
                files = export(sid, out if status == "COMPLETED" else failed_out)
            except Exception as e:
                err += f" | export failed: {e!r}"
                if status == "COMPLETED": status = "EXPORT_FAILED"
    res = {"profile": profile, "selection": selection, "rep": rep, "sessionId": sid, "status": status,
           "randomSeed": rep, "measured": measured or (RUN_CFG["measuredCount"] if selection == "FIXED" else MULTIPATH_MEASURED),
           "error": err, "wall_s": round(time.time() - t0, 1), "loadavg_before": [round(x, 2) for x in load],
           "files": files, "finished": time.strftime("%Y-%m-%dT%H:%M:%S")}
    print(json.dumps(res), flush=True)
    return res


def recover_orphan(log, failed_out="analysis_in/failed"):
    """If a previous driver process was stopped mid-run, the app may still have an open session.
    Wait for its run to end, close it, and keep it (export to failed_out) marked INTERRUPTED."""
    st = call("getStatus")
    sid = st.get("sessionId")
    if not sid:
        return
    while call("getStatus")["running"]:
        time.sleep(2)
    runs = call("listRuns", {"sessionId": sid})
    call("endSession")
    files = export(sid, failed_out)
    res = {"sessionId": sid, "status": "INTERRUPTED_DRIVER_STOPPED", "runs": [
        {"name": r["config"]["name"], "status": r["status"], "measured": r["config"]["measuredCount"]} for r in runs],
        "files": files, "finished": time.strftime("%Y-%m-%dT%H:%M:%S")}
    print(json.dumps(res), flush=True)
    with open(log, "a") as lf:
        lf.write(json.dumps(res) + "\n")


def batch(reps, out, log):
    """docs/SIL.md section 4: 8 profiles x reps FIXED + 4 profiles x reps NAIVE_FAILOVER, interleaved by
    replicate so slow drift does not line up with one profile. Failed runs are kept and rerun (max 2)."""
    profiles = list(json.load(open(os.path.join(os.path.dirname(__file__), "profiles.json")))["profiles"])
    failover = ["sil_baseline"] + [p for p in profiles if p.startswith("sil_scen_")]
    jobs = [(p, "FIXED", r) for r in range(1, reps + 1) for p in profiles] + \
           [(p, "NAIVE_FAILOVER", r) for r in range(1, reps + 1) for p in failover]
    done = set()
    if os.path.exists(log):
        for l in open(log):
            x = json.loads(l)
            if x.get("status") == "COMPLETED":
                done.add((x["profile"], x["selection"], x["rep"], x.get("measured", RUN_CFG["measuredCount"])))
    recover_orphan(log)
    with open(log, "a") as lf:
        for p, sel, r in jobs:
            if (p, sel, r, RUN_CFG["measuredCount"] if sel == "FIXED" else MULTIPATH_MEASURED) in done:
                continue
            for attempt in range(1, 4):
                try:
                    res = run(p, sel, "", out, r)
                except Exception as e:  # precheck/connect failure before a session existed
                    res = {"profile": p, "selection": sel, "rep": r, "sessionId": None, "status": "PRECHECK_FAILED", "error": repr(e)}
                res["attempt"] = attempt
                lf.write(json.dumps(res) + "\n"); lf.flush()
                if res["status"] == "COMPLETED":
                    break
                time.sleep(5)


def model_batch(reps, out, log):
    """MODEL_BASED_SELECTOR online (docs/SELECTOR_ONLINE_RESULTS.md): sil_baseline + the three sil_scen_*
    profiles x reps (randomSeed = replicate), warm-up 10 + measured 200, the same settings as the
    NAIVE_FAILOVER batch; interleaved by replicate. Refuses to start unless the app has a model loaded."""
    m = call("getSelectorModel")
    if not m.get("loaded"):
        raise SystemExit(f"selector model not loaded: {m.get('reason')}")
    print(json.dumps({"selectorModel": {k: m.get(k) for k in ("version", "source", "sha256")}}), flush=True)
    profiles = list(json.load(open(os.path.join(os.path.dirname(__file__), "profiles.json")))["profiles"])
    targets = ["sil_baseline"] + [p for p in profiles if p.startswith("sil_scen_")]
    done = set()
    if os.path.exists(log):
        done = {(x["profile"], x["rep"]) for x in map(json.loads, open(log)) if x.get("status") == "COMPLETED"}
    with open(log, "a") as lf:
        for r in range(1, reps + 1):
            for p in targets:
                if (p, r) in done:
                    continue
                for attempt in range(1, 4):
                    try:
                        res = run(p, "MODEL_BASED_SELECTOR", "", out, r)
                    except Exception as e:
                        res = {"profile": p, "selection": "MODEL_BASED_SELECTOR", "rep": r, "sessionId": None, "status": "PRECHECK_FAILED", "error": repr(e)}
                    res["attempt"] = attempt
                    res["model_version"] = m.get("version")
                    lf.write(json.dumps(res) + "\n"); lf.flush()
                    if res["status"] == "COMPLETED":
                        break
                    time.sleep(5)


def main():
    ap = argparse.ArgumentParser()
    sp = ap.add_subparsers(dest="cmd", required=True)
    sp.add_parser("setup"); sp.add_parser("status")
    r = sp.add_parser("run")
    r.add_argument("profile"); r.add_argument("--selection", default="FIXED")
    r.add_argument("--tag", default=""); r.add_argument("--rep", type=int, default=1)
    r.add_argument("--out", default="analysis_in")
    b = sp.add_parser("batch")
    b.add_argument("--reps", type=int, default=3); b.add_argument("--out", default="analysis_in")
    b.add_argument("--log", default="build_logs/sil/batch_runs_seeded.jsonl")
    mb = sp.add_parser("model-batch")
    mb.add_argument("--reps", type=int, default=3); mb.add_argument("--out", default="analysis_in/selector_online")
    mb.add_argument("--log", default="build_logs/selector_online/model_runs.jsonl")
    a = ap.parse_args()
    if a.cmd == "setup": setup()
    elif a.cmd == "status": status()
    elif a.cmd == "batch": batch(a.reps, a.out, a.log)
    elif a.cmd == "model-batch": model_batch(a.reps, a.out, a.log)
    else: run(a.profile, a.selection, a.tag, a.out, a.rep)


if __name__ == "__main__":
    sys.exit(main())
