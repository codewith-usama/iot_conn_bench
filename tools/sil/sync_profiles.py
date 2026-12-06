#!/usr/bin/env python3
"""Copy tools/sil/profiles.json into SilProfiles.kt (PROFILES_JSON) so the app and docs never drift.
Run after editing profiles.json, then rebuild with -PsilMode=true."""
import json, pathlib, re, sys
root = pathlib.Path(__file__).resolve().parents[2]
src = root / "tools/sil/profiles.json"
kt = root / "android/app/src/sil/kotlin/com/thesis/iotconnbench/platform/paths/SilProfiles.kt"
data = json.loads(src.read_text())          # validates the JSON
text = json.dumps(data, indent=2)
if "$" in text or '"""' in text:
    sys.exit("profiles.json may not contain '$' or triple quotes (Kotlin raw string)")
k = kt.read_text()
new = re.sub(r'(const val PROFILES_JSON = """\n)(.*?)(\n""")', lambda m: m.group(1) + text + m.group(3), k, flags=re.S)
if new == k and "@@PROFILES_JSON@@" in k:
    new = k.replace("@@PROFILES_JSON@@", text)
kt.write_text(new)
print(f"synced {len(data['profiles'])} profiles into {kt.relative_to(root)}")
