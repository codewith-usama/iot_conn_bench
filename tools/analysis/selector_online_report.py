#!/usr/bin/env python3
"""Online MODEL_BASED_SELECTOR (SIL) vs online NAIVE_FAILOVER vs offline replay. SIMULATED data only.

  python3 tools/analysis/selector_online_report.py \
      --model-runs analysis_in/selector_online --failover-runs analysis_in --selector analysis_out/selector \
      --out analysis_out/selector_online

Per run (measured ops only): success rate, mean cost (RTT ms on success, the frozen model's
timeout_penalty_ms on failure — the same cost as sil_selector.py), median / P95 RTT of successes
(nearest rank), path switches, path share, fallbacks. Online numbers are per profile mean [min–max]
over the 3 runs. Offline numbers come from sil_selector.py on the FIXED round-robin runs:
  TREE (LOCO)       leave-one-condition-out tree (generalisation estimate)
  FROZEN_TREE       the deployed frozen tree replayed on all rounds (in-sample: trained on these conditions)
  NAIVE_FAILOVER    replay of naive failover
  ORACLE            best path in hindsight (reference)

Decision audit (online model runs): every operation must have one SELECTION_DECISION event with
the deployed model version; its logged features are recomputed here from the run's own records
(sil_selector.py definitions over each path's last attempts) and the exported tree is re-evaluated
(float32(x) <= threshold), which must reproduce the logged prediction; the record's path must equal
the decision's path.
"""
import argparse, glob, json, math, os, re

import numpy as np
import pandas as pd

PATHS = ["BLE", "MQTT_V5", "MATTER"]


def nr(vals, p):
    v = sorted(vals)
    return float("nan") if not v else v[max(1, min(len(v), math.ceil(p / 100 * len(v)))) - 1]


def load(dirpath, selection):
    recs, sess = [], {}
    for f in sorted(glob.glob(os.path.join(dirpath, "*.records.csv"))):
        d = pd.read_csv(f)
        d = d[d.selection_mode == selection]
        if d.empty:
            continue
        recs.append(d)
        s = json.load(open(f.replace(".records.csv", ".session.json")))
        for r in s["runs"]:
            sess[r["run_id"]] = s
    if not recs:
        return pd.DataFrame(), sess
    df = pd.concat(recs, ignore_index=True)
    for c in ("is_warmup", "success"):
        df[c] = df[c].astype(str).str.lower() == "true"
    df["rtt_ms"] = df.rtt_ns / 1e6
    df["cond"] = df.condition_labels.astype(str).str.split(r"[;|]", regex=True).str[0]
    assert set(df.execution_mode) == {"SIMULATED"}, set(df.execution_mode)
    rep = {r: i + 1 for c, g in df.groupby("cond") for i, r in enumerate(g.sort_values("t_start_ns").run_id.drop_duplicates())}
    df["rep"] = df.run_id.map(rep)
    df["seed"] = df.run_id.map(lambda r: next((x["config"].get("random_seed") for x in sess[r]["runs"] if x["run_id"] == r), None))
    return df, sess


def per_run(df, penalty, sess=None):
    rows = []
    for (c, rid), g in df[~df.is_warmup].sort_values("sequence").groupby(["cond", "run_id"]):
        picks = g.protocol.to_numpy()
        ok = g[g.success].rtt_ms.tolist()
        row = dict(cond=c, run_id=rid, seed=g.seed.iloc[0], n=len(g), succ=g.success.mean(),
                   cost=np.where(g.success, g.rtt_ms, penalty).mean(), p50=nr(ok, 50), p95=nr(ok, 95),
                   switches=int((picks[1:] != picks[:-1]).sum()),
                   **{f"share_{p}": (picks == p).mean() for p in PATHS},
                   fallbacks=int(g.selection_reason.astype(str).str.startswith("fallback").sum()))
        rows.append(row)
    return pd.DataFrame(rows)


def tree_predict(node, x):
    while not node.get("leaf"):
        node = node["left"] if np.float32(x[node["feature"]]) <= node["threshold"] else node["right"]
    return node["class"]


def audit(df, sess, frozen):
    """Recompute every logged decision of every online model run."""
    W, pen, feats = frozen["window_rounds"], frozen["timeout_penalty_ms"], frozen["features"]
    out = dict(runs=0, ops=0, decisions=0, version_ok=0, feature_ok=0, predict_ok=0, path_ok=0, fallbacks=0, max_abs_feature_diff=0.0)
    for rid, g in df.sort_values("sequence").groupby("run_id"):
        out["runs"] += 1
        ev = [e for e in sess[rid]["lifecycle_events"] if e["run_id"] == rid and e["kind"] == "SELECTION_DECISION"]
        ev = {int(e["attributes"]["sequence"]): e for e in ev}
        hist = {p: [] for p in PATHS}
        for _, r in g.iterrows():
            out["ops"] += 1
            e = ev.get(int(r.sequence))
            if e is None:
                continue
            out["decisions"] += 1
            a = e["attributes"]
            out["version_ok"] += a.get("model.version") == frozen["model_version"]
            x = {}
            for p in PATHS:
                h = hist[p][-W:]
                good = [v for ok, v in h if ok]
                x[f"f_med_{p}"] = float(np.median(good)) if good else pen
                x[f"f_fail_{p}"] = float(sum(1 for ok, _ in h if not ok))
                x[f"f_last_ok_{p}"] = 1.0 if h and h[-1][0] else 0.0
            diffs = [abs(float(a[f]) - x[f]) for f in feats]
            out["max_abs_feature_diff"] = max(out["max_abs_feature_diff"], max(diffs))
            out["feature_ok"] += all(d <= 1e-6 for d in diffs)
            out["predict_ok"] += tree_predict(frozen["tree"], {f: float(a[f]) for f in feats}) == a.get("model.predicted")
            out["path_ok"] += e["protocol"] == r.protocol
            out["fallbacks"] += str(e["detail"]).startswith("fallback")
            hist[r.protocol].append((bool(r.success), r.rtt_ms if r.success else None))
    return out


def frozen_replay(rounds, penalty):
    rows = []
    for c, g in rounds.groupby("cond"):
        picks = g["pred_FROZEN_TREE"].to_numpy()
        ok = np.array([g.iloc[i][f"ok_{p}"] for i, p in enumerate(picks)])
        cost = np.array([g.iloc[i][f"cost_{p}"] for i, p in enumerate(picks)])
        sw = sum(int((gg["pred_FROZEN_TREE"].to_numpy()[1:] != gg["pred_FROZEN_TREE"].to_numpy()[:-1]).sum()) for _, gg in g.groupby("run_id"))
        rows.append(dict(cond=c, policy="FROZEN_TREE", rounds=len(g), success_rate=ok.mean(), mean_cost_ms=cost.mean(), switches=sw))
    return pd.DataFrame(rows)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--model-runs", default="analysis_in/selector_online")
    ap.add_argument("--failover-runs", default="analysis_in")
    ap.add_argument("--selector", default="analysis_out/selector")
    ap.add_argument("--out", default="analysis_out/selector_online")
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)
    frozen = json.load(open(os.path.join(a.selector, "frozen_selector.json")))
    pen = frozen["timeout_penalty_ms"]
    md, msess = load(a.model_runs, "MODEL_BASED_SELECTOR")
    nf, _ = load(a.failover_runs, "NAIVE_FAILOVER")
    res = pd.read_csv(os.path.join(a.selector, "selector_results.csv"))
    rounds = pd.read_csv(os.path.join(a.selector, "selector_rounds.csv"))
    off = pd.concat([res[res.policy.isin(["TREE", "NAIVE_FAILOVER", "ORACLE", "FIXED_MQTT_V5"])], frozen_replay(rounds, pen)], ignore_index=True)
    runs_per_cond = rounds.groupby("cond").run_id.nunique()

    M, N = per_run(md, pen), per_run(nf, pen)
    M["selection"], N["selection"] = "MODEL_BASED_SELECTOR", "NAIVE_FAILOVER"
    both = pd.concat([M, N], ignore_index=True)
    both.to_csv(os.path.join(a.out, "online_per_run.csv"), index=False)
    au = audit(md, msess, frozen)
    json.dump(au, open(os.path.join(a.out, "decision_audit.json"), "w"), indent=2)

    L = ["# Online selector analysis output (SIMULATED)\n",
         f"Model {frozen['model_version']} (trained on {', '.join(frozen['trained_on_conditions'])}; execution modes "
         f"{', '.join(frozen['execution_modes'])}). Failure cost {pen:.1f} ms.\n",
         "## Decision audit (online MODEL_BASED_SELECTOR runs, warm-up + measured)\n", "```", json.dumps(au, indent=2), "```\n"]
    L.append("## Per run (measured ops)\n```\n" + both.round(3).to_string(index=False) + "\n```\n")
    cell = lambda s, d: f"{s.mean():.{d}f} [{s.min():.{d}f}–{s.max():.{d}f}]"
    L.append("## Per profile: online (mean [min–max] over runs) vs offline replay\n")
    L.append("| Profile | Policy | Runs | Success | Mean cost ms | p50 ms | P95 ms | Switches / run | Path share BLE / MQTT / MATTER | Fallbacks |")
    L.append("|---|---|---|---|---|---|---|---|---|---|")
    for c in sorted(set(M.cond) | set(N.cond)):
        for name, D in (("online MODEL_BASED_SELECTOR", M), ("online NAIVE_FAILOVER", N)):
            g = D[D.cond == c]
            if g.empty:
                continue
            share = " / ".join(f"{g[f'share_{p}'].mean():.2f}" for p in PATHS)
            L.append(f"| `{c}` | {name} | {len(g)} | {cell(g.succ, 3)} | {cell(g.cost, 1)} | {cell(g.p50, 1)} | {cell(g.p95, 1)} | "
                     f"{cell(g.switches, 1)} | {share} | {g.fallbacks.sum()} |")
        for pol, label in (("FROZEN_TREE", "offline FROZEN_TREE (in-sample)"), ("TREE", "offline TREE (LOCO)"),
                           ("NAIVE_FAILOVER", "offline NAIVE_FAILOVER"), ("FIXED_MQTT_V5", "offline FIXED_MQTT_V5"), ("ORACLE", "offline ORACLE")):
            o = off[(off.cond == c) & (off.policy == pol)]
            if o.empty:
                continue
            o = o.iloc[0]
            L.append(f"| `{c}` | {label} | {runs_per_cond.get(c, 0)} × {int(o.rounds) // max(1, runs_per_cond.get(c, 1))} rounds | "
                     f"{o.success_rate:.3f} | {o.mean_cost_ms:.1f} | – | – | {o.switches / max(1, runs_per_cond.get(c, 1)):.1f} | – | – |")
    # paired by seed: model minus naive, per profile
    L.append("\n## Online model − online naive failover, paired by seed (mean cost ms; success)\n")
    L.append("| Profile | Δ mean cost per seed (1, 2, 3) | Δ success per seed |\n|---|---|---|")
    for c in sorted(set(M.cond) & set(N.cond)):
        m_, n_ = M[M.cond == c].set_index("seed"), N[N.cond == c].set_index("seed")
        seeds = sorted(set(m_.index) & set(n_.index))
        L.append(f"| `{c}` | {', '.join(f'{m_.cost[s] - n_.cost[s]:+.1f}' for s in seeds)} | "
                 f"{', '.join(f'{m_.succ[s] - n_.succ[s]:+.3f}' for s in seeds)} |")
    text = "\n".join(L)
    open(os.path.join(a.out, "selector_online_report.md"), "w").write(text)
    print(text)


if __name__ == "__main__":
    main()
