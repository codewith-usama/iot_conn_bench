#!/usr/bin/env bash
# Verifies that variants/e8/c-abstraction is a byte-identical snapshot of the app sources at a commit
# (default 089b05d, the commit the E8 snapshot was taken from). Permissions.kt is an extract and is
# checked separately (it must equal AndroidSupport.kt lines 86-99 below its header comment).
set -euo pipefail
REV=${1:-089b05d}
C=variants/e8/c-abstraction/src/main/kotlin/com/thesis/iotconnbench
M=android/app/src/main/kotlin/com/thesis/iotconnbench
rc=0
for f in core/domain/ConnectivityAdapter.kt core/domain/Types.kt core/domain/AdapterConfig.kt core/domain/Events.kt \
         core/contract/PayloadCodec.kt core/contract/AckCorrelator.kt core/util/Json.kt core/select/SelectionPolicy.kt \
         platform/ble/BleGattAdapter.kt platform/mqtt/MqttV5Adapter.kt platform/matter/MatterControl.kt; do
  if git show "$REV:$M/$f" | cmp -s - "$C/$f"; then echo "identical  $f"; else echo "DIFFERS    $f"; rc=1; fi
done
f=platform/matter/MatterImpl.kt
if git show "$REV:android/app/src/matter/kotlin/com/thesis/iotconnbench/$f" | cmp -s - "$C/$f"; then echo "identical  $f (src/matter)"; else echo "DIFFERS    $f"; rc=1; fi
if diff -q <(git show "$REV:$M/platform/AndroidSupport.kt" | sed -n 86,99p) <(grep -v '^//' "$C/platform/Permissions.kt" | sed '/^package /,/^$/d' | sed '/^import /d' | sed '/./,$!d') >/dev/null; then
  echo "extract    platform/Permissions.kt (AndroidSupport.kt 86-99)"; else echo "CHECK      platform/Permissions.kt differs from AndroidSupport.kt 86-99 (see diff)"; fi
exit $rc
