#!/usr/bin/env python3
"""Tables for docs/SIL_RESULTS.md from SIL exports (all data SIMULATED).

  python3 tools/analysis/sil_report_tables.py analysis_in/*.records.csv \
      --selector analysis_out/selector --out analysis_out/sil_tables.md

Every number is computed from the exported records (and, for the offline replay, from
sil_selector.py's outputs); nothing is typed in by hand. Percentiles are nearest-rank, as in
docs/EXPORT_SCHEMA.md and recompute_metrics.py.
"""
import argparse, json, math, pathlib
import numpy as np, pandas as pd

ap = argparse.ArgumentParser()
ap.add_argument("csv", nargs="+")
ap.add_argument("--profiles", default="tools/sil/profiles.json")
ap.add_argument("--selector", default="analysis_out/selector")
ap.add_argument("--out", default="analysis_out/sil_tables.md")
a = ap.parse_args()

prof = json.load(open(a.profiles))
PATHS = ["BLE", "MQTT_V5", "MATTER"]


def nr(vals, p):
    v = sorted(vals)
    if not v:
        return float("nan")
    return v[max(1, min(len(v), math.ceil(p / 100 * len(v)))) - 1]


df = pd.concat([pd.read_csv(p) for p in a.csv], ignore_index=True)
for c in ("is_warmup", "success"):
    df[c] = df[c].astype(str).str.lower() == "true"
df["rtt_ms"] = df.rtt_ns / 1e6
df["cond"] = df.condition_labels.astype(str).str.split(r"[;|]", regex=True).str[0]
assert set(df.execution_mode) == {"SIMULATED"}, set(df.execution_mode)
m = df[~df.is_warmup]
run_start = df.groupby("run_id").t_start_ns.min()
rep_of = {r: i + 1 for c, g in m.groupby(["cond", "selection_mode"]) for i, r in
          enumerate(g.sort_values("t_start_ns").run_id.drop_duplicates())}
m = m.assign(rep=m.run_id.map(rep_of))


def in_window(cond, path, seq):
    for s in prof["profiles"][cond]:
        if path in s["paths"] and seq >= s.get("from", 0) and seq < s.get("to", 10**9):
            return True
    return False


m = m.assign(win=[in_window(c, p, s) for c, p, s in zip(m.cond, m.protocol, m.sequence)])
L = []
fmt = lambda x, d=1: "–" if x is None or (isinstance(x, float) and np.isnan(x)) else f"{x:.{d}f}"

# ---- 1. run inventory ------------------------------------------------------------------
inv = m.groupby(["cond", "selection_mode", "rep", "run_id"]).agg(
    measured=("operation_id", "size"), paths=("protocol", "nunique")).reset_index()
L.append("### Run inventory (measured operations per run, SIMULATED)\n")
L.append("| Profile | Selection | Runs | Measured ops per run | Paths per run |\n|---|---|---|---|---|")
for (c, s), g in inv.groupby(["cond", "selection_mode"]):
    L.append(f"| `{c}` | {s} | {len(g)} | {', '.join(map(str, sorted(set(g.measured))))} | {', '.join(map(str, sorted(set(g.paths))))} |")

# ---- 1b. replicate seeding check ---------------------------------------------------------
import re
seed_of = {}
for c in a.csv:
    j = pathlib.Path(c.replace(".records.csv", ".session.json"))
    if j.exists():
        txt = j.read_text()
        eff = re.findall(r'"sil\.seed\.effective"\s*:\s*"(-?\d+)"', txt)
        run_seed = re.findall(r'"sil\.seed\.run"\s*:\s*"(-?\d+)"', txt)
        for rid in pd.read_csv(c, usecols=["run_id"]).run_id.unique():
            seed_of[rid] = (run_seed[0] if run_seed else "not recorded", eff[0] if eff else "not recorded")
L.append("\n### Replicate seeding check (SIMULATED)\n")
L.append("Run seed / effective seed from each run's adapter metadata. 'Distinct failure patterns' = number of different "
         "sets of failed (path, sequence) among the runs; 'distinct BLE model draws' compares the per-operation model latency "
         "`sil.base_ms` recorded in diagnostics_json (the seeded draw, independent of emulator timing).\n")
L.append("| Profile | Selection | Run seeds (rep 1, 2, 3) | Effective seeds | Distinct failure patterns | Distinct BLE model draws |\n|---|---|---|---|---|---|")
for (c, sel), g in m.groupby(["cond", "selection_mode"]):
    runs = g.sort_values("rep").drop_duplicates("run_id")[["rep", "run_id"]]
    fails = {r: frozenset(map(tuple, g[(g.run_id == r) & ~g.success][["protocol", "sequence"]].values)) for r in runs.run_id}
    ble = {r: tuple(g[(g.run_id == r) & (g.protocol == "BLE")].sort_values("sequence").diagnostics_json
                    .str.extract(r'"sil\.base_ms"\s*:\s*"([0-9.]+)"')[0]) for r in runs.run_id}
    L.append(f"| `{c}` | {sel} | {', '.join(seed_of.get(r, ('?', '?'))[0] for r in runs.run_id)} | "
             f"{', '.join(seed_of.get(r, ('?', '?'))[1] for r in runs.run_id)} | {len(set(fails.values()))} of {len(runs)} | "
             f"{len(set(ble.values()))} of {len(runs)} |")

# ---- 2. FIXED summary per profile x path (mean and min–max over the 3 runs) -------------
fx = m[m.selection_mode == "FIXED"]
per_run = []
for (c, rep, rid, p), g in fx.groupby(["cond", "rep", "run_id", "protocol"]):
    ok = g[g.success].rtt_ms.tolist()
    per_run.append(dict(cond=c, rep=rep, run_id=rid, path=p, n=len(g), ok=len(ok), succ=len(ok) / len(g),
                        timeouts=int((g.error_category == "TIMEOUT").sum()), p50=nr(ok, 50), p95=nr(ok, 95)))
PR = pd.DataFrame(per_run)
PR.to_csv(pathlib.Path(a.out).with_name("sil_fixed_per_run.csv"), index=False)
L.append("\n### FIXED round-robin runs: per profile and path (SIMULATED; mean of 3 runs, [min–max])\n")
L.append("| Profile | Path | Success rate | Timeouts / run | p50 ms | p95 ms |\n|---|---|---|---|---|---|")
for c in prof["profiles"]:
    for p in PATHS:
        g = PR[(PR.cond == c) & (PR.path == p)]
        if g.empty:
            continue
        cell = lambda col, d=1: f"{fmt(g[col].mean(), d)} [{fmt(g[col].min(), d)}–{fmt(g[col].max(), d)}]"
        L.append(f"| `{c}` | {p} | {cell('succ', 3)} | {cell('timeouts')} | {cell('p50')} | {cell('p95')} |")

# ---- 3. emulator/app overhead: baseline p50 - model median -------------------------------
L.append("\n### Emulator/app overhead on `sil_baseline` (observed p50 − model median, SIMULATED)\n")
L.append("| Path | Model median ms | Observed p50 per run (ms) | Overhead per run (ms) | Overhead mean [min–max] ms |\n|---|---|---|---|---|")
for p in PATHS:
    g = PR[(PR.cond == "sil_baseline") & (PR.path == p)].sort_values("rep")
    med = prof["base_latency"][p]["median_ms"]
    ov = g.p50 - med
    L.append(f"| {p} | {med} | {', '.join(fmt(x, 2) for x in g.p50)} | {', '.join(fmt(x, 2) for x in ov)} | "
             f"{fmt(ov.mean(), 2)} [{fmt(ov.min(), 2)}–{fmt(ov.max(), 2)}] |")

# ---- 4. impairment window check (FIXED): inside vs outside the window --------------------
L.append("\n### Injection check (FIXED runs): inside vs outside each profile's sequence window (pooled over 3 runs)\n")
L.append("| Profile | Path | Ops in window | Success in window | p50 in window ms | Ops outside | Success outside | p50 outside ms |\n|---|---|---|---|---|---|---|---|")
for c in prof["profiles"]:
    if c == "sil_baseline":
        continue
    for p in PATHS:
        g = fx[(fx.cond == c) & (fx.protocol == p)]
        if not g.win.any():
            continue
        i, o = g[g.win], g[~g.win]
        L.append(f"| `{c}` | {p} | {len(i)} | {fmt(i.success.mean(), 3)} | {fmt(nr(i[i.success].rtt_ms.tolist(), 50))} | "
                 f"{len(o)} | {fmt(o.success.mean(), 3) if len(o) else '–'} | {fmt(nr(o[o.success].rtt_ms.tolist(), 50))} |")

# ---- 5. online NAIVE_FAILOVER vs offline replay -------------------------------------------
nf = m[m.selection_mode == "NAIVE_FAILOVER"]
sel_dir = pathlib.Path(a.selector)
if not nf.empty and (sel_dir / "selector_results.csv").exists():
    frozen = json.load(open(sel_dir / "frozen_selector.json"))
    pen = frozen["timeout_penalty_ms"]
    res = pd.read_csv(sel_dir / "selector_results.csv")
    off = res[res.policy == "NAIVE_FAILOVER"].set_index("cond")
    runs_per_cond = fx.groupby("cond").run_id.nunique()
    on_rows = []
    for (c, rep, rid), g in nf.sort_values("sequence").groupby(["cond", "rep", "run_id"]):
        cost = np.where(g.success, g.rtt_ms, pen)
        picks = g.protocol.to_numpy()
        on_rows.append(dict(cond=c, rep=rep, n=len(g), succ=g.success.mean(), cost=cost.mean(),
                            switches=int((picks[1:] != picks[:-1]).sum()),
                            share=" / ".join(f"{(picks == p).mean():.2f}" for p in PATHS)))
    ON = pd.DataFrame(on_rows)
    ON.to_csv(pathlib.Path(a.out).with_name("sil_failover_online_per_run.csv"), index=False)
    L.append(f"\n### Online NAIVE_FAILOVER runs vs offline replay of NAIVE_FAILOVER (SIMULATED; failure cost {pen:.0f} ms as in sil_selector.py)\n")
    L.append("Online: 3 runs per profile, 200 measured decisions each (mean [min–max]). Offline: sil_selector.py replay on the "
             "3 FIXED runs of the same profile (60 rounds each). Exact comparison only for `sil_baseline` (see text).\n")
    L.append("| Profile | Online success | Offline success | Online mean cost ms | Offline mean cost ms | Online switches / run | Offline switches / run | Online path share BLE / MQTT / MATTER |\n|---|---|---|---|---|---|---|---|")
    for c, g in ON.groupby("cond"):
        cell = lambda col, d: f"{fmt(g[col].mean(), d)} [{fmt(g[col].min(), d)}–{fmt(g[col].max(), d)}]"
        o = off.loc[c] if c in off.index else None
        L.append(f"| `{c}` | {cell('succ', 3)} | {fmt(o.success_rate, 3) if o is not None else '–'} | {cell('cost', 1)} | "
                 f"{fmt(o.mean_cost_ms, 1) if o is not None else '–'} | {cell('switches', 1)} | "
                 f"{fmt(o.switches / runs_per_cond[c], 1) if o is not None else '–'} | {g.share.iloc[0] if len(g) == 1 else '; '.join(g.share)} |")

    # sequence-aligned: per path, success and p50 in/out of window, online vs FIXED
    L.append("\n### Sequence-aligned injection check: online failover ops vs FIXED ops of the same path, inside/outside the window\n")
    L.append("| Profile | Path | Online ops in window | Online success in window | FIXED success in window | Online ops outside | Online success outside | FIXED success outside | Online p50 outside ms | FIXED p50 outside ms |\n|---|---|---|---|---|---|---|---|---|---|")
    for c in sorted(nf.cond.unique()):
        for p in PATHS:
            on, fi = nf[(nf.cond == c) & (nf.protocol == p)], fx[(fx.cond == c) & (fx.protocol == p)]
            if on.empty:
                continue
            oi, oo, fi_, fo = on[on.win], on[~on.win], fi[fi.win], fi[~fi.win]
            s = lambda d: fmt(d.success.mean(), 3) if len(d) else "–"
            L.append(f"| `{c}` | {p} | {len(oi)} | {s(oi)} | {s(fi_)} | {len(oo)} | {s(oo)} | {s(fo)} | "
                     f"{fmt(nr(oo[oo.success].rtt_ms.tolist(), 50))} | {fmt(nr(fo[fo.success].rtt_ms.tolist(), 50))} |")

pathlib.Path(a.out).parent.mkdir(parents=True, exist_ok=True)
pathlib.Path(a.out).write_text("All values SIMULATED (SIL build). Generated by tools/analysis/sil_report_tables.py.\n\n" + "\n".join(L) + "\n")
print("\n".join(L))
