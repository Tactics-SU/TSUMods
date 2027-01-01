"""Offline checks on shipped resources and the actual demo, not on the source directory."""
import io,json,sys,tomllib,zipfile
from pathlib import Path
from PIL import Image

if not __debug__:
    sys.exit("Run without -O")
work=Path(sys.argv[1])
mod,datapack=work/"tsuresearch-0.7.0.jar",work/"tsuresearch-mechanical-demo.zip"
prefix="assets/tsuresearch/"
def paths(values):
    return {k:v.count("%s") for k,v in values.items()}

with zipfile.ZipFile(mod) as z, zipfile.ZipFile(datapack) as demo:
    assert z.testzip() is None and demo.testzip() is None
    get=lambda p: json.loads(z.read(prefix+p+".json"))
    ru,en=get("lang/ru_ru"),get("lang/en_us")
    assert paths(ru)==paths(en)
    meta=tomllib.loads(z.read("META-INF/neoforge.mods.toml").decode())
    kits=["mechanical_pack","physics_pack","metallurgy_pack","geology_pack","chemistry_pack","electrics_pack","electronics_pack","biology_pack","ecology_pack","military_pack","nuclear_pack","magic_pack","space_pack"]
    icons=set()
    for kit in kits:
        assert "item.tsuresearch."+kit in ru
        assert get("models/item/"+kit)["textures"]["layer0"]=="tsuresearch:item/"+kit
        image=Image.open(io.BytesIO(z.read(prefix+"textures/item/"+kit+".png")))
        assert image.size==(16,16)
        icons.add(image.tobytes())
    assert len(icons)==13
    trial=json.loads(demo.read("data/demo/tsuresearch/technologies/trial.json"))
    price=trial["parts"][0]["cost"]
    assert price["stages"]=={"experiment":5,"processing":3} and price["cycles"]==2
    kit,raw=price["options"]
    assert kit=={"id":"demo:kit","requires":["demo:forming"],"preparation":1,"packs":{"tsuresearch:mechanical_pack":1}}
    assert raw=={"id":"demo:raw","preparation":4,"packs":{"minecraft:paper":2,"minecraft:redstone":1}}
    print("PASS 13 distinct packs, staged trial variants and conditions")
    listed=meta["modproperties"]["tsuresearch"]["tsucreative"]
    assert listed==["research:"+i for i in ("desk","laboratory","mechanical_module","metallurgical_module","electrical_module","terminal","core_section","remote")]+["research:"+i for i in kits]
    for name,field in [("mechanical","mechanics"),("metallurgical","metallurgy"),("electrical","electrics")]:
        key=name+"_module"
        assert "block.tsuresearch."+key in ru and "field.tsuresearch."+field in ru
        assert get("blockstates/"+key)["variants"][""]["model"]==get("models/item/"+key)["parent"]=="tsuresearch:block/"+key
        parent=get("models/block/"+key)["parent"].split(":")[1]
        model=get("models/"+parent)
        assert model["render_type"]=="minecraft:cutout" and len(model["elements"])>=6
        for tex in model["textures"].values():
            image=Image.open(io.BytesIO(z.read(prefix+"textures/"+tex.split(":")[1]+".png")))
            image.load()
            if tex==model["textures"]["window"]:
                assert image.getpixel((16,16))[3]==0 and image.getpixel((1,1))[3]==255
        assert all(face.get("cullface")==side for side,face in model["elements"][0]["faces"].items())
        loot=json.loads(z.read("data/tsuresearch/loot_table/blocks/"+key+".json"))
        assert loot["pools"][0]["entries"][0]["name"]=="tsuresearch:"+key
        tech=json.loads(demo.read("data/demo/tsuresearch/technologies/"+field+".json"))
        recipe=json.loads(demo.read("data/demo/recipe/"+key+".json"))
        assert "demo:"+key in tech["recipes"] and recipe["result"]["id"]=="tsuresearch:"+key
        assert tech["parts"][0]["manual"] and tech["parts"][0]["field"]=="tsuresearch:"+field
    assert prefix+"textures/block/rig_white.png" not in z.namelist()
    assert Image.open(io.BytesIO(z.read(prefix+"textures/entity/rig_white.png"))).size==(1,1)
    motor=json.loads(demo.read("data/demo/tsuresearch/technologies/motor.json"))
    states=get("blockstates/panel")["variants"]
    assert len(states)==16
    for i,face in enumerate(("north","east","south","west")):
        for field in range(4):
            assert states[f"facing={face},field={field}"]=={"model":f"tsuresearch:block/panel{field}","y":90*i}
            assert get(f"models/block/panel{field}")["elements"][0]["from"]==[1,1,14]
    assert len({z.read(prefix+f"textures/block/panel{f}.png") for f in range(4)})==4
    assert Image.open(io.BytesIO(z.read(prefix+"textures/item/remote.png"))).size==(16,16)
    assert "demo:panel" not in motor["recipes"] and "data/demo/recipe/panel.json" not in demo.namelist()
    assert get("models/item/panel")["parent"]=="tsuresearch:block/panel1"
    images=[Image.open(io.BytesIO(z.read(prefix+f"textures/entity/screen{i}.png"))) for i in range(4)]
    assert all(im.size==(44,30) for im in images)
    assert len(images[0].getcolors())==1 and len({im.tobytes() for im in images})==4
    for key in ("remote",):
        assert get("models/item/"+key)["parent"]
        recipe=json.loads(demo.read("data/demo/recipe/"+key+".json"))
        assert "demo:"+key in motor["recipes"] and recipe["result"]["id"]=="tsuresearch:"+key
        assert set("".join(recipe["pattern"]))==set(recipe["key"])
    print("PASS controller screens, hidden legacy panel 4 directions x 4 states, portable terminal, recipes")
    for key in ("terminal","core_section"):
        assert "block.tsuresearch."+key in ru
        states=get("blockstates/"+key)["variants"]
        if key=="terminal":
            assert {k:v.get("y",0) for k,v in states.items()}=={"facing="+f:i*90 for i,f in enumerate(("north","east","south","west"))}
        else:
            assert list(states)==[""]
        model=get("models/block/"+key)
        for v in states.values():
            assert v["model"]==get("models/item/"+key)["parent"]=="tsuresearch:block/"+key
        for tex in model["textures"].values():
            image=Image.open(io.BytesIO(z.read(prefix+"textures/"+tex.split(":")[1]+".png")))
            image.load()
            assert min(image.size)>=16
            if key=="core_section" and tex==model["textures"]["window"]:
                assert image.getpixel((16,16))[3]==0
        loot=json.loads(z.read("data/tsuresearch/loot_table/blocks/"+key+".json"))
        assert loot["pools"][0]["entries"][0]["name"]=="tsuresearch:"+key
        recipe=json.loads(demo.read("data/demo/recipe/"+key+".json"))
        assert "demo:"+key in motor["recipes"] and recipe["result"]["id"]=="tsuresearch:"+key
        assert set("".join(recipe["pattern"]))==set(recipe["key"])
    print("PASS chambers, terminal, core, cutout/culling, drops, gated recipes, hand start, RU/EN",len(ru))
