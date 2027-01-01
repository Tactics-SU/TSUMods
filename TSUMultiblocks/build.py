"""Offline build against the explicitly supplied Prism 1.21.1 library tree."""
from pathlib import Path
import subprocess,sys,os
root=Path(__file__).resolve().parent
os.chdir(root)
libs=Path(sys.argv[1]).resolve(strict=True)
neo=libs/'net/neoforged/neoforge/21.1.269'
cp=[neo/f'neoforge-21.1.269-{part}.jar' for part in ('client','universal')]
cp.append(libs/'net/minecraft/client/1.21.1-20240808.144430/client-1.21.1-20240808.144430-srg.jar')
for j in cp: assert j.is_file(),j
cp.append(libs/'org/lwjgl/lwjgl-glfw/3.3.3/lwjgl-glfw-3.3.3.jar')
for path in ('net/jodah/typetools/0.6.3','net/neoforged/mergetool/2.0.0','net/neoforged/bus','net/neoforged/fancymodloader/loader/4.0.46','cpw/mods','commons-io','com/mojang','org/apache/logging','org/slf4j','com/google','io/netty','it/unimi','org/joml','org/jetbrains','org/ow2','org/apache/commons'):
    cp.extend(sorted((libs/path).rglob('*.jar'),reverse=True))
import tempfile, shutil
scratch=tempfile.TemporaryDirectory(dir=os.getenv('TASK_WORK_LINUX'))
work=Path(scratch.name)
out=work/'classes';out.mkdir()


cp=os.pathsep.join(map(str,cp))
# Only the two discovery plugins compile against the optional APIs. Never package their JARs.
import hashlib
mods=Path(sys.argv[sys.argv.index('--mods')+1])
optional=[]
for name,digest in [('emi-1.1.24+1.21.1+neoforge.jar','b68691f94f0727fc517cac2ab55bd6658d1179cc8cc715fe610b60c37469bc4c'),('Jade-1.21.1-NeoForge-15.10.6.jar','276f1f65a20d04f536989c4f311949d770b52c440c23c2b904a08860f3c93810')]:
    p=mods/name
    if hashlib.sha256(p.read_bytes()).hexdigest()!=digest:raise ValueError(name)
    optional.append(str(p.resolve()))


import zipfile
dest=root/'build'
dest.mkdir(exist_ok=True)
def compile_to(folder, sources, extra=()):
    subprocess.run(['javac','-proc:none','--release','25','-encoding','UTF-8','-d',folder,'-cp',os.pathsep.join([cp,*map(str,extra)]),*sources],check=True)
def pack(name,folder,resources):
    target=work/(name+'-0.7.0.jar')
    with zipfile.ZipFile(target,'w') as z:
        for base in (folder,Path(resources),root):
            for p in (sorted(base.rglob('*')) if base!=root else [root/'LICENSE']):
                if p.is_file():
                    data=p.read_bytes()
                    if p.suffix=='.class': assert data[6:8]==bytes([0,69])
                    z.writestr(zipfile.ZipInfo(p.relative_to(base).as_posix()),data,zipfile.ZIP_DEFLATED)
    with zipfile.ZipFile(target) as z: assert z.testzip() is None
    return target
compile_to(out,Path('src').rglob('*.java'))
compile_to(out,Path('plugins').glob('*.java'),[out,*optional])
jar=pack('tsumultiblocks',out,'resources')
compile_to(work/'example',Path('example/src').glob('*.java'),[jar])
demo=pack('mbexample',work/'example','example/resources')
compile_to(work/'tests',Path('tests').glob('*.java'),[jar,demo,optional[0]])
subprocess.run(['java','-Xverify:all','-cp',work/'tests','su.tactics.multiblocks.tests.JadeDiscoveryChecks',
                jar,optional[1],*cp.split(os.pathsep)],cwd=work,check=True)
subprocess.run(['java','-Dlog4j2.loggerContextFactory=org.apache.logging.log4j.simple.SimpleLoggerContextFactory','-ea','-cp',os.pathsep.join(map(str,[work/'tests',jar,demo,optional[0],cp])),'su.tactics.multiblocks.api.Checks'],cwd=work,check=True)
for path in (jar,demo):
    target=dest/path.name
    shutil.copyfile(path,target)
    print(target,hashlib.sha256(target.read_bytes()).hexdigest())
scratch.cleanup()
