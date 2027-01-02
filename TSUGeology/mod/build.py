"""Offline JDK 25 build from the TSUMods checkout; see BUILD.md."""
import argparse
import hashlib
import os
from pathlib import Path
import runpy
import shutil
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
MODS = ROOT.parent


def pinned(path, digest):
    if hashlib.sha256(path.read_bytes()).hexdigest() != digest:
        raise ValueError(f'Unexpected build input: {path}')
    return path


def build(work, libs, api):
    mb = pinned(MODS/'TSUMultiblocks/build/tsumultiblocks-0.7.0.jar',
                '56b544aab1beb5f34ba79b2c80f1efc71e1b41519754d7690d5a447c73bf5cd6')
    creative = pinned(MODS/'TSUCreative/build/tsucreative-0.1.0.jar',
                      'bc1646a2c87717724cb8245d154b565dc92e6b5bfa951dd073f5054e0e393533')
    jade = pinned(api/'Jade-1.21.1-NeoForge-15.10.6.jar',
                  '276f1f65a20d04f536989c4f311949d770b52c440c23c2b904a08860f3c93810')
    neo = libs/'net/neoforged/neoforge/21.1.269'
    cp = [neo/f'neoforge-21.1.269-{part}.jar' for part in ('client','universal')]
    cp += [libs/'net/minecraft/client/1.21.1-20240808.144430/client-1.21.1-20240808.144430-srg.jar',
           libs/'org/lwjgl/lwjgl-glfw/3.3.3/lwjgl-glfw-3.3.3.jar', mb]
    for path in cp:
        if not path.is_file():
            raise FileNotFoundError(path)
    for folder in ('net/fabricmc/sponge-mixin','net/jodah/typetools/0.6.3','net/neoforged/mergetool/2.0.0','net/neoforged/bus',
                   'net/neoforged/fancymodloader/loader/4.0.46','cpw/mods','commons-io','com/mojang',
                   'org/apache/logging','org/slf4j','com/google','io/netty','it/unimi','org/joml',
                   'org/jetbrains','org/ow2','org/apache/commons'):
        cp.extend(sorted((libs/folder).rglob('*.jar'),reverse=True))
    out,tests,consumer = (work/p for p in ('classes','tests','consumer'))
    for target in (out,tests,consumer):
        target.mkdir()

    def compile_to(target, files, *extra):
        subprocess.run(['javac','-proc:none','--release','25','-encoding','UTF-8','-d',target,
                        '-cp',os.pathsep.join(map(str,[*extra,*cp])),*sorted(files)], check=True)

    def test(name, *extra, options=()):
        subprocess.run(['java','-Dlog4j2.loggerContextFactory=org.apache.logging.log4j.simple.SimpleLoggerContextFactory',
                        *options,'-cp',os.pathsep.join(map(str,[*extra,*cp])),name],check=True)

    plugin = Path('mod/StationJade.java')
    compile_to(out, [*Path('core').glob('*.java'),*(p for p in Path('mod').rglob('*.java') if p!=plugin)])
    compile_to(out,[plugin],out,jade)
    (out/'profiles/playable').mkdir(parents=True)
    shutil.copyfile('profiles/exploration.properties',out/'profiles/playable/exploration.properties')
    runpy.run_path(str(MODS/'TSUCreative/jarjar.py'))['embed'](out,creative)
    jar = work/'tsugeology-0.22.0-alpha.2.jar'
    subprocess.run(['jar','--create','--date=2026-12-27T00:00:00Z','--file',jar,'-C',out,'tsu',
                    '-C',out,'META-INF/jarjar','-C',out,'profiles/playable/exploration.properties',
                    '-C','mod/resources','.','LICENSE','profiles/playable'],check=True)
    with zipfile.ZipFile(jar) as archive:
        if archive.testzip() or any(archive.read(k)[6:8]!=b'\0E' for k in archive.namelist() if k.endswith('.class')):
            raise ValueError('bad archive or bytecode')
    compile_to(tests,Path('tests/mod').glob('*.java'),jar)
    for check in ('DeepChecks','MapChecks','FieldChecks','PitChecks','SweepChecks','DebugChecks'):
        test('tsu.geology.mod.'+check,tests,jar)
    trace=subprocess.run(['java','-Dlog4j2.loggerContextFactory=org.apache.logging.log4j.simple.SimpleLoggerContextFactory',
                          '-Dorg.apache.logging.log4j.simplelog.level=info','-cp',os.pathsep.join(map(str,[tests,jar,*cp])),
                          'tsu.geology.mod.TraceChecks'],stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,check=True)
    if 'must_not_log' in trace.stdout or not all(s in trace.stdout for s in ('GEO_QUARRY enabled','GEO_FIELD enabled','update added=47 changed=0','page=1/2','MAG=112/47 EM=0/0 GR=0/0')):
        raise RuntimeError(trace.stdout)
    print('TraceChecks PASS')
    test('tsu.geology.mod.DebugChecks',tests,jar,options=('-Dtsugeology.qaPlayer=ExampleOperator',))
    compile_to(consumer,Path('tests/consumer').glob('*.java'),jar)
    test('consumer.ExcavationClient',consumer,jar)
    dest=ROOT/'build'/jar.name
    dest.parent.mkdir(exist_ok=True)
    shutil.copyfile(jar,dest)
    print(dest,hashlib.sha256(dest.read_bytes()).hexdigest())


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('libraries',type=Path)
    parser.add_argument('--mods',required=True,type=Path)
    args=parser.parse_args()
    libs, api=args.libraries.resolve(strict=True),args.mods.resolve(strict=True)
    os.chdir(ROOT)
    with tempfile.TemporaryDirectory() as tmp:
        build(Path(tmp),libs,api)
