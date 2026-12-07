#!/usr/bin/env python3
"""Train and evaluate a runtime path selector OFFLINE from exported benchmark records.

Input : one or more *.records.csv exports from FIXED-mode runs that measure several paths in
        ROUND_ROBIN order (every round has one operation per path, so every path's outcome is
        known at every round and the policies can be replayed counterfactually).
Output: <out>/selector_report.md, selector_rounds.csv, frozen_selector.json

frozen_selector.json carries the final tree twice: as text (rules_text, for reading) and as structured
JSON ("tree": nested split/leaf nodes, for the app's online MODEL_BASED_SELECTOR). Split semantics are
scikit-learn's: go left iff float32(x[feature]) <= threshold. "model_version" is a hash of the model
content (features, classes, tree, window, penalty), so the same model always has the same version.
selector_rounds.csv gains pred_FROZEN_TREE: the frozen tree's own (in-sample) predictions, used by
the app's unit tests to check that the Kotlin evaluator matches scikit-learn.

Policies compared (replayed on the same rounds):
  FIXED_<path>      always that path
  NAIVE_FAILOVER    stay on the current path until it fails, then move to the next in priority order
  RULES             path with the lowest rolling median RTT among paths with no recent failure
  TREE              shallow decision tree (depth <= 3) on runtime-observable features
  LOGREG            multinomial logistic regression on the same features
  ORACLE            best path in hindsight (analysis reference only, not deployable)

Validation is leave-one-condition-out: the learned models are trained on all other condition
labels and scored on the held-out one. Features use only information available BEFORE the round
(rolling RTT and failures of previous rounds), never the condition label.

SIL data trains the pipeline, not the thesis selector: the models learn the injected profiles.
"""
import argparse, hashlib, json, pathlib, sys
import numpy as np, pandas as pd

ap = argparse.ArgumentParser()
ap.add_argument("csv", nargs="+")
ap.add_argument("--out", default="analysis_out/selector")
ap.add_argument("--window", type=int, default=5, help="rolling window (rounds) for features")
ap.add_argument("--timeout-penalty-ms", type=float, default=None,
                help="cost of a failed op in time-to-success; default = the run's timeout")
ap.add_argument("--priority", default="BLE,MQTT_V5,MATTER", help="naive failover order")
a = ap.parse_args()
out = pathlib.Path(a.out); out.mkdir(parents=True, exist_ok=True)

df = pd.concat([pd.read_csv(p) for p in a.csv], ignore_index=True)
df = df[(df.is_warmup.astype(str).str.lower() != "true") & (df.selection_mode == "FIXED")].copy()
df["success"] = df.success.astype(str).str.lower() == "true"
df["rtt_ms"] = df.rtt_ns / 1e6
df["cond"] = df.condition_labels.astype(str).str.split("|").str[0]
paths = [p for p in a.priority.split(",") if p in set(df.protocol)]
if len(paths) < 2:
    sys.exit(f"need >= 2 paths in the data, found {sorted(set(df.protocol))}")
penalty = a.timeout_penalty_ms or float((df.t_end_ns - df.t_start_ns)[~df.success].max() / 1e6 if (~df.success).any() else 5000)

# ---- one row per (run, round): outcome of every path ------------------------------------
rows = []
for run_id, g in df.sort_values("sequence").groupby("run_id"):
    g = g.copy(); g["round"] = np.arange(len(g)) // len(paths)
    for r, gr in g.groupby("round"):
        if set(gr.protocol) != set(paths):
            continue
        row = {"run_id": run_id, "round": r, "cond": gr.cond.iloc[0], "mode": gr.execution_mode.iloc[0]}
        for _, x in gr.iterrows():
            row[f"ok_{x.protocol}"] = bool(x.success)
            row[f"rtt_{x.protocol}"] = x.rtt_ms if x.success else np.nan
        rows.append(row)
R = pd.DataFrame(rows)
if R.empty:
    sys.exit("no complete rounds: export FIXED runs with ROUND_ROBIN order over all selected paths")

# ---- runtime-observable features (previous rounds only) ---------------------------------
feat_cols = []
for p in paths:
    R[f"cost_{p}"] = np.where(R[f"ok_{p}"], R[f"rtt_{p}"], penalty)
    g = R.groupby("run_id")
    R[f"f_med_{p}"] = g[f"rtt_{p}"].transform(lambda s: s.shift(1).rolling(a.window, min_periods=1).median())
    R[f"f_fail_{p}"] = g[f"ok_{p}"].transform(lambda s: (~s.astype(bool)).astype(float).shift(1).rolling(a.window, min_periods=1).sum())
    R[f"f_last_ok_{p}"] = g[f"ok_{p}"].transform(lambda s: s.astype(float).shift(1))
    feat_cols += [f"f_med_{p}", f"f_fail_{p}", f"f_last_ok_{p}"]
R[feat_cols] = R[feat_cols].fillna({c: (penalty if "med" in c else 0.0) for c in feat_cols})
R["oracle"] = R[[f"cost_{p}" for p in paths]].idxmin(axis=1).str.replace("cost_", "")

def rules(row):
    healthy = [p for p in paths if row[f"f_fail_{p}"] == 0]
    cand = healthy or paths
    return min(cand, key=lambda p: row[f"f_med_{p}"])

def naive(group):
    cur, out_ = paths[0], []
    for _, row in group.iterrows():
        out_.append(cur)
        if not row[f"ok_{cur}"]:
            cur = paths[(paths.index(cur) + 1) % len(paths)]
    return out_

R["pick_RULES"] = R.apply(rules, axis=1)
R["pick_NAIVE_FAILOVER"] = np.concatenate([naive(g) for _, g in R.groupby("run_id", sort=False)])
for p in paths:
    R[f"pick_FIXED_{p}"] = p
R["pick_ORACLE"] = R.oracle

# ---- learned models, leave-one-condition-out --------------------------------------------
from sklearn.tree import DecisionTreeClassifier, export_text
from sklearn.linear_model import LogisticRegression
from sklearn.preprocessing import StandardScaler
from sklearn.pipeline import make_pipeline
conds = sorted(R.cond.unique())
R["pick_TREE"] = None; R["pick_LOGREG"] = None
for c in conds:
    tr, te = R.cond != c, R.cond == c
    if tr.sum() == 0 or R.loc[tr, "oracle"].nunique() < 2:
        R.loc[te, "pick_TREE"] = R.loc[te, "pick_RULES"]; R.loc[te, "pick_LOGREG"] = R.loc[te, "pick_RULES"]; continue
    t = DecisionTreeClassifier(max_depth=3, min_samples_leaf=5, random_state=0).fit(R.loc[tr, feat_cols], R.loc[tr, "oracle"])
    m = make_pipeline(StandardScaler(), LogisticRegression(max_iter=2000)).fit(R.loc[tr, feat_cols], R.loc[tr, "oracle"])
    R.loc[te, "pick_TREE"] = t.predict(R.loc[te, feat_cols]); R.loc[te, "pick_LOGREG"] = m.predict(R.loc[te, feat_cols])

# ---- score every policy ------------------------------------------------------------------
policies = [f"FIXED_{p}" for p in paths] + ["NAIVE_FAILOVER", "RULES", "TREE", "LOGREG", "ORACLE"]
def score(sub, pol):
    picks = sub[f"pick_{pol}"]
    ok = np.array([sub.iloc[i][f"ok_{pk}"] for i, pk in enumerate(picks)])
    cost = np.array([sub.iloc[i][f"cost_{pk}"] for i, pk in enumerate(picks)])
    orc = sub[[f"cost_{p}" for p in paths]].min(axis=1).to_numpy()
    switches = int((picks.to_numpy()[1:] != picks.to_numpy()[:-1]).sum())
    return dict(rounds=len(sub), success_rate=ok.mean(), mean_cost_ms=cost.mean(), median_cost_ms=np.median(cost),
                regret_ms=(cost - orc).mean(), switches=switches)
res = pd.DataFrame([{"cond": c, "policy": pol, **score(R[R.cond == c], pol)} for c in conds for pol in policies]
                   + [{"cond": "ALL", "policy": pol, **score(R, pol)} for pol in policies])

# ---- freeze the final tree on all data (for implementation as Kotlin rules) -------------
final = DecisionTreeClassifier(max_depth=3, min_samples_leaf=5, random_state=0).fit(R[feat_cols], R.oracle)


def tree_json(clf, names):
    """Nested JSON of a fitted sklearn tree: split nodes and leaves (class = argmax of the leaf's value)."""
    t = clf.tree_
    def node(i):
        if t.children_left[i] == t.children_right[i]:  # leaf
            return {"leaf": True, "class": str(clf.classes_[int(np.argmax(t.value[i][0]))]), "samples": int(t.n_node_samples[i])}
        return {"feature": names[t.feature[i]], "feature_index": int(t.feature[i]), "threshold": float(t.threshold[i]),
                "samples": int(t.n_node_samples[i]), "left": node(t.children_left[i]), "right": node(t.children_right[i])}
    return node(0)


tree = tree_json(final, feat_cols)
core = {"features": feat_cols, "classes": [str(c) for c in final.classes_], "tree": tree, "window_rounds": a.window,
        "timeout_penalty_ms": penalty}
model_version = "tree-" + hashlib.sha256(json.dumps(core, sort_keys=True).encode()).hexdigest()[:12]
R["pred_FROZEN_TREE"] = final.predict(R[feat_cols])
frozen = {"model": "DecisionTreeClassifier", "model_format": "sklearn-tree-json-v1", "model_version": model_version,
          "max_depth": 3, "features": feat_cols, "classes": list(final.classes_),
          "window_rounds": a.window, "timeout_penalty_ms": penalty, "trained_on_conditions": conds,
          "execution_modes": sorted(R["mode"].unique()), "rules_text": export_text(final, feature_names=feat_cols),
          "tree": tree, "split_rule": "left iff float32(x[feature]) <= threshold",
          "feature_definitions": {
              "f_med_<path>": "median RTT (ms) of the successful attempts among the path's last window_rounds attempts; "
                              "timeout_penalty_ms if there are none",
              "f_fail_<path>": "failed attempts among the path's last window_rounds attempts (0 if none)",
              "f_last_ok_<path>": "1 if the path's last attempt succeeded, else 0 (0 if never attempted)"},
          "warning": "trained on SIL data: reflects injected profiles, not radio behaviour" if "SIMULATED" in set(R["mode"]) else ""}
(out / "frozen_selector.json").write_text(json.dumps(frozen, indent=2))
R.to_csv(out / "selector_rounds.csv", index=False)
res.to_csv(out / "selector_results.csv", index=False)
with open(out / "selector_report.md", "w") as f:
    f.write("# Offline selector evaluation\n\n")
    f.write(f"Execution modes: {', '.join(frozen['execution_modes'])}. Paths: {', '.join(paths)}. Rounds: {len(R)}. "
            f"Failure cost: {penalty:.0f} ms. Learned models scored leave-one-condition-out.\n\n")
    if frozen["warning"]:
        f.write(f"**{frozen['warning']}.** Use as a pipeline demonstration only.\n\n")
    try:
        f.write(res.round(3).to_markdown(index=False))
    except ImportError:  # tabulate not installed
        f.write("```\n" + res.round(3).to_string(index=False) + "\n```")
    f.write("\n\n## Frozen decision tree (all data)\n\n```\n" + frozen["rules_text"] + "```\n")
print(res[res.cond == "ALL"].round(3).to_string(index=False))
print(f"\nwrote {out}/selector_report.md, selector_results.csv, selector_rounds.csv, frozen_selector.json")
