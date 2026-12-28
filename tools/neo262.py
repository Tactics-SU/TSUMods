"""Offline JDK 25 build for projects using the pinned NeoForge 21.1.262 client."""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
import tomllib
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED


def verified(root, manifest):
    paths = []
    for line in manifest.read_text(encoding='utf-8').splitlines():
        digest, name = line.split(maxsplit=1)
        path = root / name
        with path.open('rb') as stream:
            if hashlib.file_digest(stream, 'sha256').hexdigest() != digest:
                raise SystemExit(f'SHA-256 mismatch: {path}')
        paths.append(path.resolve())
    return paths


def compile_java(roots, dest, classpath):
    sources = [file for root in roots for file in sorted(root.rglob('*.java'))]
    subprocess.run(['javac', '--release', '25', '-encoding', 'UTF-8', '-proc:none',
                    '-d', dest, '-cp', os.pathsep.join(map(str, classpath)), *sources], check=True)


def build(root, sources, resources, tests, checks, nested=()):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('libraries', type=Path, help='Prism libraries directory')
    parser.add_argument('mods', type=Path, help='directory containing the pinned mod dependencies')
    args = parser.parse_args()
    libraries = verified(args.libraries, Path(__file__).with_name('neoforge-21.1.262.sha256'))
    mods = verified(args.mods, root / 'dependencies.sha256')
    metadata = tomllib.loads((resources / 'META-INF/neoforge.mods.toml').read_text(encoding='utf-8'))['mods'][0]
    target = root / 'build' / f"{metadata['modId']}-{metadata['version']}.jar"
    target.parent.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=target.parent) as tmp:
        work = Path(tmp)
        cp = [*mods, *libraries]
        embedded = [('neoforge-21.1.262-universal.jar', 'mixinextras-neoforge-0.5.5.jar'), *nested]
        for parent, jar in embedded:
            container, = [file for file in cp if file.name == parent]
            with ZipFile(container) as archive:
                path = work / jar
                path.write_bytes(archive.read('META-INF/jarjar/' + jar))
                cp.append(path)
        classes = work / 'classes'
        compile_java(sources, classes, cp)
        candidate = work / target.name
        # Preserve the entry order and fixed timestamp of the original smog build.
        date = (2026, 1, 1, 0, 0, 0)
        license_text = (root / 'LICENSE').read_bytes()
        if (resources / 'LICENSE').exists() and (resources / 'LICENSE').read_bytes() != license_text:
            raise SystemExit('Resource license does not match project LICENSE')
        with ZipFile(candidate, 'w') as archive:
            archive.writestr(ZipInfo('LICENSE', date), license_text, ZIP_DEFLATED)
            for base in (resources, classes):
                for path in sorted(base.rglob('*')):
                    if path.is_file() and path != resources / 'LICENSE':
                        entry = ZipInfo(path.relative_to(base).as_posix(), date)
                        archive.writestr(entry, path.read_bytes(), ZIP_DEFLATED)
        test = work / 'checks'
        compile_java(tests, test, [candidate, *cp])
        for main in checks:
            subprocess.run(['java', '-ea', '-Djava.awt.headless=true', '-Xmx512m', '-cp',
                            os.pathsep.join(map(str, [test, candidate, *cp])), main], cwd=work, check=True)
        candidate.replace(target)
    print(target)
