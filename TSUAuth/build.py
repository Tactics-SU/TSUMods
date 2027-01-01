"""Compile against local, named NeoForge 21.1.249 / Minecraft 1.21.1 libraries using JDK 25.
Usage: build.py /path/to/jdk25 [/path/to/server/libraries] /prism/libraries
No launch, account, game config, or private keys are included in the archive.
"""
from pathlib import Path
import os,subprocess,sys,tempfile,zipfile
jdk,*servers,client=map(Path,sys.argv[1:]);root=Path(__file__).resolve().parent
if len(servers)>1: raise SystemExit(__doc__)
server=servers[0] if servers else client
pinned=lambda base,artifact:list(base.glob(artifact))
first=pinned(client,'net/neoforged/neoforge/21.1.249/*-client.jar')+pinned(client,'net/minecraft/client/1.21.1-*/*-srg.jar')+pinned(server,'net/neoforged/neoforge/21.1.249/*-universal.jar')
if servers:
 first=pinned(server,'net/neoforged/neoforge/21.1.249/*-server.jar')+pinned(server,'net/minecraft/server/1.21.1-*/*-srg.jar')+first
assert len(first)==(5 if servers else 3)
deps = ('net/neoforged/bus/8.0.5','net/neoforged/fancymodloader/loader/4.0.44','net/neoforged/mergetool','net/fabricmc/sponge-mixin/0.15.2+mixin.0.8.7','com/mojang','com/google','org/apache','org/slf4j','io/netty','it/unimi','org/joml','org/jetbrains','org/ow2')
cp=first+sorted(server.rglob('*.jar')) if servers else first+[p for d in deps for p in sorted((client/d).rglob('*.jar'))]
assert (jdk/'bin/javac').is_file();out=root/'build/tsuauth-0.3.0.jar';out.parent.mkdir(exist_ok=True)
with tempfile.TemporaryDirectory() as tmp:
 classes=Path(tmp);subprocess.run([jdk/'bin/javac','--release','25','-encoding','UTF-8','-proc:none','-d',classes,'-cp',os.pathsep.join(map(str,cp)),*sorted((root/'src/main/java').rglob('*.java'))],check=True)
 with zipfile.ZipFile(out,'w',compression=zipfile.ZIP_DEFLATED) as z:
  z.writestr(zipfile.ZipInfo('LICENSE',date_time=(2020,1,1,0,0,0)),(root/'LICENSE').read_bytes(),compress_type=zipfile.ZIP_DEFLATED)
  for d in (classes,root/'src/main/resources'):
   for file in sorted(d.rglob('*')):
    if file.is_file():z.writestr(zipfile.ZipInfo(str(file.relative_to(d)),date_time=(2020,1,1,0,0,0)),file.read_bytes(),compress_type=zipfile.ZIP_DEFLATED)
print(out)
