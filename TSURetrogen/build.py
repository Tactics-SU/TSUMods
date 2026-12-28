"""Build and test against an existing stock NeoForge 21.1.262 server classpath."""
from pathlib import Path
import argparse, os, re, subprocess, tempfile, tomllib, zipfile
root = Path(__file__).resolve().parent
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('jdk25', type=Path)
parser.add_argument('libraries', type=Path)
parser.add_argument('--mods', type=Path, help='server mod directory if separate from libraries')
parser.add_argument('--output-dir', type=Path, default=root / 'build', help='local artifact directory (use a private directory for QA)')
args = parser.parse_args()
jdk, libs = (p.resolve(strict=True) for p in (args.jdk25, args.libraries))
neo = libs / 'net/neoforged/neoforge/21.1.262'
def one(base, pattern):
    values = list(base.glob(pattern))
    if len(values) != 1: raise ValueError((base,pattern,values))
    return values[0]
first = [one(neo, '*-server.jar'), one(libs, 'net/minecraft/server/1.21.1-*/*-srg.jar'), one(neo, '*-universal.jar')]
cp = first + [one(args.mods or libs.parent/'mods','NuclearCraft-1.21.1-1.3.6.jar')] + [p for p in sorted(libs.rglob('*.jar')) if '/net/neoforged/neoforge/' not in p.as_posix() and '/net/minecraft/server/' not in p.as_posix()]
mods = tomllib.loads((root/'src/main/resources/META-INF/neoforge.mods.toml').read_text())['mods']
version, = (m['version'] for m in mods if m['modId'] == 'tsuretrogen')
if not re.fullmatch(r'\d+\.\d+\.\d+(?:-[A-Za-z0-9.]+)?', version): raise ValueError('Invalid build version')
out = args.output_dir.resolve() / f'tsuretrogen-{version}.jar'; out.parent.mkdir(parents=True, exist_ok=True)
with tempfile.TemporaryDirectory() as tmp:
    classes=Path(tmp)/'main'; tests=Path(tmp)/'tests'; classes.mkdir(); tests.mkdir()
    javac=[jdk/'bin/javac',f'-J-Djava.io.tmpdir={tmp}','--release','25','-encoding','UTF-8','-proc:none']
    def classpath(paths): return os.pathsep.join(map(str,paths))
    subprocess.run([*javac,'-cp',classpath(cp),'-d',classes,*sorted((root/'src/main/java').rglob('*.java'))],check=True)
    checks=['GuardLedgerTest','PreviewOptionsTest','LazyStoreTest','DebugLogTest','RestartMarkerTest','LazyExclusionsTest','RetrogenApiTest']
    subprocess.run([*javac,'-cp',classpath([classes,*cp]),'-d',tests,*(root/'test'/(n+'.java') for n in checks),
                    root/'examples/RestoreOnServerAction.java'],check=True)
    for n in checks:
        subprocess.run([jdk/'bin/java','-ea',f'-Djava.io.tmpdir={tmp}','-cp',classpath([tests,classes,*cp]),'su.tactics.retrogen.'+n],cwd=tmp,check=True)
    # Publish only a complete, tested jar; never package the unit tests.
    with tempfile.TemporaryDirectory(dir=out.parent) as staging:
        jar=Path(staging)/'candidate.tmp'
        with zipfile.ZipFile(jar,'w') as z:
            for base in [classes,root/'src/main/resources']:
                for file in sorted(base.rglob('*')):
                    if file.is_file(): z.writestr(zipfile.ZipInfo(file.relative_to(base).as_posix()),file.read_bytes(),compress_type=zipfile.ZIP_DEFLATED)
            z.writestr(zipfile.ZipInfo('LICENSE'),(root/'LICENSE').read_bytes())
        # Versioned releases are immutable. An identical rerun is harmless;
        # never replace an earlier artifact (including on concurrent builds).
        try: os.link(jar, out)
        except FileExistsError:
            if jar.read_bytes() != out.read_bytes(): raise RuntimeError(f'refusing to replace {out}')
print(out)
