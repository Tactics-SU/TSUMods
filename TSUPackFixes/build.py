"""Build with Python 3.11+ and JDK 25. No prior mod build required."""
import argparse, hashlib, json, os, subprocess, tempfile, tomllib, zipfile
from pathlib import Path

root = Path(__file__).resolve().parent
src = root/'src/main'
parser = argparse.ArgumentParser()
parser.add_argument('libraries', type=Path)
parser.add_argument('mods', type=Path)
parser.add_argument('scratch', type=Path)
parser.add_argument('--test', action='store_true')
a = parser.parse_args()
if not __debug__:
    raise SystemExit('Do not disable assertions')

def sha(data): return hashlib.sha256(data).hexdigest()
def cp(paths): return os.pathsep.join(map(str, paths))

def dependencies(tmp):
    pins = dict(line.split()[::-1] for line in (root/'deps.sha256').read_text().splitlines())
    found = {}
    for folder in (a.libraries, a.mods):
        for p in folder.resolve().rglob('*.jar'):
            if p.name in pins and sha(p.read_bytes()) == pins[p.name]:
                found[p.name] = p
    if missing := pins.keys() - found.keys():
        raise ValueError(f'Missing or changed: {sorted(missing)}')
    extras = tmp/'extras.jar'
    with zipfile.ZipFile(found['neoforge-21.1.262-universal.jar']) as z:
        extras.write_bytes(z.read('META-INF/jarjar/mixinextras-neoforge-0.5.5.jar'))
    registrate = tmp/'registrate.jar'
    with zipfile.ZipFile(found['create-1.21.1-6.0.10.jar']) as z:
        registrate.write_bytes(z.read('META-INF/jarjar/Registrate-MC1.21-1.3.0+67.jar'))
    return [found[n] for n in pins] + [extras,registrate]

def build(tmp):
    libs = dependencies(tmp)
    opts = ['-XX:-UsePerfData', '-Djava.io.tmpdir='+str(tmp), '-Duser.home='+str(tmp)]
    def compile_tree(folder, out, paths):
        subprocess.run(['javac', *['-J'+s for s in opts], '--release','25','-proc:none','-implicit:none',
                        '-encoding','UTF-8','-g:source,lines','-cp',cp(paths),'-d',out,
                        *sorted(folder.rglob('*.java'))], cwd=tmp, check=True)
    classes = tmp/'classes'
    compile_tree(src/'java', classes, libs)
    entries = {'META-INF/MANIFEST.MF':b'Manifest-Version: 1.0\r\n\r\n'}
    for folder in (src/'resources', classes):
        for p in folder.rglob('*'):
            if p.is_file():
                name = p.relative_to(folder).as_posix()
                assert name not in entries
                entries[name] = p.read_bytes()
    for name in ('LICENSE','LICENSE-MIT'):
        entries[name] = (root/name).read_bytes()
    meta = tomllib.loads(entries['META-INF/neoforge.mods.toml'].decode())
    assert meta['license']=='LicenseRef-MITNC-1.0'
    assert entries['META-INF/tsu/nc-dismantle-owner']==b'v1:tsuwrench\n'
    assert all(v[6:8]==b'\x00E' for k,v in entries.items() if k.endswith('.class'))
    jar = tmp/f"tsufixes-{meta['mods'][0]['version']}.jar"
    with zipfile.ZipFile(jar,'x') as z:
        for k,v in sorted(entries.items()):
            info = zipfile.ZipInfo(k)
            info.create_system = 3
            z.writestr(info,v,compress_type=zipfile.ZIP_DEFLATED)
    if a.test:
        tests = tmp/'tests'
        compile_tree(root/'test', tests, [jar,*libs])
        services = tests/'META-INF/services'
        services.mkdir(parents=True)
        for iface, impl in [('IMixinService','Service'),('IGlobalPropertyService','Properties')]:
            (services/('org.spongepowered.asm.service.'+iface)).write_text('su.tactics.tsufixes.nc.MixinSmoke$'+impl+'\n')
        agent = tmp/'fixture.jar'
        with zipfile.ZipFile(agent,'x') as z:
            z.writestr('META-INF/MANIFEST.MF','Manifest-Version: 1.0\r\nPremain-Class: su.tactics.tsufixes.nc.FixtureAccess\r\n\r\n')
            for file in tests.rglob('FixtureAccess*.class'):
                z.write(file,file.relative_to(tests).as_posix())
        log = tmp/'log4j2.xml'
        log.write_text('<Configuration status="OFF"><Appenders/><Loggers><Root level="off"/></Loggers></Configuration>')
        opts.append('-Dlog4j2.configurationFile='+str(log))
        def run(main,*args,flags=(),omit=()):
            paths = [tests,jar,*(p for p in libs if not p.name.startswith(omit))]
            subprocess.run(['java',*opts,'-ea',*flags,'-cp',cp(paths),'su.tactics.tsufixes.nc.'+main,*args],cwd=tmp,check=True)
        exmi = tmp/'exmi.jar'
        with zipfile.ZipFile(next(p for p in libs if p.name.startswith('extra-mod-integrations-'))) as z:
            exmi.write_bytes(z.read(next(n for n in z.namelist() if 'pneumaticcraft-neoforge-' in n)))
        pnc = next(p for p in libs if p.name.startswith('pneumaticcraft-'))
        deps = {d['modId']:d for d in meta['dependencies']['tsufixes']}
        ranges = {name:d['versionRange'] for name,d in deps.items()}
        configs = {d['config']:d.get('requiredMods', []) for d in meta['mixins']}
        nc = ['nuclearcraft','nuclear_radiation']
        assert configs['tsufixes.nc.mixins.json'] == nc
        assert all(deps[k]['type']=='optional' and deps[k]['side']=='BOTH' for k in nc)
        assert ranges['nuclear_radiation']=='[1.0.22,)' and deps['ifcursefix']['type']=='incompatible'
        assert {k for k,d in deps.items() if d['type']=='required'}=={'minecraft','neoforge'}
        smoke = json.loads(entries['tsufixes.mixins.json'])
        assert 'copycats.CopycatsEmiMixin' in smoke['client']
        smoke.pop('plugin')
        smoke.update(mixins=[], client=['copycats.CopycatsEmiMixin'])
        (tests/'copycats-smoke.json').write_text(json.dumps(smoke))
        copycats = next(p for p in libs if p.name.startswith('copycats-'))
        emi = next(p for p in libs if p.name.startswith('emi-'))
        subprocess.run(['java',*opts,'-ea','-cp',cp([tests,jar,*libs]),'su.tactics.tsufixes.mixin.OpenDepsGateCheck',
                        exmi,pnc,ranges['nuclearcraft'],ranges['neoforge'],copycats,emi],cwd=tmp,check=True)
        no_nc = ('NuclearCraft-', 'NuclearRadiation-')
        for side in ('CLIENT','SERVER'):
            run('CopycatsSmoke',side,omit=no_nc)
            run('CopycatsSmoke',side,'absent',omit=no_nc+('copycats-', 'emi-', 'create-', 'registrate.'))
        run('StaticChecks',flags=['-javaagent:'+str(agent)])
        for mode in ('client','server','absent'):
            run('MalumCheck',mode,omit=('malum-','lodestone-') if mode=='absent' else ())
        for side in ('CLIENT','SERVER'):
            run('MixinSmoke',*(['server'] if side=='SERVER' else []))
            run('MedallionSmoke',side)
            run('MedallionSmoke',side,'absent',omit=('reliquary-',))
    dest = root/'build'/jar.name
    dest.parent.mkdir(exist_ok=True)
    if not dest.exists():
        with dest.open('xb') as f: f.write(jar.read_bytes())
    assert dest.read_bytes()==jar.read_bytes(), 'Different existing build'
    print(sha(dest.read_bytes()),dest)

with tempfile.TemporaryDirectory(dir=a.scratch.resolve()) as work:
    build(Path(work))
