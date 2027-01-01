"""Offline trial build. See BUILD.md for the two input directories."""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess as sp
import tempfile
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED


def verified(directory, manifest):
    for line in manifest.read_text(encoding="utf-8").splitlines():
        sha, name = line.split(maxsplit=1)
        path = (directory / name).resolve(strict=True)
        with path.open("rb") as stream:
            if hashlib.file_digest(stream, "sha256").hexdigest() != sha:
                raise SystemExit(f"SHA-256 mismatch: {path}")
        yield path


def build(work, cp):
    classes = work / "main"
    tests = work / "test"
    jar = work / "tsugeologycolonies-0.2.1.jar"

    def compile_dir(src, dest, inputs):
        sp.run(["javac", "--release", "25", "-proc:none", "-encoding", "UTF-8",
                "-cp", os.pathsep.join(map(str, inputs)), "-d", dest,
                *sorted(Path(src).rglob("*.java"))], check=True)

    compile_dir("src", classes, cp)
    with ZipFile(jar, "x") as archive:
        archive.writestr(ZipInfo("LICENSE"), Path("LICENSE").read_bytes())
        for directory in (classes, Path("resources")):
            for path in sorted(directory.rglob("*")):
                if not path.is_file():
                    continue
                data = path.read_bytes()
                if path.suffix == ".class" and data[6:8] != bytes([0, 69]):
                    raise ValueError(f"Expected Java 25: {path}")
                entry = ZipInfo(path.relative_to(directory).as_posix())
                archive.writestr(entry, data, compress_type=ZIP_DEFLATED)

    compile_dir("test", tests, [jar, *cp])
    logging = work / "log4j2.xml"
    logging.write_text('<Configuration><Appenders><Console name="out"/></Appenders>'
                       '<Loggers><Root level="warn"><AppenderRef ref="out"/></Root>'
                       '</Loggers></Configuration>', encoding="utf-8")

    def check(main, *args, patched=False):
        inputs = [tests, jar, *cp]
        if patched:
            inputs.insert(0, work / "patched")
        sp.run(["java", f"-Dlog4j.configurationFile={logging}", "-ea",
                "-cp", os.pathsep.join(map(str, inputs)), main, *args],
               check=True, cwd=work)

    check("Checks")
    services = tests / "META-INF/services"
    services.mkdir(parents=True)
    for api, impl in (("IMixinService", "Service"), ("IGlobalPropertyService", "Properties")):
        service = services / ("org.spongepowered.asm.service." + api)
        service.write_text(f"MixinSmoke${impl}\n", encoding="utf-8")
    check("MixinSmoke")
    check("MixinSmoke", "server")
    check("ModuleChecks", patched=True)
    return jar


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("libraries", type=Path)
    parser.add_argument("mods", type=Path)
    args = parser.parse_args()
    root = Path(__file__).resolve().parent
    cp = [*verified(args.mods, root / "dependencies.sha256"),
          *verified(args.libraries, root / "neoforge-21.1.262.sha256")]
    os.chdir(root)
    out = root / "build"
    out.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=out) as tmp:
        jar = build(Path(tmp), cp)
        target = jar.replace(out / jar.name)
        print(hashlib.sha256(target.read_bytes()).hexdigest(), target)
