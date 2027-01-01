"""Build TSUCreative and test it inside a synthetic parent mod, offline."""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import sys
import tempfile
from zipfile import ZipFile

from jarjar import embed

ROOT = Path(__file__).resolve().parent
TOOLS = ROOT.parent / 'tools'
sys.path.insert(0, str(TOOLS))
from neo262 import compile_java, verified


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('libraries', type=Path, help='Prism Launcher libraries directory')
    args = parser.parse_args()
    if not __debug__:
        parser.error('Run without Python optimization (-O)')
    libs = verified(args.libraries, TOOLS / 'neoforge-21.1.262.sha256')
    output = ROOT / 'build'
    output.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output) as temp:
        work = Path(temp)
        classes = work / 'classes'
        compile_java([ROOT / 'src'], classes, libs)
        jar = work / 'tsucreative-0.1.0.jar'
        subprocess.run(['jar', '--create', '--date=2026-12-27T00:00:00Z', '--file', jar,
                        '-C', classes, '.', '-C', ROOT / 'resources', '.', '-C', ROOT, 'LICENSE'], check=True)
        with ZipFile(jar) as archive:
            assert archive.read('LICENSE') == (ROOT / 'LICENSE').read_bytes()
            assert archive.read('su/tactics/creative/Creative.class')[6:8] == (69).to_bytes(2)
        parent = work / 'parent'
        embed(parent, jar)
        fixture = work / 'fixture.jar'
        with ZipFile(fixture, 'w') as archive:
            archive.writestr('META-INF/neoforge.mods.toml',
                             '[modproperties.tsuresearch]\ntsucreative=["research:desk", "research:lab", "research:sample"]\n')
            for path in sorted(parent.rglob('*')):
                if path.is_file():
                    archive.write(path, path.relative_to(parent))
        with ZipFile(fixture) as archive:
            assert archive.read('META-INF/jarjar/' + jar.name) == jar.read_bytes()
        tests = work / 'tests'
        compile_java([ROOT / 'test'], tests, [jar, *libs])
        classpath = os.pathsep.join(map(str, [tests, jar, *libs]))
        subprocess.run(['java', '-ea', '-Djava.awt.headless=true', '-cp', classpath,
                        'su.tactics.creative.CreativeTest', fixture], cwd=work, check=True)
        target = output / jar.name
        jar.replace(target)
        print(hashlib.sha256(target.read_bytes()).hexdigest(), target)


if __name__ == '__main__':
    main()
