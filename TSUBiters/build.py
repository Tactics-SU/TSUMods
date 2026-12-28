"""Build and check TSU Biters from the public tree. Python 3.11+, JDK 25."""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
import tomllib
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

ROOT = Path(__file__).resolve().parent
RESOURCES = ROOT / 'src/main/resources'
EXTRAS = 'mixinextras-neoforge-0.5.5.jar'
EXTRAS_SHA = 'f0c3e3c1ad835b80e70cb3f78359b71f107f74689523b4fb391f160ee487cfbf'
XAERO_SHA = '6a42b6f01bd96b496e5fcc07d4541bad1a699d9ec8ad58ad40d5dcfe23a7d4c7'


def checked(path, expected):
    with path.open('rb') as src:
        digest = hashlib.file_digest(src, 'sha256').hexdigest()
    if digest != expected:
        raise SystemExit(f'SHA-256 mismatch: {path} ({digest})')
    return path.resolve()


def dependencies(libraries, xaero, work):
    cp = []
    for line in (ROOT / 'libraries.sha256').read_text(encoding='utf-8').splitlines():
        digest, name = line.split(maxsplit=1)
        cp.append(checked(libraries / name, digest))
    universal, = [p for p in cp if p.name == 'neoforge-21.1.269-universal.jar']
    with ZipFile(universal) as jar:
        data = jar.read('META-INF/jarjar/' + EXTRAS)
    if hashlib.sha256(data).hexdigest() != EXTRAS_SHA:
        raise SystemExit('Unexpected MixinExtras in NeoForge')
    extras = work / EXTRAS
    extras.write_bytes(data)
    return [*cp, extras, checked(xaero, XAERO_SHA)]


def compile_java(files, target, cp):
    subprocess.run(['javac', '--release', '25', '-encoding', 'UTF-8', '-proc:none',
                    '-d', target, '-cp', os.pathsep.join(map(str, cp)), *files], check=True)


def package(candidate, classes):
    with ZipFile(candidate, 'w') as archive:
        def add(base, path):
            name = path.relative_to(base).as_posix()
            if name.endswith(('.jar', '.bbmodel', '.stl', 'development-breach.defaults')):
                raise ValueError(f'Unexpected resource: {name}')
            entry = ZipInfo(name, (2020, 1, 1, 0, 0, 0))
            archive.writestr(entry, path.read_bytes(), compress_type=ZIP_DEFLATED)

        for name in ('LICENSE', 'LICENSE-CODE.txt', 'LICENSE-ART.txt', 'CREDITS.md'):
            add(ROOT, ROOT / name)
        for base in (classes, RESOURCES):
            for path in sorted(p for p in base.rglob('*') if p.is_file()):
                add(base, path)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('libraries', type=Path, help='Prism Launcher libraries directory')
    parser.add_argument('xaero', type=Path, help="Xaero's World Map 1.47.0 NeoForge JAR")
    args = parser.parse_args()
    metadata = tomllib.loads((RESOURCES / 'META-INF/neoforge.mods.toml').read_text(encoding='utf-8'))
    version = metadata['mods'][0]['version']
    output = ROOT / 'build' / f'tsubiters-{version}-public.jar'
    output.parent.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output.parent) as tmp:
        work = Path(tmp)
        cp = dependencies(args.libraries, args.xaero, work)
        classes = work / 'classes'
        compile_java(sorted((ROOT / 'src/main/java').rglob('*.java')), classes, cp)
        candidate = work / output.name
        package(candidate, classes)
        checks = sorted((ROOT / 'test').glob('*Offline.java'))
        tests = work / 'tests'
        compile_java(checks, tests, [candidate, *cp])
        # The map integration must be optional at runtime. Run without Xaero.
        test_cp = os.pathsep.join(map(str, [tests, candidate, *cp[:-1]]))
        for check in checks:
            subprocess.run(['java', '-ea', '-cp', test_cp, 'su.tactics.tsubiters.waves.' + check.stem],
                           cwd=work, check=True)
        candidate.replace(output)
    print(output)


if __name__ == '__main__':
    main()
