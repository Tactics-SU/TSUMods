"""Build TSUResearch and its example datapack; run offline tests against packaged files."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import runpy
import subprocess
import sys
import tempfile
import tomllib
from zipfile import ZipFile, ZipInfo

from cameras import generate

ROOT = Path(__file__).resolve().parent
TOOLS = ROOT.parent / "tools"
CREATIVE = ROOT.parent / "TSUCreative"
sys.path.insert(0, str(TOOLS))
from neo262 import verified, compile_java


def check_jar(jar, creative):
    with ZipFile(jar) as z:
        names = z.namelist()
        assert z.testzip() is None and len(names) == len(set(names))
        assert z.read("LICENSE") == (ROOT / "LICENSE").read_bytes()
        assert z.read("META-INF/jarjar/" + creative.name) == creative.read_bytes()
        for name in names:
            if name.endswith(".json"):
                json.loads(z.read(name))
            if name.endswith(".class"):
                assert name.startswith("su/tactics/research/") and "Test" not in name
                assert int.from_bytes(z.read(name)[6:8], "big") == 69
        meta = tomllib.loads(z.read("META-INF/neoforge.mods.toml").decode())
    mod, = meta["mods"]
    assert (mod["modId"], mod["version"], meta["license"]) == (
        "tsuresearch", "0.7.0", "LicenseRef-MITNC-1.0")
    deps = {d["modId"]: d for d in meta["dependencies"]["tsuresearch"]}
    for name in ("tsuengineering", "tsumultiblocks"):
        d = deps[name]
        assert (d["type"], d["side"], d["ordering"]) == ("required", "BOTH", "AFTER")
    assert deps["tsuwrench"]["type"] == "optional"
    return [deps[k]["versionRange"] for k in ("neoforge", "tsuengineering", "tsumultiblocks")]


def test(work, jar, cp, ranges):
    tests = ROOT / "qa/tests"
    classes = work / "tests"
    sources = [tests / "CoreTest.java", CREATIVE / "test/CreativeTest.java"]
    subprocess.run(["javac", "--release", "25", "-encoding", "UTF-8", "-proc:none",
                    "-d", classes, "-cp", os.pathsep.join(map(str, cp)), *sources], check=True)

    def run(main, *args):
        subprocess.run(["java", "-ea", "-Djava.awt.headless=true", "-cp",
                        os.pathsep.join(map(str, [classes, *cp])), main, *args],
                       cwd=work, check=True)

    run("su.tactics.creative.CreativeTest", jar)
    run("su.tactics.research.CoreTest", *ranges)
    # Item doubles shadow game classes only in the payment test JVM.
    inventory = work / "inventory"
    compile_java([tests / "inventory"], inventory, cp)
    cp = [inventory, *cp]
    run("su.tactics.research.PaymentTest", ROOT / "demo/data/demo/tsuresearch/technologies/trial.json")
    subprocess.run([sys.executable, "-B", ROOT / "qa/validate.py", work], check=True)


def build(libraries, mods, work):
    cp = verified(libraries, TOOLS / "neoforge-21.1.262.sha256")
    cp += verified(mods, ROOT / "dependencies.sha256")
    extras = work / "mixinextras-neoforge-0.5.5.jar"
    universal, = [p for p in cp if p.name == "neoforge-21.1.262-universal.jar"]
    with ZipFile(universal) as z:
        extras.write_bytes(z.read("META-INF/jarjar/" + extras.name))
    cp.append(extras)
    creative = mods / "tsucreative-0.1.0.jar"
    classes = work / "classes"
    compile_java([ROOT / "src"], classes, cp)
    runpy.run_path(str(CREATIVE / "jarjar.py"))["embed"](classes, creative)
    generate(classes / "assets/tsuresearch")
    jar = work / "tsuresearch-0.7.0.jar"
    subprocess.run(["jar", "--create", "--date=2026-12-27T00:00:00Z", "--file", jar,
                    "-C", classes, ".", "-C", ROOT / "resources", ".", "-C", ROOT, "LICENSE"],
                   check=True)
    demo = work / "tsuresearch-mechanical-demo.zip"
    with ZipFile(demo, "w") as archive:
        for path in sorted((ROOT / "demo").rglob("*")):
            if path.is_file() and path.suffix in (".json", ".mcmeta"):
                contents = path.read_bytes()
                json.loads(contents)
                archive.writestr(ZipInfo(path.relative_to(ROOT / "demo").as_posix()), contents)
    ranges = check_jar(jar, creative)
    test(work, jar, [jar, *cp], ranges)
    for artifact in (jar, demo):
        dest = artifact.replace(work.parent / artifact.name)
        print(hashlib.sha256(dest.read_bytes()).hexdigest(), dest)


if __name__ == "__main__":
    if not __debug__:
        sys.exit("Run without -O: assertions are required")
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("libraries", type=Path)
    parser.add_argument("mods", type=Path)
    args = parser.parse_args()
    output = ROOT / "build"
    output.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output) as temp:
        build(args.libraries.resolve(), args.mods.resolve(), Path(temp))
