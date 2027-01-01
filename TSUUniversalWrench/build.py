"""Build the runtime separately from the historical compile-only SDK."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import tomllib
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

ROOT = Path(__file__).resolve().parent
TOOLS = ROOT.parent / "tools"
sys.path.insert(0, str(TOOLS))
from neo262 import verified


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("libraries", type=Path)
    parser.add_argument("mods", type=Path)
    args = parser.parse_args()
    libs = verified(args.libraries, TOOLS / "neoforge-21.1.262.sha256")
    mods = verified(args.mods, ROOT / "dependencies.sha256")
    src = ROOT / "src/main"
    resources = src / "resources"
    metadata = tomllib.loads((resources / "META-INF/neoforge.mods.toml").read_text(encoding="utf-8"))
    version = metadata["mods"][0]["version"]
    output = ROOT / "build"
    output.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output) as temp:
        work = Path(temp)
        extras = work / "extras.jar"
        universal, = [p for p in libs if p.name == "neoforge-21.1.262-universal.jar"]
        with ZipFile(universal) as archive:
            extras.write_bytes(archive.read("META-INF/jarjar/mixinextras-neoforge-0.5.5.jar"))
        classes = work / "classes"
        cp = os.pathsep.join(map(str, [*libs, extras, *mods]))
        subprocess.run(["javac", "--release", "25", "-encoding", "UTF-8", "-g",
                        "-proc:none", "-implicit:none", "-cp", cp, "-d", classes,
                        *sorted((src / "java").rglob("*.java"))], check=True)
        entries = {"LICENSE": (ROOT / "LICENSE").read_bytes(),
                   "META-INF/MANIFEST.MF": f"Manifest-Version: 1.0\r\nImplementation-Version: {version}\r\n\r\n".encode("ascii")}
        for folder in (classes, resources):
            for file in folder.rglob("*"):
                if not file.is_file():
                    continue
                name = file.relative_to(folder).as_posix()
                if name in entries:
                    raise ValueError(f"Duplicate entry: {name}")
                data = file.read_bytes()
                if name.endswith(".json"):
                    json.loads(data)
                if name.endswith(".class") and int.from_bytes(data[6:8], "big") != 69:
                    raise ValueError(f"Expected Java 25: {name}")
                entries[name] = data
        jar = work / f"tsuwrench-{version}.jar"
        with ZipFile(jar, "x") as archive:
            for name, value in sorted(entries.items()):
                entry = ZipInfo(name, (2026, 12, 11, 0, 0, 0))
                entry.external_attr = 0o644 << 16
                archive.writestr(entry, value, compress_type=ZIP_DEFLATED)
        with ZipFile(jar) as archive:
            if archive.testzip() or "su/tactics/tsuwrench/BreakTransaction$Attempt.class" not in archive.namelist():
                raise ValueError("Invalid runtime JAR or missing transaction implementation")
        target = output / jar.name
        jar.replace(target)
        print(hashlib.sha256(target.read_bytes()).hexdigest(), target)


if __name__ == "__main__":
    main()
