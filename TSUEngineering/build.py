"""Build the mod and run offline checks. See BUILD.md for inputs."""
import hashlib, json, os, struct, subprocess, sys, tempfile, tomllib, zipfile
from pathlib import Path
from cables import generate

if not __debug__ or len(sys.argv) != 3:
    raise SystemExit("Usage: python3 -B build.py LIBRARIES DEPS (assertions required)")
root = Path(__file__).resolve().parent
libs, deps = (Path(arg).resolve(strict=True) for arg in sys.argv[1:])
jdk = Path(os.environ["JAVA_HOME"])/"bin"
build = root/"build"
build.mkdir(exist_ok=True)

def sha(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()

tools = root.parent/"tools"
sys.path.insert(0, str(tools))
from neo262 import verified

inputs = {p.name:p for p in verified(deps, root/"dependencies.sha256")}
creative = inputs.pop("tsucreative-0.1.0.jar")
create = inputs["create-1.21.1-6.0.10.jar"]
cp = verified(libs, tools/"neoforge-21.1.262.sha256")
cp.extend(inputs.values())

def assets(out):
    def put(path,data):
        p=out/(path+".json")
        p.parent.mkdir(parents=True,exist_ok=True)
        p.write_text(json.dumps(data))
    a="assets/tsuengineering/"
    names={"en_us":{}, "ru_ru":{}}
    for key,en,ru in [
        ("casing","Machine Casing","Корпус машины"),
        ("item_port","Item Inlet","Предметный вход"),
        ("electric_drive","Electric Drive","Электрический привод"),
        ("energy_input","Energy Input","Энергетический вход"),
        ("shaft_drive","Shaft Drive","Механический привод")]:
        ident="tsuengineering:"+key
        model="tsuengineering:block/"+key
        variants={"":{"model":model}}
        metal="tsuengineering:block/casing"
        lid="tsuengineering:block/lid"
        side=model if key=="item_port" else metal
        top=model if key=="item_port" else lid
        if key=="shaft_drive":
            variants={"face=wall,facing="+f:{"model":model,"y":i*90} for i,f in enumerate(("north","east","south","west"))}
            variants["face=floor"]={"model":model,"x":270}
            variants["face=ceiling"]={"model":model,"x":90}
        if key in ("electric_drive","energy_input"):
            variants={"facing="+f:{"model":model,"y":i*90} for i,f in enumerate(("north","east","south","west"))}
            variants["facing=up"]={"model":model,"x":270}
            variants["facing=down"]={"model":model,"x":90}
            from PIL import Image,ImageDraw
            texture=a+"textures/block/"
            img=Image.open(root/"resources"/(texture+"casing.png")).convert("RGB")
            pen=ImageDraw.Draw(img)
            pen.rounded_rectangle((4,4,27,27),radius=4,fill="#492c1f",outline="#f0ab67",width=2)
            pen.rectangle((8,8,23,23),fill="#172434",outline="#b36844")
            pen.polygon([(16,9),(20,9),(17,14),(21,14),(13,22),(15,17),(11,17)],fill="#ffdf53")
            if key=="energy_input": pen.rectangle((5,5,26,26),outline="#4ad2fa",width=2)
            target=out/(texture+key+".png")
            target.parent.mkdir(parents=True,exist_ok=True)
            img.save(target)
        faces={f:{"texture":"#front" if f=="north" else "#top" if f in ("down","up") else "#side","cullface":f}
               for f in ("north","south","east","west","up","down")}
        body={"parent":"minecraft:block/block","textures":{"front":model,"side":side,"top":top,"particle":side},
              "elements":[{"from":[0,0,0],"to":[16,16,16],"faces":faces}]}
        if key=="shaft_drive":
            # Raised coupling, flush rear face against the incoming shaft.
            body["elements"][0]["from"]=[0,0,1]
            del faces["north"]["cullface"]
            # Full perimeter against neighbouring cubes. Keep the exposed annulus recessed.
            for x,y,X,Y,inside in [(0,0,16,2,"up"),(0,14,16,16,"down"),
                                   (0,2,2,14,"east"),(14,2,16,14,"west")]:
                frame={"north":{"texture":"#front"},inside:{"texture":"#side"}}
                for side,outer in (("up",Y==16),("down",y==0),("east",X==16),("west",x==0)):
                    if outer: frame[side]=faces[side]
                body["elements"].append({"from":[x,y,0],"to":[X,Y,1],"faces":frame})
            body["elements"].append({"from":[5,5,0],"to":[11,11,1],
                "faces":{f:{"texture":"#front","uv":[5,5,11,11]} for f in ("north","east","west","up","down")}})
        put(a+"blockstates/"+key,{"variants":variants})
        put(a+"models/block/"+key,body)
        put(a+"models/item/"+key,{"parent":model})
        put("data/tsuengineering/loot_table/blocks/"+key,{"type":"minecraft:block","pools":[{"rolls":1,"entries":[{"type":"minecraft:item","name":ident}],"conditions":[{"condition":"minecraft:survives_explosion"}]}]})
        for lang,label in zip(names,(en,ru)):
            names[lang]["block.tsuengineering."+key]=label
    for i,lang in enumerate(names):
        for j,pair in enumerate([("Speed","Скорость"),("Actual stress","Нагрузка"),("Requested","Запрошено")]):
            names[lang]["drive.tsuengineering."+str(j)]=pair[i]
        for j,pair in enumerate([("Idle","Простой"),("Engaged","Запрос работы"),("Overstressed","Перегрузка")]):
            names[lang]["drive.tsuengineering.state"+str(j)]=pair[i]
        names[lang]["port.tsuengineering.reserve"]=("Old stacks left: %s","В резерве стопок: %s")[i]
        names[lang]["modules.tsuengineering.missing"]=("Install at least one module","Установи хотя бы один модуль")[i]
        names[lang]["modules.tsuengineering.mixed"]=("Use only one module type","Используй модули одного типа")[i]
        for key,en,ru in [
            ("one_drive","Install exactly one drive","Установи ровно один привод"),
            ("no_energy","Insufficient energy","Не хватает энергии"),
            ("small_buffer","Buffer smaller than tick cost","Буфер меньше расхода за тик"),
            ("charge","Buffer: %s / %s FE","Буфер: %s / %s FE"),
            ("draw","Requested: %s · Used: %s FE/t","Запрос: %s · Расход: %s FE/тик"),
            ("idle","No work requested","Нет запроса на работу"),
            ("running","Drive running","Привод работает"),
            ("stopped","Shaft stopped","Вал остановлен"),
            ("overloaded","Drive overloaded","Перегрузка привода"),
            ("too_slow","Shaft too slow","Недостаточно оборотов"),
            ("busy","Inlet in use","Вход занят другой установкой"),
            ("mixed","Mixed module types","Разные типы модулей"),
            ("unloaded","Data unavailable","Данные недоступны"),
            ("missing_module","No module","Нет модуля"),
            ("missing_port","Missing inlet","Нет предметного входа"),
            ("extra_port","Too many inlets","Лишний предметный вход"),
            ("missing_drive","Missing or misaligned drive","Нет привода или вал направлен неверно"),
            ("incomplete","Incomplete assembly","Установка не собрана"),
            ("obstructed","Chamber obstructed","Помеха в камере"),
            ("shaft","Shaft: %s RPM · Actual: %s SU","Вал: %s об/мин · Нагрузка: %s SU"),
            ("power","Requested: %s SU · Available: %s SU","Запрос: %s SU · Доступно: %s SU")]:
            names[lang]["machine.tsuengineering."+key]=(en,ru)[i]
        names[lang]["config.jade.plugin_tsuengineering.machine"]=("Machine diagnostics","Диагностика установки")[i]
        put(a+"lang/"+lang,names[lang])
    put("data/minecraft/tags/block/mineable/pickaxe",{"values":["tsuengineering:"+k for k in ("casing","item_port","shaft_drive","electric_drive","energy_input")]})


def compile_to(source, output, paths):
    subprocess.run([jdk/"javac", "-proc:none", "--release", "25", "-encoding", "UTF-8",
                    "-cp", os.pathsep.join(map(str, paths)), "-d", output,
                    *sorted((root/source).glob("*.java"))], check=True)

def embed(out):
    folder = out/"META-INF/jarjar"
    folder.mkdir(parents=True)
    (folder/creative.name).write_bytes(creative.read_bytes())
    entry = {"identifier":{"group":"su.tactics", "artifact":"tsucreative"},
             "version":{"range":"[0.1.0,)", "artifactVersion":"0.1.0"},
             "path":"META-INF/jarjar/"+creative.name, "isObfuscated":False}
    (folder/"metadata.json").write_text(json.dumps({"jars":[entry]},sort_keys=True,indent=2)+"\n")

def verify(jar):
    with zipfile.ZipFile(jar) as z:
        names = z.namelist()
        assert z.testzip() is None and len(names) == len(set(names))
        for name in names:
            if name.endswith(".class"):
                assert name.startswith("su/tactics/engineering/")
                assert struct.unpack(">H", z.read(name)[6:8])[0] == 69
            if name.endswith(".json"):
                json.loads(z.read(name))
        meta = tomllib.loads(z.read("META-INF/neoforge.mods.toml").decode())
        mod, = meta["mods"]
        assert mod["modId"] == "tsuengineering" and mod["version"] == "0.8.0"
        assert meta["license"] == "LicenseRef-MITNC-1.0"
        assert z.read("LICENSE") == (root/"LICENSE").read_bytes()
        requirements = meta["dependencies"]["tsuengineering"]
        assert all(d["side"] == "BOTH" for d in requirements)
        assert {d["modId"]:(d["type"], d.get("versionRange")) for d in requirements} == {
            "minecraft":("required","[1.21.1]"), "neoforge":("required","[21.1.249,21.2)"),
            "create":("required",None), "tsumultiblocks":("required","[0.7.0,)"),
            "tsuwrench":("optional","[0.5.0-external-local,)")}
        nested = "META-INF/jarjar/"+creative.name
        assert [n for n in names if n.endswith(".jar")] == [nested]
        assert z.read(nested) == creative.read_bytes()
        assert json.loads(z.read("META-INF/jarjar/metadata.json"))["jars"][0]["path"] == nested
        for item in meta["modproperties"]["tsuengineering"]["tsucreative"]:
            assert "assets/tsuengineering/models/item/"+item.split(":")[1]+".json" in names

with tempfile.TemporaryDirectory(dir=build) as temp:
    work = Path(temp)
    with zipfile.ZipFile(create) as z:
        for name in z.namelist():
            if name.startswith("META-INF/jarjar/") and name.endswith(".jar"):
                path = work/Path(name).name
                path.write_bytes(z.read(name))
                cp.append(path)
    out = work/"main"
    compile_to("src", out, cp)
    assets(out)
    generate(out)
    embed(out)
    jar = work/"tsuengineering-0.8.0.jar"
    subprocess.run([jdk/"jar", "--create", "--date=2026-12-29T00:00:00Z", "--file", jar,
                    "-C",out,".", "-C",root/"resources",".", "-C",root,"LICENSE"], check=True)
    verify(jar)
    tests = work/"tests"
    paths = [jar, creative, *cp]
    compile_to("tests", tests, paths)
    java = [jdk/"java", "-ea", "-cp", os.pathsep.join(map(str,[tests,*paths]))]
    for test in ("Versions","LegacyConsumer","su.tactics.engineering.CenterTest",
                 "su.tactics.creative.CreativeCheck","su.tactics.engineering.FixedPatternTest"):
        args = [jar] if test.endswith("CreativeCheck") else []
        result = subprocess.run([*java,test,*args], cwd=work, check=True, text=True, stdout=subprocess.PIPE)
        if test.endswith("FixedPatternTest"):
            assert sum(line.startswith("CELL ") for line in result.stdout.splitlines()) == 64
        print(test, "PASS")
    print(jar.name, sha(jar))
    jar.replace(build/jar.name)
