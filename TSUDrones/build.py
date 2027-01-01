"""Build TSU Drones and run the offline checks on JDK 25."""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
import tomllib
import zipfile

ROOT = Path(__file__).resolve().parent


def verified(directory, manifest):
    paths = []
    for line in (ROOT / manifest).read_text(encoding="utf-8").splitlines():
        expected, name = line.split(maxsplit=1)
        path = (directory / name).resolve()
        with path.open("rb") as stream:
            actual = hashlib.file_digest(stream, "sha256").hexdigest()
        if actual != expected:
            raise SystemExit(f"SHA-256 mismatch: {path} (got {actual}, expected {expected})")
        paths.append(path)
    return paths


def compile_java(source, output, classpath):
    subprocess.run([
        "javac", "-proc:none", "--release", "25", "-encoding", "UTF-8",
        "-d", output, "-cp", os.pathsep.join(map(str, classpath)),
        *sorted((ROOT / source).rglob("*.java")),
    ], check=True)


def package(archive, classes):
    with zipfile.ZipFile(archive, "w") as jar:
        for folder in (classes, ROOT / "resources"):
            for file in sorted(folder.rglob("*")):
                if not file.is_file():
                    continue
                data = file.read_bytes()
                if file.suffix == ".class" and data[6:8] != bytes([0, 69]):
                    raise SystemExit(f"Expected Java 25 bytecode: {file}")
                entry = zipfile.ZipInfo(file.relative_to(folder).as_posix())
                jar.writestr(entry, data, zipfile.ZIP_DEFLATED)
        jar.writestr(zipfile.ZipInfo("LICENSE"), (ROOT / "LICENSE").read_bytes())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("libraries", type=Path, help="Minecraft and NeoForge 21.1.269 libraries")
    parser.add_argument("mods", type=Path, help="directory with the five pinned mod JARs")
    args = parser.parse_args()
    cp = verified(args.libraries, "libraries.sha256") + verified(args.mods, "dependencies.sha256")
    metadata = ROOT / "resources/META-INF/neoforge.mods.toml"
    mod = tomllib.loads(metadata.read_text(encoding="utf-8"))["mods"][0]
    target = ROOT / "build" / f"{mod['modId']}-{mod['version']}.jar"
    target.parent.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=target.parent) as tmp:
        work = Path(tmp)
        candidate = work / target.name
        compile_java("src", work / "classes", cp)
        package(candidate, work / "classes")
        compile_java("tests", work / "tests", [candidate, *cp])
        subprocess.run([
            "java", "-ea", "-cp", os.pathsep.join(map(str, [work / "tests", candidate, *cp])),
            "su.tactics.drones.Check",
        ], cwd=work, check=True)
        candidate.replace(target)
    print(target.name, hashlib.sha256(target.read_bytes()).hexdigest())


if __name__ == "__main__":
    main()
