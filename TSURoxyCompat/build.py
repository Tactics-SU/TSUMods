#!/usr/bin/env python3
"""Offline Java 25 build. Pass a new --work subdirectory of registered scratch."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parent
NAMESPACE = "lab/craftoria/roxycompat/"
RESOURCE_NAMES = (
    "META-INF/MANIFEST.MF",
    "META-INF/TSU-ROXY-COMPAT-NOTICE.md",
    "META-INF/services/net.neoforged.neoforgespi.locating.IModFileReader",
    "tsu-roxy-compat.mixins.json",
)
PAYLOADS = (
    "client/ResidentMask", "mixin/AcediumFrameMixin", "mixin/BoundaryMaskMixin", "mixin/ResidentSectionsAccess",
)


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def verify(path, expected):
    actual = digest(path)
    if actual != expected:
        raise SystemExit(f"wrong SHA-256 for {path.name}: {actual}, expected {expected}")
    return path


def run_java(tool, options, args_path, work):
    windows = tool.suffix.lower() == ".exe"

    def native(path):
        path = path.resolve()
        if windows and os.name != "nt":
            return subprocess.check_output(["wslpath", "-w", str(path)], text=True).strip()
        return str(path)

    separator = ";" if windows else os.pathsep
    values = [native(x) if isinstance(x, Path) else separator.join(map(native, x)) if isinstance(x, list) else x
              for x in options]
    with args_path.open("x", encoding="utf-8", newline="\n") as out:
        for value in values:
            out.write('"' + value.replace("\\", "\\\\").replace('"', '\\"') + '"\n')
    prefix = "-J" if tool.stem == "javac" else ""
    subprocess.run([str(tool), prefix + "-XX:-UsePerfData", prefix + "-Djava.io.tmpdir=" + native(work),
                    "@" + native(args_path)], check=True, cwd=work)


def build(args):
    lock = json.loads((ROOT / "build-lock.json").read_text())
    libs = [verify(args.libraries / name, sha) for name, sha in lock["libraries"].items()]
    inputs = {name: verify(getattr(args, name), sha) for name, sha in lock["archives"].items()}
    work = args.work.resolve()
    work.mkdir(mode=0o700)
    classes = work / "classes"
    classes.mkdir()
    sodium = work / "sodium-api.jar"
    with zipfile.ZipFile(inputs["sodium"]) as wrapper, wrapper.open(lock["sodium_entry"]) as entry, sodium.open("xb") as out:
        shutil.copyfileobj(entry, out)
    sources = sorted((ROOT / "src/main/java").rglob("*.java")) + sorted((ROOT / "src/compileOnly/java").rglob("*.java"))
    run_java(args.javac, ["--release", "25", "-proc:none", "-d", classes,
                          "-classpath", [*libs, inputs["roxy"], inputs["voxy"], inputs["acedium"], sodium], *sources],
             work / "javac.args", work)

    staged = {name: (ROOT / "src/main/resources" / name).read_bytes() for name in RESOURCE_NAMES}
    staged["LICENSE"] = (ROOT / "LICENSE").read_bytes()
    # The manifest is kept at canonical CRLF even when checked out on Linux.
    manifest = staged[RESOURCE_NAMES[0]].decode("ascii").splitlines()
    staged[RESOURCE_NAMES[0]] = ("\r\n".join(manifest).rstrip("\r\n") + "\r\n\r\n").encode("ascii")
    for name in PAYLOADS:
        staged["game/" + name.rsplit("/", 1)[1] + ".bin"] = (classes / (NAMESPACE + name + ".class")).read_bytes()
    for cls in sorted((classes / (NAMESPACE + "spi")).glob("*.class")):
        staged[cls.relative_to(classes).as_posix()] = cls.read_bytes()
    with args.out.open("xb") as raw, zipfile.ZipFile(raw, "w") as jar:
        for name, data in staged.items():
            # Fixed ZIP metadata and stored entries (no compressor/version variance).
            zipinfo = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0))
            zipinfo.create_system = 3
            zipinfo.external_attr = 0o100644 << 16
            jar.writestr(zipinfo, data)
    with zipfile.ZipFile(args.out) as jar:
        if jar.namelist() != list(staged) or jar.testzip() is not None:
            raise SystemExit("bad standalone JAR")
    print(f"{digest(args.out)}  {args.out}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("libraries", "roxy", "voxy", "acedium", "sodium", "javac", "work", "out"):
        parser.add_argument("--" + name, required=True, type=Path)
    build(parser.parse_args())


if __name__ == "__main__":
    main()
