#!/usr/bin/env python3
"""E8 (RQ3) static metrics for the three demo variants in variants/e8 (run on the E8 base commit).

  python3 tools/e8/metrics.py [--e8 variants/e8] [--out analysis_out/e8]

Per variant: (a) = a-ble + a-mqtt + a-matter, (b) = b-multipath, (c) = c-abstraction.
  loc        cloc: non-blank, non-comment Kotlin lines (main and test separately)
  complexity detekt complexity report: total McCabe (mcc), logical LOC, functions, per-function mcc
             (CyclomaticComplexMethod with threshold 1 so every function is listed)
  duplication PMD CPD (Kotlin, --minimum-tokens 50); detekt has no clone detector
  deps       Gradle artifacts declared + distinct external packages imported by main sources
  api        public declarations from binary-compatibility-validator dumps (<module>/api/*.api)
  tests      JUnit test cases executed (build/test-results XML; run `gradlew testDebugUnitTest` first)
  dex        d8 --release size of the variant's own classes (classes.jar from the AAR, no deps)
Tool versions are recorded in the output. Prints a Markdown summary; writes e8_metrics.json.
"""
import argparse, glob, json, os, re, shutil, subprocess, tempfile, xml.etree.ElementTree as ET, zipfile

VARIANTS = {"a": ["a-ble", "a-mqtt", "a-matter"], "b": ["b-multipath"], "c": ["c-abstraction"]}
OWN_PKG = ("e8.", "com.thesis.iotconnbench.")
SDK = os.path.expanduser("~/Library/Android/sdk")
DETEKT_CFG = """complexity:
  CyclomaticComplexMethod:
    active: true
    threshold: 1
    ignoreSimpleWhenEntries: false
    ignoreSingleWhenExpression: false
    ignoreNestingFunctions: false
"""


def sh(*cmd, **kw):
    return subprocess.run(cmd, capture_output=True, text=True, **kw)


def cloc(paths):
    if not paths:
        return 0
    r = sh("cloc", "--json", "--quiet", "--include-lang=Kotlin", *paths)
    j = json.loads(r.stdout or "{}")
    return j.get("Kotlin", {}).get("code", 0)


def detekt(paths, tmp):
    cfg = os.path.join(tmp, "detekt.yml")
    open(cfg, "w").write(DETEKT_CFG)
    md, txt = os.path.join(tmp, "d.md"), os.path.join(tmp, "d.txt")
    sh("detekt", "--input", ",".join(paths), "--config", cfg, "--build-upon-default-config",
       "--report", f"md:{md}", "--report", f"txt:{txt}")
    m = open(md).read()
    num = lambda pat: int(re.search(pat, m).group(1).replace(",", ""))
    funcs = [int(x) for x in re.findall(r"CyclomaticComplexMethod - (\d+)/1 -", open(txt).read())]
    return {
        "mcc_total": num(r"\* ([\d,]+) cyclomatic complexity \(mcc\)"),
        "cognitive_total": num(r"\* ([\d,]+) cognitive complexity"),
        "lloc": num(r"\* ([\d,]+) logical lines of code \(lloc\)"),
        "functions": len(funcs),
        "mcc_per_function_max": max(funcs) if funcs else 0,
        "mcc_per_function_mean": round(sum(funcs) / len(funcs), 2) if funcs else 0,
        "functions_mcc_ge_10": sum(1 for f in funcs if f >= 10),
    }


def cpd(paths, tmp):
    if not shutil.which("pmd"):
        return None
    lst = os.path.join(tmp, "files.txt")
    files = [f for p in paths for f in glob.glob(os.path.join(p, "**", "*.kt"), recursive=True)]
    open(lst, "w").write(",".join(files))
    r = sh("pmd", "cpd", "--language", "kotlin", "--minimum-tokens", "50", "--format", "xml", "--file-list", lst, "--no-fail-on-violation")
    root = ET.fromstring(r.stdout) if r.stdout.strip() else None
    local = lambda el: el.tag.rsplit("}", 1)[-1]  # the report uses an XML namespace
    dups = [el for el in root if local(el) == "duplication"] if root is not None else []
    occ = lambda d: [f for f in d if local(f) == "file"]
    # duplicated lines/tokens = those of every occurrence beyond the first
    return {"clone_groups": len(dups),
            "duplicated_lines": sum(int(d.get("lines")) * (len(occ(d)) - 1) for d in dups),
            "duplicated_tokens": sum(int(d.get("tokens")) * (len(occ(d)) - 1) for d in dups),
            "clones": [{"lines": int(d.get("lines")), "tokens": int(d.get("tokens")),
                        "at": [f"{os.path.basename(f.get('path'))}:{f.get('line')}" for f in occ(d)]} for d in dups]}


def deps(e8, mods, main_dirs):
    pat = re.compile(r'"implementation"\("([^":]+:[^":]+):')  # main-code (non-test) dependencies
    arts = set(pat.findall(open(os.path.join(e8, "build.gradle.kts")).read()))
    for m in mods:
        arts |= set(pat.findall(open(os.path.join(e8, m, "build.gradle.kts")).read()))
    pkgs = set()
    for d in main_dirs:
        for f in glob.glob(os.path.join(d, "**", "*.kt"), recursive=True):
            for imp in re.findall(r"^import ([\w.]+)", open(f).read(), re.M):
                if imp.startswith(OWN_PKG):
                    continue
                parts = imp.split(".")[:-1]  # drop the imported symbol (class or top-level function)
                # package = segments up to the first capitalised (outer class) segment
                pk = []
                for p in parts:
                    if p[:1].isupper():
                        break
                    pk.append(p)
                pkgs.add(".".join(pk))
    return {"gradle_artifacts": sorted(arts), "gradle_artifact_count": len(arts),
            "imported_packages": sorted(pkgs), "imported_package_count": len(pkgs)}


BOILER = re.compile(r"fun (component\d+|copy|copy\$default|equals|hashCode|toString) ")


def api(e8, mods):
    types = members = boiler = 0
    for m in mods:
        for f in glob.glob(os.path.join(e8, m, "api", "*.api")):
            for line in open(f):
                if re.match(r"^public .*(class|interface) ", line):
                    types += 1
                elif line.startswith("\tpublic") and " synthetic " not in line:
                    members += 1
                    if BOILER.search(line):
                        boiler += 1
    return {"public_types": types, "public_members": members, "public_members_excl_data_boilerplate": members - boiler}


def tests(e8, mods):
    n = fail = 0
    for m in mods:
        for f in glob.glob(os.path.join(e8, m, "build", "test-results", "testDebugUnitTest", "TEST-*.xml")):
            s = ET.parse(f).getroot()
            n += int(s.get("tests")); fail += int(s.get("failures")) + int(s.get("errors"))
    return {"test_cases": n, "failed": fail}


def dex(e8, mods, tmp):
    bt = sorted(glob.glob(os.path.join(SDK, "build-tools", "*")))[-1]
    total = 0
    for m in mods:
        aar = glob.glob(os.path.join(e8, m, "build", "outputs", "aar", "*-debug.aar"))
        if not aar:
            return None
        d = tempfile.mkdtemp(dir=tmp)
        with zipfile.ZipFile(aar[0]) as z:
            z.extract("classes.jar", d)
        out = os.path.join(d, "dex"); os.makedirs(out)
        r = sh(os.path.join(bt, "d8"), "--release", "--min-api", "27", "--output", out, os.path.join(d, "classes.jar"))
        if r.returncode != 0:
            raise SystemExit(r.stderr)
        total += sum(os.path.getsize(f) for f in glob.glob(os.path.join(out, "*.dex")))
    return {"dex_bytes_own_code": total, "d8": os.path.basename(bt)}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--e8", default="variants/e8")
    ap.add_argument("--out", default="analysis_out/e8")
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)
    res = {"tools": {
        "cloc": sh("cloc", "--version").stdout.strip(),
        "detekt": sh("detekt", "--version").stdout.strip(),
        "pmd": next((l for l in sh("pmd", "--version").stdout.splitlines() if l.startswith("PMD ")), "?") if shutil.which("pmd") else "NOT INSTALLED",
    }, "variants": {}}
    with tempfile.TemporaryDirectory() as tmp:
        for v, mods in VARIANTS.items():
            main_dirs = [os.path.join(a.e8, m, "src", "main", "kotlin") for m in mods]
            test_dirs = [p for p in (os.path.join(a.e8, m, "src", "test", "kotlin") for m in mods) if os.path.isdir(p)]
            res["variants"][v] = {
                "modules": mods,
                "files_main": sum(len(glob.glob(os.path.join(d, "**", "*.kt"), recursive=True)) for d in main_dirs),
                "loc_main": cloc(main_dirs), "loc_test": cloc(test_dirs),
                "loc_main_per_module": {m: cloc([d]) for m, d in zip(mods, main_dirs)},
                "complexity": detekt(main_dirs, tmp),
                "duplication": cpd(main_dirs, tmp),
                "deps": deps(a.e8, mods, main_dirs),
                "api": api(a.e8, mods),
                "tests": tests(a.e8, mods),
                "dex": dex(a.e8, mods, tmp),
            }
    json.dump(res, open(os.path.join(a.out, "e8_metrics.json"), "w"), indent=2)
    print("tools:", json.dumps(res["tools"]))
    print("| metric | (a) single-path x3 | (b) ad hoc multipath | (c) abstraction slice |\n|---|---:|---:|---:|")
    rows = [
        ("Kotlin files (main)", lambda r: r["files_main"]),
        ("Non-comment LOC, main (cloc)", lambda r: r["loc_main"]),
        ("Non-comment LOC, tests (cloc)", lambda r: r["loc_test"]),
        ("Logical LOC (detekt lloc)", lambda r: r["complexity"]["lloc"]),
        ("Cyclomatic complexity, total (detekt mcc)", lambda r: r["complexity"]["mcc_total"]),
        ("Functions", lambda r: r["complexity"]["functions"]),
        ("mcc per function, mean / max", lambda r: f'{r["complexity"]["mcc_per_function_mean"]} / {r["complexity"]["mcc_per_function_max"]}'),
        ("Cognitive complexity, total (detekt)", lambda r: r["complexity"]["cognitive_total"]),
        ("Clone groups / duplicated lines (CPD, 50 tokens)", lambda r: "n/a" if r["duplication"] is None else f'{r["duplication"]["clone_groups"]} / {r["duplication"]["duplicated_lines"]}'),
        ("Gradle artifacts", lambda r: r["deps"]["gradle_artifact_count"]),
        ("External packages imported", lambda r: r["deps"]["imported_package_count"]),
        ("Public types", lambda r: r["api"]["public_types"]),
        ("Public members (all / excl. data-class boilerplate)", lambda r: f'{r["api"]["public_members"]} / {r["api"]["public_members_excl_data_boilerplate"]}'),
        ("JVM unit tests (pass)", lambda r: f'{r["tests"]["test_cases"]} ({r["tests"]["test_cases"] - r["tests"]["failed"]})'),
        ("Own-code dex bytes (d8 --release, no deps)", lambda r: "n/a" if r["dex"] is None else r["dex"]["dex_bytes_own_code"]),
    ]
    for name, f in rows:
        print(f"| {name} | " + " | ".join(str(f(res['variants'][v])) for v in "abc") + " |")


if __name__ == "__main__":
    main()
