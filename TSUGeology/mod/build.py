"""Offline build against the explicitly supplied Prism 1.21.1 library tree."""
from pathlib import Path
import subprocess,sys,os
root=Path(__file__).resolve().parents[1]
os.chdir(root)
libs=Path(sys.argv[1]).resolve(strict=True)
neo=libs/'net/neoforged/neoforge/21.1.269'
cp=[neo/f'neoforge-21.1.269-{part}.jar' for part in ('client','universal')]
cp.append(libs/'net/minecraft/client/1.21.1-20240808.144430/client-1.21.1-20240808.144430-srg.jar')
for j in cp: assert j.is_file(),j
cp.append(libs/'org/lwjgl/lwjgl-glfw/3.3.3/lwjgl-glfw-3.3.3.jar')
for path in ('net/neoforged/mergetool/2.0.0','net/neoforged/bus','net/neoforged/fancymodloader/loader/4.0.46','cpw/mods','commons-io','com/mojang','org/apache/logging','org/slf4j','com/google','io/netty','it/unimi','org/joml','org/jetbrains','org/ow2','org/apache/commons'):
    cp.extend(sorted((libs/path).rglob('*.jar'),reverse=True))
out=Path('build/mod-classes-080');out.mkdir(exist_ok=True,parents=True)
cp=os.pathsep.join(map(str,cp))
subprocess.run(['javac','-proc:none','--release','25','-encoding','UTF-8','-cp',cp,'-d',out,*Path('core').glob('*.java'),*Path('mod').rglob('*.java')],check=True)
tests=Path('build/test-map-080');tests.mkdir(exist_ok=True)
cp=str(out)+os.pathsep+cp
subprocess.run(['javac','-proc:none','--release','25','-cp',cp,'-d',tests,'tests/mod/MapChecks.java'],check=True)
subprocess.run(['java','-Dlog4j2.loggerContextFactory=org.apache.logging.log4j.simple.SimpleLoggerContextFactory','-cp',str(tests)+os.pathsep+cp,'tsu.geology.mod.MapChecks'],check=True)
subprocess.run(['jar','--create','--date=2026-12-27T00:00:00Z','--file','build/tsugeology-0.8.0.jar','-C',out,'tsu','-C','mod/resources','.','LICENSE','profiles/playable'],check=True)
