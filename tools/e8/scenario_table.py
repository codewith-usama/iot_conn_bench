#!/usr/bin/env python3
"""E8: summarise the change-scenario diffs (git diff --numstat <base> <branch> -- variants/e8).

  python3 tools/e8/scenario_table.py [build_logs/e8/scenarios]
Counts files and lines (added + deleted) split into main source, tests and build files.
"""
import collections, glob, os, re, sys

d = sys.argv[1] if len(sys.argv) > 1 else "build_logs/e8/scenarios"
rows = {}
for f in sorted(glob.glob(os.path.join(d, "numstat_*.txt"))):
    v, s = re.match(r"numstat_(\w)_(\w+)\.txt", os.path.basename(f)).groups()
    c = collections.Counter()
    for line in open(f):
        add, dele, path = line.rstrip("\n").split("\t")
        kind = "test" if "/src/test/" in path else "build" if path.endswith(".kts") else "main"
        c[f"{kind}_files"] += 1
        c[f"{kind}_add"] += int(add); c[f"{kind}_del"] += int(dele)
    patch = open(os.path.join(d, f"diff_{v}_{s}.patch")).read().split("diff --git")[1:]
    c["new_main_files"] = sum(1 for blk in patch if "new file mode" in blk and "/src/main/" in blk.splitlines()[0])
    rows[(v, s)] = c

print("| Scenario | Variant | Main files changed (new) | Main lines +/− | Test files | Test lines +/− | Build files | Build lines +/− |")
print("|---|---|---:|---:|---:|---:|---:|---:|")
for s in ("toggle", "stub", "failover"):
    for v in "abc":
        c = rows.get((v, s))
        if c is None:
            print(f"| {s} | ({v}) | n/a | n/a | n/a | n/a | n/a | n/a |")
            continue
        print(f"| {s} | ({v}) | {c['main_files']} ({c['new_main_files']}) | +{c['main_add']}/−{c['main_del']} | "
              f"{c['test_files']} | +{c['test_add']}/−{c['test_del']} | {c['build_files']} | +{c['build_add']}/−{c['build_del']} |")
