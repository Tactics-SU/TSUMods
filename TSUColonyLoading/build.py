"""Offline build. Pass an empty output directory outside the sources."""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess as sp
import tomllib
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

ROOT = Path(__file__).resolve().parent
PINS = ROOT / 'classpath.sha256'


def digest(path):
    with path.open('rb') as f:
        return hashlib.file_digest(f, 'sha256').hexdigest()


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('out', type=Path)
    for name in ('libraries', 'mods', 'bin'):
        ap.add_argument('--' + name, type=Path, required=True)
    a = ap.parse_args()
    out = a.out.resolve(strict=True)
    if any(out.iterdir()) or out.is_relative_to(ROOT):
        ap.error('Use an empty output directory outside the project')
    a.bin = a.bin.resolve(strict=True)
    a.libraries = a.libraries.resolve(strict=True)
    a.mods = a.mods.resolve(strict=True)
    win = (a.bin / 'javac.exe').is_file()
    def path(p):
        return sp.check_output(['wslpath', '-m', p], text=True).strip() if win else str(p)
    tmp = path(out)
    env = {k:v for k,v in os.environ.items() if k not in ('JDK_JAVA_OPTIONS','JAVA_TOOL_OPTIONS','_JAVA_OPTIONS','JDK_JAVAC_OPTIONS','CLASSPATH')}
    env.update(TEMP=tmp,TMP=tmp,TMPDIR=str(out))
    def run(cmd, *args, **kwargs):
        opts = ['-XX:-UsePerfData','-Djava.io.tmpdir='+tmp,'-Duser.home='+tmp]
        if cmd == 'javac':
            opts = ['-J'+arg for arg in opts]
        return sp.run([a.bin / (cmd + ('.exe' if win else '')), *opts, *args], env=env, check=True, text=True, **kwargs)
    version = run('javac','-version',stdout=sp.PIPE).stdout.strip()
    if not version.startswith(('javac 25.', 'javac 25+')) and version != 'javac 25':
        ap.error('Expected JDK 25, got '+version)
    cp = []
    for line in PINS.read_text().splitlines():
        pin, rel = line.split('  ')
        jar = (a.libraries if '/' in rel else a.mods) / rel
        if digest(jar) != pin:
            ap.error('Unexpected contents: '+str(jar))
        cp.append(path(jar))
    classes = out / 'classes'
    tests = out / 'tests'
    classes.mkdir()
    tests.mkdir()
    def compile_dir(src,dest,classpath):
        args = ['-proc:none','--release','25','-encoding','UTF-8','-d',path(dest),'-cp',(';' if win else ':').join(classpath)]
        args += [path(p) for p in sorted((ROOT/src).rglob('*.java'))]
        argfile = out / (dest.name+'.args')
        argfile.write_text(''.join('"'+arg+'"\n' for arg in args),encoding='utf8')
        run('javac','@'+path(argfile))
    compile_dir('src/main/java', classes, cp)
    compile_dir('src/test/java', tests, [path(classes), *cp])
    run('java','-ea','-cp',(';' if win else ':').join([path(tests),path(classes)]),'su.tactics.colonyloading.PolicyTest')
    meta = tomllib.loads((ROOT/'src/main/resources/META-INF/neoforge.mods.toml').read_text())['mods'][0]
    jar = out / f"{meta['modId']}-{meta['version']}.jar"
    with ZipFile(jar,'x') as z:
        z.writestr(ZipInfo('LICENSE'), (ROOT/'LICENSE').read_bytes())
        for folder in (classes, ROOT/'src/main/resources'):
            for f in sorted(folder.rglob('*')):
                if f.is_file():
                    z.writestr(ZipInfo(f.relative_to(folder).as_posix()),f.read_bytes(),compress_type=ZIP_DEFLATED)
    with ZipFile(jar) as z:
        manifest = tomllib.loads(z.read('META-INF/neoforge.mods.toml').decode())
    deps = [d for d in manifest['dependencies']['tsucolonyloading'] if d['modId'] == 'minecolonies']
    if len(deps) != 1 or 'versionRange' in deps[0] or any(
        deps[0].get(k) != v for k, v in {'type': 'required', 'side': 'BOTH', 'ordering': 'AFTER'}.items()
    ):
        ap.error('Expected required MineColonies on BOTH sides, AFTER, without a version range')
    print(version, digest(jar), jar)


if __name__ == '__main__':
    main()
