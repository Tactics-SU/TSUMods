"""Offline build of the dedicated-server mod. See BUILD.md for the inputs."""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
import tomllib
from zipfile import ZipFile, ZipInfo

ROOT = Path(__file__).resolve().parent


def libraries(base):
    paths = []
    for line in (ROOT / 'libraries.sha256').read_text(encoding='utf-8').splitlines():
        expected, name = line.split(maxsplit=1)
        path = base / name
        with path.open('rb') as stream:
            if hashlib.file_digest(stream, 'sha256').hexdigest() != expected:
                raise SystemExit(f'SHA-256 mismatch: {path}')
        paths.append(path)
    return paths


def compile_java(files, output, cp):
    subprocess.run(['javac', '--release', '25', '-encoding', 'UTF-8', '-proc:none',
                    '-classpath', os.pathsep.join(map(str, cp)), '-d', output, *files], check=True)


def package(classes, target):
    with ZipFile(target, 'x') as jar:
        jar.writestr(ZipInfo('META-INF/neoforge.mods.toml'), (ROOT / 'neoforge.mods.toml').read_bytes())
        jar.writestr(ZipInfo('LICENSE'), (ROOT / 'LICENSE').read_bytes())
        for path in sorted(classes.rglob('*.class')):
            name = path.relative_to(classes).as_posix()
            data = path.read_bytes()
            if not name.startswith('su/tactics/frontier/') or data[:8] != bytes.fromhex('cafebabe00000045'):
                raise SystemExit(f'Unexpected class or bytecode version: {name}')
            jar.writestr(ZipInfo(name), data)
    with ZipFile(target) as jar:
        if bad := jar.testzip():
            raise SystemExit(f'CRC error: {bad}')
        meta = tomllib.loads(jar.read('META-INF/neoforge.mods.toml').decode('utf-8'))
        mod, = meta['mods']
        if mod['modId'] != 'tsufrontiercore' or meta['license'] != 'LicenseRef-MITNC-1.0':
            raise SystemExit('Incorrect mod ID or license')
        return f"{mod['modId']}-{mod['version']}.jar"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('libraries', type=Path, help='NeoForge 21.1.269 server libraries directory')
    parser.add_argument('--against', type=Path, nargs=2, metavar=('GEOLOGY', 'BITERS'),
                        help='compile against real mod JARs instead of the bundled declarations')
    args = parser.parse_args()
    cp = libraries(args.libraries)
    build = ROOT / 'build'
    build.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=build) as temp:
        work = Path(temp)
        if args.against:
            cp.extend(args.against)
        else:
            api = work / 'api'
            compile_java(sorted((ROOT / 'compile-only').glob('*.java')), api, cp)
            cp.append(api)
        classes = work / 'classes'
        compile_java(sorted((ROOT / 'src').glob('*.java')), classes, cp)
        candidate = work / 'core.jar'
        target = build / package(classes, candidate)
        tests = work / 'tests'
        compile_java([ROOT / 'test/SceneTest.java'], tests, [candidate])
        subprocess.run(['java', '-ea', '-cp', os.pathsep.join(map(str, [tests, candidate])),
                        'su.tactics.frontier.SceneTest'], check=True)
        candidate.replace(target)
    print(hashlib.sha256(target.read_bytes()).hexdigest(), target)


if __name__ == '__main__':
    main()
