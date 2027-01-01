"""Offline named NeoForge build: python3 build.py LIBRARIES JAVAC REGISTERED_WORK_DIR"""
from pathlib import Path
import hashlib
import os
import subprocess
import sys
import tempfile
import tomllib
import zipfile

root = Path(__file__).resolve().parent
libs, javac, scratch = (Path(arg).resolve(strict=True) for arg in sys.argv[1:])
version = '0.3.0'
if subprocess.check_output([javac,'-J-XX:-UsePerfData','-version'],text=True).split()[1].split('.')[0] != '25':
    raise SystemExit('Expected JDK 25')
resources = root / 'src/main/resources'
with (resources / 'META-INF/neoforge.mods.toml').open('rb') as metadata:
    if tomllib.load(metadata)['mods'][0]['version'] != version:
        raise SystemExit('Candidate metadata and output version differ')

def sha(file):
    with file.open('rb') as f:
        return hashlib.file_digest(f, 'sha256').hexdigest()

def checked(file, expected):
    if sha(file) != expected:
        raise SystemExit(f'Unexpected SHA-256: {file}')
    return file

neo = libs / 'net/neoforged/neoforge/21.1.262'
first = [
    checked(neo / 'neoforge-21.1.262-server.jar', 'f57ce3018e21459d24b50508e8c1b4fd5c16324ec1dc5f316c192aa0130e7fe0'),
    checked(libs / 'net/minecraft/server/1.21.1-20240808.144430/server-1.21.1-20240808.144430-srg.jar', '26ca9c40d7e1681190b428583c38816852218e78df3f8bdb60a59a78503aec71'),
    checked(neo / 'neoforge-21.1.262-universal.jar', '4070305f97a08409d9b4e714f619f0ec2d97d29c9939ef43a89d927259942f98'),
]
mods = libs.parent / 'mods'
if not mods.is_dir():
    mods = libs.parent / 'server/mods'
colonies = checked(mods / 'minecolonies-1.1.1420-1.21.1.jar',
                  '7afee521fbe6787eda14647542e926210eb528a3da79b4729aca08507d92cc9e')
cp = first + [p for p in sorted(libs.rglob('*.jar')) if not p.relative_to(libs).as_posix().startswith(
    ('net/neoforged/neoforge/', 'net/minecraft/server/'))]
win = javac.suffix.lower() == '.exe'

def path(p):
    return subprocess.check_output(['wslpath', '-m', str(p)], text=True).strip() if win else str(p)

def quoted(value):
    return '"' + value.replace('\\', '\\\\').replace('"', '\\"') + '"'

out = root / 'build' / f'tsurails-{version}.jar'
out.parent.mkdir(exist_ok=True)
with tempfile.TemporaryDirectory(dir=scratch) as work:
    tmp = Path(work)
    classes = tmp / 'classes'
    classes.mkdir()
    libpath = path(libs)
    cpstr = (';' if win else os.pathsep).join([*(libpath + '/' + p.relative_to(libs).as_posix() for p in cp), path(colonies)])
    args = tmp / 'compile.args'
    args.write_text('\n'.join(map(quoted, ['--release', '25', '-proc:none', '-encoding', 'UTF-8', '-d', path(classes), '-cp', cpstr,
                              *map(path, sorted((root / 'src/main/java').rglob('*.java')))])), encoding='utf-8')
    env = dict(os.environ, TMP=path(tmp), TEMP=path(tmp), TMPDIR=str(tmp))
    subprocess.run([javac, '-J-XX:-UsePerfData', '-J-Djava.io.tmpdir=' + path(tmp), '@' + path(args)], env=env, check=True)
    jar = tmp / out.name
    with zipfile.ZipFile(jar, 'w') as archive:
        archive.writestr(zipfile.ZipInfo('LICENSE', (2020,1,1,0,0,0)), (root/'LICENSE').read_bytes())
        for folder in (classes, resources):
            for p in sorted(folder.rglob('*')):
                if p.is_file():
                    entry = zipfile.ZipInfo(p.relative_to(folder).as_posix(), (2020, 1, 1, 0, 0, 0))
                    archive.writestr(entry, p.read_bytes(), compress_type=zipfile.ZIP_DEFLATED)
    with zipfile.ZipFile(jar) as archive:
        if any(archive.read(k)[6:8] != b'\x00E' for k in archive.namelist() if k.endswith('.class')):
            raise SystemExit('Expected major 69')
    if not out.exists():
        with out.open('xb') as f:
            f.write(jar.read_bytes())
    elif sha(out) != sha(jar):
        raise SystemExit('Different existing JAR; build in a clean source tree')
print(out, sha(out))
