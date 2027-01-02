"""Offline checks for a locally built Zone JAR; no server or Minecraft bootstrap."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import tomllib
from zipfile import ZipFile

root = Path(__file__).resolve().parent
tools = root.parent / 'tools'
sys.path.insert(0, str(tools))
from neo262 import compile_java, verified
from build import MC_SHA, CREATIVE_SHA, digest

parser = argparse.ArgumentParser(description=__doc__)
for name in ('libraries', 'minecolonies', 'mod'):
    parser.add_argument(name, type=Path)
args = parser.parse_args()
if digest(args.minecolonies) != MC_SHA:
    parser.error('Check MineColonies hash')
with ZipFile(args.mod) as jar:
    assert jar.testzip() is None
    for name in jar.namelist():
        if name.endswith('.class'):
            data = jar.read(name)
            assert data[6:8] == (69).to_bytes(2)
            assert b'net/minecraft/world/item/CreativeModeTab' not in data, 'Only TSUCreative owns the tab'
            assert b'su/tactics/tsuwrench' not in data and b'su.tactics.tsuwrench' not in data
    config = tomllib.loads(jar.read('META-INF/neoforge.mods.toml').decode())
    assert config['modproperties']['tsucolonyzone']['tsucreative'] == ['other:marker', 'other:sign']
    nested, = json.loads(jar.read('META-INF/jarjar/metadata.json'))['jars']
    assert nested['identifier'] == {'group': 'su.tactics', 'artifact': 'tsucreative'}
    assert nested['version']['range'] == '[0.1.0,)'
    assert hashlib.sha256(jar.read(nested['path'])).hexdigest() == CREATIVE_SHA
    tag = json.loads(jar.read('data/tsuwrench/tags/block/pickup_simple.json'))
    assert tag['values'] == ['tsucolonyzone:marker']
    for block in ('marker', 'sign', 'wall_sign'):
        table = json.loads(jar.read(f'data/tsucolonyzone/loot_table/blocks/{block}.json'))
        pool, = table['pools']
        entry, = pool['entries']
        assert pool['rolls'] == 1 and entry['name'] == 'tsucolonyzone:' + ('marker' if block == 'marker' else 'sign')
print('JarJar, creative items, marker tag and loot tables PASS')
libs = verified(args.libraries, tools / 'neoforge-21.1.262.sha256')
cp = [args.mod.resolve(), args.minecolonies.resolve(), *libs]
with tempfile.TemporaryDirectory(dir=args.mod.resolve().parent) as tmp:
    tests = Path(tmp) / 'tests'
    compile_java([root / 'test'], tests, cp)
    for name in ('RouteResetCheck', 'DependencyCheck'):
        subprocess.run(['java', '-ea', '-cp', os.pathsep.join(map(str, [tests, *cp])),
                        'su.tactics.tsucolonyzone.' + name], cwd=tmp, check=True)
