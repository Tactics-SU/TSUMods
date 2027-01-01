"""Reproduce the original compile-only Pickup API v1 SDK, not a runtime mod."""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import sys
import tempfile
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

ROOT = Path(__file__).resolve().parent
TOOLS = ROOT.parent / "tools"
sys.path.insert(0, str(TOOLS))
from neo262 import verified

VERSION = "0.5.1-plain-drop-local"
EXPECTED = "35718511a5689bcb04d4ddfe0198354f14e74e00a512a87e89e9bbfc11aab3e0"
PACKAGE = Path("su/tactics/tsuwrench/api/v1")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("libraries", type=Path, help="Prism Launcher libraries directory")
    args = parser.parse_args()
    libs = verified(args.libraries, TOOLS / "neoforge-21.1.262.sha256")
    output = ROOT / "build"
    output.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output) as temp:
        work = Path(temp)
        classes = work / "classes"
        sources = sorted((ROOT / "src/main/java" / PACKAGE).glob("*.java"))
        # WrenchRemovalV1 links to the runtime. Compile against its signature only.
        # The signature is never packaged, and no Wrench implementation is required.
        subprocess.run(["javac", "-proc:none", "--release", "21", "-encoding", "UTF-8",
                        "-g", "-implicit:none", "-cp", os.pathsep.join(map(str, libs)),
                        "-d", classes, ROOT / "sdk/signature/BreakTransaction.java", *sources],
                       check=True)
        entries = {
            "LICENSE": (ROOT / "sdk/LICENSE").read_bytes(),
            "META-INF/MANIFEST.MF": (
                f"Manifest-Version: 1.0\r\nImplementation-Version: {VERSION}\r\n\r\n"
            ).encode("ascii"),
        }
        for path in (classes / PACKAGE).glob("*.class"):
            entries[path.relative_to(classes).as_posix()] = path.read_bytes()
        jar = work / f"tsuwrench-pickup-api-v1-{VERSION}.jar"
        with ZipFile(jar, "x") as archive:
            for name, value in sorted(entries.items()):
                entry = ZipInfo(name, (2026, 12, 11, 0, 0, 0))
                entry.external_attr = 0o644 << 16
                archive.writestr(entry, value, compress_type=ZIP_DEFLATED)
        actual = hashlib.sha256(jar.read_bytes()).hexdigest()
        if actual != EXPECTED:
            raise SystemExit(f"Historical SDK checksum mismatch: {actual}, expected {EXPECTED}")
        target = output / jar.name
        jar.replace(target)
        print(actual, target)


if __name__ == "__main__":
    main()
