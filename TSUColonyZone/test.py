"""Offline checks for a locally built Zone JAR; no server or Minecraft bootstrap."""
import argparse
import os
from pathlib import Path
import subprocess
import sys
import tempfile

root = Path(__file__).resolve().parent
tools = root.parent / 'tools'
sys.path.insert(0, str(tools))
from neo262 import compile_java, verified
from build import MC_SHA, WRENCH_SDK_SHA, digest

parser = argparse.ArgumentParser(description=__doc__)
for name in ('libraries', 'minecolonies', 'sdk', 'mod'):
    parser.add_argument(name, type=Path)
args = parser.parse_args()
if digest(args.minecolonies) != MC_SHA or digest(args.sdk) != WRENCH_SDK_SHA:
    parser.error('Check MineColonies and Wrench SDK hashes')
libs = verified(args.libraries, tools / 'neoforge-21.1.262.sha256')
cp = [args.mod.resolve(), args.minecolonies.resolve(), *libs]
sdk = args.sdk.resolve()
with tempfile.TemporaryDirectory(dir=args.mod.resolve().parent) as tmp:
    tests = Path(tmp) / 'tests'
    compile_java([root / 'test'], tests, [*cp, sdk])
    for name in ('RouteResetCheck', 'DependencyCheck'):
        for mode in (['absent', 'compatible'] if name == 'DependencyCheck' else ['']):
            paths = [tests, *cp]
            if mode == 'compatible':
                paths.append(sdk)
            subprocess.run(['java', '-ea', '-cp', os.pathsep.join(map(str, paths)),
                            'su.tactics.tsucolonyzone.' + name, *([mode] if mode else [])],
                           cwd=tmp, check=True)
