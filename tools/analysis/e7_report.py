#!/usr/bin/env python3
"""E7 (RQ3) runtime abstraction overhead — analysis. SIMULATED data (SIL build, Android emulator).

  python3 tools/analysis/e7_report.py [--in analysis_in/e7] [--out analysis_out/e7] [--label-prefix run]

Input: e7_<label>_b<k>_<PROTOCOL>_<MODE>.csv/.json from the SIL E7 harness (one row per operation).
Only labels starting with --label-prefix are analysed (the unscored warm-up is excluded).

Per path, for each comparison X - Y (ABSTRACTION - DIRECT, ABSTRACTION_SELECTOR - DIRECT,
ABSTRACTION_SELECTOR - ABSTRACTION) and each metric (call_ns, dispatch_ns):
  * difference of medians and of P95 (nearest rank), with a stratified bootstrap 95% CI
    (percentile method, B resamples; operations resampled with replacement within each run x mode
    block, so the run structure is kept),
  * Wilcoxon rank-sum / Mann-Whitney U, two-sided (operations are independent samples, not pairs),
    with Holm correction over all tests in the report, and the Hodges-Lehmann shift with its CI
    is NOT reported (median difference is the stated estimand),
  * per-run median differences (consistency across the 3 runs).
Also: selector decision time, per-block CPU (process and harness thread), GC, heap, PSS, and the
host dumpsys PSS samples. Only successful operations enter the latency statistics; failures are
counted per block.
"""
import argparse, glob, json, os, re

import numpy as np
import pandas as pd
from scipy.stats import mannwhitneyu

MODES = ["DIRECT", "ABSTRACTION", "ABSTRACTION_SELECTOR"]
COMPARE = [("ABSTRACTION", "DIRECT"), ("ABSTRACTION_SELECTOR", "DIRECT"), ("ABSTRACTION_SELECTOR", "ABSTRACTION")]
METRICS = ["call_ns", "dispatch_ns"]


def p95(x):
    """Nearest-rank P95 (same definition as the app's Metrics)."""
    x = np.sort(np.asarray(x))
    return x[int(np.ceil(0.95 * len(x))) - 1]


def p95_rows(a):
    """Nearest-rank P95 along axis 1 of a 2-D array (bootstrap replicates x samples)."""
    a = np.sort(a, axis=1)
    return a[:, int(np.ceil(0.95 * a.shape[1])) - 1]


def boot(groups_x, groups_y, B, rng):
    """Stratified bootstrap of median and P95 differences. groups_* = list of per-run arrays."""
    def resample(groups):
        return np.concatenate([g[rng.integers(0, len(g), size=(B, len(g)))] for g in groups], axis=1)
    rx, ry = resample(groups_x), resample(groups_y)
    dmed = np.median(rx, axis=1) - np.median(ry, axis=1)
    dp95 = p95_rows(rx) - p95_rows(ry)
    return np.percentile(dmed, [2.5, 97.5]), np.percentile(dp95, [2.5, 97.5])


def holm(pvals):
    order = np.argsort(pvals)
    m = len(pvals)
    adj = np.empty(m)
    running = 0.0
    for rank, i in enumerate(order):
        running = max(running, min(1.0, (m - rank) * pvals[i]))
        adj[i] = running
    return adj


def us(ns):
    return ns / 1e3


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--in", dest="inp", default="analysis_in/e7")
    ap.add_argument("--out", default="analysis_out/e7")
    ap.add_argument("--label-prefix", default="run")
    ap.add_argument("--boot", type=int, default=2000)
    ap.add_argument("--seed", type=int, default=20261207)
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)
    rng = np.random.default_rng(a.seed)

    csvs = sorted(f for f in glob.glob(os.path.join(a.inp, "e7_*.csv")) if re.match(rf"e7_{a.label_prefix}", os.path.basename(f)))
    if not csvs:
        raise SystemExit(f"no E7 CSVs with label prefix {a.label_prefix!r} in {a.inp}")
    ops = pd.concat([pd.read_csv(f) for f in csvs], ignore_index=True)
    blocks = pd.DataFrame([json.load(open(f[:-4] + ".json")) for f in csvs])
    ok = ops[ops.success]

    out = []
    w = out.append
    w("# E7 analysis output (SIMULATED — SIL build on the Android emulator)\n")
    w(f"Input: {len(csvs)} blocks, {len(ops)} measured operations ({len(ok)} successful). "
      f"Bootstrap B={a.boot}, RNG seed {a.seed}.\n")

    # ---- block overview
    bl = blocks[["label", "block", "protocol", "call_mode", "ops", "failures", "wall_ns", "process_cpu_ms",
                 "harness_thread_cpu_ns", "gc_count_delta", "java_heap_used_bytes_end", "pss_kb_end"]].copy()
    bl["proc_cpu_ms_per_op"] = bl.process_cpu_ms / bl.ops
    bl["harness_cpu_us_per_op"] = bl.harness_thread_cpu_ns / bl.ops / 1e3
    bl["cpu_util_pct"] = 100 * bl.process_cpu_ms * 1e6 / bl.wall_ns
    bl = bl.sort_values(["label", "block"])
    w("## Blocks\n```\n" + bl.drop(columns=["harness_thread_cpu_ns", "wall_ns"]).to_string(index=False) + "\n```\n")

    # ---- per-mode descriptive
    rows = []
    for (proto, mode), g in ok.groupby(["protocol", "call_mode"]):
        r = {"protocol": proto, "call_mode": mode, "n_ok": len(g)}
        for m in METRICS + ["adapter_ns"]:
            r[f"{m}_median_us"] = round(us(np.median(g[m])), 2)
            r[f"{m}_p95_us"] = round(us(p95(g[m])), 2)
        rows.append(r)
    desc = pd.DataFrame(rows)
    desc["call_mode"] = pd.Categorical(desc.call_mode, MODES)
    desc = desc.sort_values(["protocol", "call_mode"])
    w("## Per path and call mode (successful ops, pooled over runs; microseconds)\n```\n" + desc.to_string(index=False) + "\n```\n")

    # ---- comparisons
    comp = []
    for proto in sorted(ok.protocol.unique()):
        for x, y in COMPARE:
            gx = ok[(ok.protocol == proto) & (ok.call_mode == x)]
            gy = ok[(ok.protocol == proto) & (ok.call_mode == y)]
            if gx.empty or gy.empty:
                continue
            for m in METRICS:
                runs = sorted(set(gx.label) & set(gy.label))
                grx = [gx[gx.label == r][m].to_numpy(float) for r in runs]
                gry = [gy[gy.label == r][m].to_numpy(float) for r in runs]
                ax, ay = np.concatenate(grx), np.concatenate(gry)
                ci_med, ci_p95 = boot(grx, gry, a.boot, rng)
                u = mannwhitneyu(ax, ay, alternative="two-sided")
                comp.append({
                    "protocol": proto, "metric": m, "comparison": f"{x} - {y}",
                    "d_median_us": us(np.median(ax) - np.median(ay)),
                    "d_median_ci95_us": f"[{us(ci_med[0]):.2f}, {us(ci_med[1]):.2f}]",
                    "d_p95_us": us(p95(ax) - p95(ay)),
                    "d_p95_ci95_us": f"[{us(ci_p95[0]):.2f}, {us(ci_p95[1]):.2f}]",
                    "per_run_d_median_us": ", ".join(f"{us(np.median(a_) - np.median(b_)):.2f}" for a_, b_ in zip(grx, gry)),
                    "U": u.statistic, "p": u.pvalue,
                    # probability of superiority P(X > Y) + 0.5 P(X = Y): 0.5 = no shift
                    "PS": u.statistic / (len(ax) * len(ay)),
                    "n_x": len(ax), "n_y": len(ay),
                })
    cdf = pd.DataFrame(comp)
    cdf["p_holm"] = holm(cdf.p.to_numpy())
    show = cdf.copy()
    for c in ("d_median_us", "d_p95_us"):
        show[c] = show[c].map(lambda v: f"{v:.2f}")
    show["PS"] = show.PS.map(lambda v: f"{v:.3f}")
    show["p"] = show.p.map(lambda v: f"{v:.2e}")
    show["p_holm"] = show.p_holm.map(lambda v: f"{v:.2e}")
    w("## Mode differences (X - Y), microseconds; Wilcoxon rank-sum (Mann-Whitney U), Holm-adjusted\n```\n"
      + show.drop(columns=["U"]).to_string(index=False) + "\n```\n")

    # ---- selector decision time
    sel = ok[ok.call_mode == "ABSTRACTION_SELECTOR"]
    dec = sel.decision_ns.dropna()
    w("## Selector decision time (NaiveFailoverPolicy.select, ABSTRACTION_SELECTOR blocks)\n```\n" + pd.DataFrame([{
        "protocol": p, "n": len(g), "median_us": round(us(np.median(g)), 2), "p95_us": round(us(p95(g)), 2),
        "p99_us": round(us(np.percentile(g, 99)), 2), "max_us": round(us(g.max()), 2)}
        for p, g in sel.groupby("protocol").decision_ns]).to_string(index=False) + "\n```\n")
    switched = (sel.selected != sel.protocol).sum()
    w(f"Selections that left the target path: {switched} of {len(sel)}.\n")

    # ---- CPU / memory per mode
    agg = bl.groupby(["protocol", "call_mode"]).agg(
        blocks=("block", "count"),
        proc_cpu_ms_per_op_mean=("proc_cpu_ms_per_op", "mean"), proc_cpu_ms_per_op_min=("proc_cpu_ms_per_op", "min"),
        proc_cpu_ms_per_op_max=("proc_cpu_ms_per_op", "max"),
        harness_cpu_us_per_op_mean=("harness_cpu_us_per_op", "mean"), harness_cpu_us_per_op_min=("harness_cpu_us_per_op", "min"),
        harness_cpu_us_per_op_max=("harness_cpu_us_per_op", "max"),
        cpu_util_pct_mean=("cpu_util_pct", "mean"), gc_per_block_mean=("gc_count_delta", "mean"),
        heap_end_mb_mean=("java_heap_used_bytes_end", lambda s: s.mean() / 2**20), pss_end_mb_mean=("pss_kb_end", lambda s: s.mean() / 1024),
    ).reset_index()
    agg["call_mode"] = pd.Categorical(agg.call_mode, MODES)
    agg = agg.sort_values(["protocol", "call_mode"]).round(3)
    w("## CPU and memory per path and mode (mean [min, max] over runs)\n```\n" + agg.to_string(index=False) + "\n```\n")

    samples = "build_logs/e7/dumpsys_samples.jsonl"
    if os.path.exists(samples):
        s = [json.loads(l) for l in open(samples)]
        s = pd.DataFrame([x for x in s if x.get("total_pss_kb") and str(x.get("label", "")).startswith(a.label_prefix) and x.get("mode")])
        if not s.empty:
            ds = s.groupby(["protocol", "mode"]).total_pss_kb.agg(["count", "mean", "min", "max"]).reset_index()
            for c in ("mean", "min", "max"):
                ds[c] = (ds[c] / 1024).round(1)
            w("## Host `dumpsys meminfo` TOTAL PSS samples during blocks (MB)\n```\n" + ds.to_string(index=False) + "\n```\n")

    cdf.to_csv(os.path.join(a.out, "e7_comparisons.csv"), index=False)
    desc.to_csv(os.path.join(a.out, "e7_descriptive.csv"), index=False)
    bl.to_csv(os.path.join(a.out, "e7_blocks.csv"), index=False)
    agg.to_csv(os.path.join(a.out, "e7_cpu_mem.csv"), index=False)
    text = "\n".join(out)
    open(os.path.join(a.out, "e7_report.md"), "w").write(text)
    print(text)


if __name__ == "__main__":
    main()
