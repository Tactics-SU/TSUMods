#!/usr/bin/env python3
"""Offline Java 25 build with the installed, hash-pinned NeoForge client compile API."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import subprocess as sp
import tempfile
import tomllib
from zipfile import ZipFile, ZipInfo

ROOT = Path(__file__).resolve().parent
SRC = ROOT / 'src/main/java'
RES = ROOT / 'src/main/resources'
MC_SHA = '7afee521fbe6787eda14647542e926210eb528a3da79b4729aca08507d92cc9e'
WRENCH_SDK_SHA = '35718511a5689bcb04d4ddfe0198354f14e74e00a512a87e89e9bbfc11aab3e0'


def digest(path):
    with path.open('rb') as binary:
        return hashlib.file_digest(binary, 'sha256').hexdigest()


def compile_sources(javac, out, classpath, sources):
    """Use a javac argfile, including on WSL with the Windows JDK."""
    windows = javac.suffix.lower() == '.exe'
    def path(p):
        if windows and os.name != 'nt':
            return sp.check_output(['wslpath', '-m', p], text=True).strip()
        return p.as_posix()

    tmp = path(out)
    env = {k:v for k,v in os.environ.items() if k not in (
        'JDK_JAVA_OPTIONS','JAVA_TOOL_OPTIONS','_JAVA_OPTIONS','JDK_JAVAC_OPTIONS','CLASSPATH')}
    env.update(TEMP=tmp, TMP=tmp, TMPDIR=str(out))
    java = [str(javac),'-J-XX:-UsePerfData','-J-Djava.io.tmpdir='+tmp,'-J-Duser.home='+tmp]
    version = sp.check_output([*java, '-version'], env=env, text=True).strip()
    if not re.fullmatch(r'javac 25(?:[.+-].*)?', version):
        raise ValueError(f'JDK 25 required; got {version}')
    classes = out / 'classes'
    classes.mkdir()
    args = ['--release','25','-encoding','UTF-8','-proc:none','-g:source,lines',
        '-cp', (';' if windows else ':').join(path(p) for p in classpath), '-d', path(classes)]
    args.extend(path(p) for p in sorted(sources))
    argfile = out / 'javac.args'
    argfile.write_text('\n'.join('"'+s.replace('\\','\\\\').replace('"','\\"')+'"' for s in args),encoding='utf-8')
    sp.run([*java,'@'+path(argfile)],env=env,check=True)
    return classes, version


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for key in ('libraries','minecolonies','javac','scratch'):
        parser.add_argument(key, type=Path)
    parser.add_argument('--wrench-sdk', type=Path, required=True, help='path to the pinned Wrench Pickup API v1 SDK (compile only)')
    a = parser.parse_args()
    libraries, minecolonies, javac, scratch = (p.resolve(strict=True) for p in (a.libraries,a.minecolonies,a.javac,a.scratch))
    wrench_sdk = a.wrench_sdk.resolve(strict=True)
    if digest(wrench_sdk) != WRENCH_SDK_SHA: parser.error(f'Wrench SDK byte mismatch: {wrench_sdk}')
    cp = []
    for line in (ROOT / 'build-deps.sha256').read_text(encoding='ascii').splitlines():
        sha, name = line.split('  ',1)
        jar = libraries / name
        if digest(jar) != sha: parser.error(f'dependency mismatch: {jar}')
        cp.append(jar)
    if digest(minecolonies) != MC_SHA: parser.error(f'MineColonies byte mismatch: {minecolonies}')
    cp.extend((minecolonies, wrench_sdk))
    mod, = tomllib.loads((RES/'META-INF/neoforge.mods.toml').read_text(encoding='utf-8'))['mods']
    if mod['modId']!='tsucolonyzone' or not re.fullmatch(r'\d+\.\d+\.\d+(?:-[a-z0-9][a-z0-9.-]*)?',mod['version']):
        parser.error('unexpected mod identity')
    target = scratch / f"tsucolonyzone-{mod['version']}.jar"
    if target.exists() or target.is_symlink(): parser.error(f'won’t overwrite {target}')
    work = Path(tempfile.mkdtemp(prefix='build-',dir=scratch))
    classes, compiler = compile_sources(javac, work, cp, SRC.rglob('*.java'))
    entries = {'LICENSE': ROOT / 'LICENSE'}
    for folder in (classes, RES):
        for file in folder.rglob('*'):
            if file.is_file():
                name = file.relative_to(folder).as_posix()
                if name in entries: raise ValueError(f'duplicate JAR entry: {name}')
                entries[name] = file
    with ZipFile(target,'x') as out:
        for name, file in sorted(entries.items()):
            entry = ZipInfo(name, (2026,1,1,0,0,0))
            entry.create_system = 3
            out.writestr(entry, file.read_bytes())
    print(f'{compiler}: candidate {target}')


if __name__ == '__main__':
    main()
