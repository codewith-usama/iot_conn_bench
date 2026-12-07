#!/usr/bin/env bash
# E8: create one branch per (variant, scenario) from the E8 base commit in a worktree, apply the
# scenario (tools/e8/scenarios.py), build + unit-test the variant modules, commit, and record the
# git diff. Usage: tools/e8/run_scenarios.sh <worktree> <base commit> <out dir>
set -euo pipefail
WT=$1; BASE=$2; OUT=$3; REPO=$(cd "$(dirname "$0")/../.." && pwd)
mkdir -p "$OUT"
for vs in a:toggle a:stub b:toggle b:stub b:failover c:toggle c:stub c:failover; do
  v=${vs%%:*}; s=${vs##*:}; br="e8/$v/$s"
  git -C "$WT" checkout -q -B "$br" "$BASE"
  python3 "$REPO/tools/e8/scenarios.py" "$WT/variants/e8" "$v" "$s"
  case $v in a) mods=":a-ble :a-mqtt :a-matter"; [ $s = stub ] && mods=":a-stub";; b) mods=":b-multipath";; c) mods=":c-abstraction";; esac
  tasks=""; for m in $mods; do tasks="$tasks $m:assembleDebug $m:testDebugUnitTest"; done
  if ! "$REPO/android/gradlew" -p "$WT/variants/e8" --console=plain $tasks > "$OUT/build_${v}_${s}.log" 2>&1; then
    echo "BUILD/TEST FAILED $br (see $OUT/build_${v}_${s}.log)"; exit 1; fi
  git -C "$WT" add -A variants/e8
  git -C "$WT" commit -q -m "E8 scenario: variant ($v) $s

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
  git -C "$WT" diff --numstat "$BASE" HEAD -- variants/e8 > "$OUT/numstat_${v}_${s}.txt"
  git -C "$WT" diff "$BASE" HEAD -- variants/e8 > "$OUT/diff_${v}_${s}.patch"
  echo "$br $(git -C "$WT" rev-parse --short HEAD) $(git -C "$WT" diff --shortstat "$BASE" HEAD -- variants/e8)"
done
