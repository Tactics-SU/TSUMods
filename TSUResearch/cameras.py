"""Original cutout glass and chassis models. Build staging only; no external textures."""
import json
from PIL import Image, ImageDraw

def displays(assets,textures,models):
    item=assets/"textures/item"
    item.mkdir(parents=True,exist_ok=True)
    im=Image.new("RGBA",(16,16)); d=ImageDraw.Draw(im)
    d.rectangle((3,1,12,14),"#283341",outline="#121621")
    d.rectangle((4,2,11,9),"#15506d",outline="#8eeaff")
    d.line([(5,7),(7,5),(8,6),(10,4)],fill="#85ffcc")
    for x in (4,7,10): d.rectangle((x,11,x+1,12),"#fcb557" if x==10 else "#97abba")
    im.save(item/"remote.png")
    # Sample cases: coloured latch and a 7x7 pixel stencil, readable without colour.
    cases={
        "mechanical_pack": ("#46c6ff", "1c365d495d361c"),
        "physics_pack": ("#d5abff", "22492a142a4922"),
        "metallurgy_pack": ("#ff8841", "001e3f7e7c0000"),
        "geology_pack": ("#b69768", "081c2e5f7f0000"),
        "chemistry_pack": ("#abef57", "1c080814223e00"),
        "electrics_pack": ("#ffe329", "0e1c387e0c1830"),
        "electronics_pack": ("#31dfc5", "2a7f4149417f2a"),
        "biology_pack": ("#f699ba", "22140814221408"),
        "ecology_pack": ("#4fc453", "020e1a3e345020"),
        "military_pack": ("#cc6460", "7f414141221408"),
        "nuclear_pack": ("#dcea28", "22410008771c00"),
        "magic_pack": ("#b46aff", "081c087f081c08"),
        "space_pack": ("#729aff", "081c1c3e6b0808"),
    }
    kit_models=assets/"models/item"
    kit_models.mkdir(parents=True,exist_ok=True)
    for name,(color,bits) in cases.items():
        icon=Image.new("RGBA",(16,16))
        draw=ImageDraw.Draw(icon)
        draw.rounded_rectangle((1,1,14,14),2,"#111c2c")
        draw.rectangle((2,2,13,13),"#5e7285")
        draw.line((2,2,12,2),"#e4f2fb")
        draw.rectangle((3,3,12,11),"#0d2032")
        draw.rectangle((4,12,11,13),color)
        for y,row in enumerate(bytes.fromhex(bits)):
            for x in range(7):
                if row & (64>>x): draw.point((4+x,4+y),color)
        icon.save(item/(name+".png"))
        (kit_models/(name+".json")).write_text(json.dumps({"parent":"minecraft:item/generated",
            "textures":{"layer0":"tsuresearch:item/"+name}}))

    for n in range(4):
        im=Image.new("RGB",(32,32),"#243246"); d=ImageDraw.Draw(im)
        d.rectangle((2,2,29,29),"#0d1621",outline="#728598")
        if n==1:
            for x,y in [(14,5),(14,22),(5,14),(22,14),(8,8),(19,19),(8,19),(19,8)]:
                d.rectangle((x,y,x+4,y+4),"#5adeff")
            d.ellipse((7,7,24,24),"#5adeff"); d.ellipse((12,12,19,19),"#0d1621")
        elif n==2:
            d.polygon([(5,19),(8,13),(18,8),(24,10),(26,16),(15,23)],"#ec6423")
            d.polygon([(8,13),(18,8),(24,10),(14,16)],"#ffdb78")
            d.line([(5,19),(15,23),(26,16)],"#ffac3a",2)
        elif n==3:
            d.polygon([(17,5),(24,5),(17,14),(23,14),(10,27),(14,18),(8,18)],"#cc84ff")
        # Fit the 22×15 front window without distorting the symbol. Keep the old panel assets too.
        screen=Image.new("RGB",(44,30),"#0d1621")
        screen.paste(im.crop((3,3,29,29)),(9,2))
        screen.save(assets/"textures/entity"/("screen"+str(n)+".png"))
        name="panel"+str(n)
        im.save(textures/(name+".png"))
        faces={side:{"texture":"#face" if side=="north" else "#edge","uv":[0,0,16,16]}
               for side in ("up","down","north","south","west","east")}
        model={"parent":"minecraft:block/block","textures":{"face":"tsuresearch:block/"+name,
               "edge":"minecraft:block/polished_deepslate","particle":"#edge"},
               "elements":[{"from":[1,1,14],"to":[15,15,16],"faces":faces}]}
        (models/(name+".json")).write_text(json.dumps(model))

def center(textures,models):
    # The shell shows the static frame; the terminal renderer draws the moving inner crystal.
    for name in ("core_section","terminal"):
        image=Image.new("RGBA",(32,32),"#203442" if name=="terminal" else (0,0,0,0))
        ink=ImageDraw.Draw(image)
        ink.rectangle((0,0,31,31),outline="#283442",width=2)
        ink.rectangle((1,1,30,30),outline="#648293")
        for x in (1,26):
            for y in (1,26):
                ink.rectangle((x,y,x+4,y+4),fill="#273949",outline="#9eb2bc")
                ink.rectangle((x+1,y+1,x+2,y+2),fill="#61ffdf")
        for y in (1,30):
            ink.line((9,y,22,y),fill="#27dbbd")
        if name=="terminal":
            ink.rectangle((4,5,27,22),fill="#0c1a28",outline="#55788c")
            for x,y in [(8,10),(22,9),(20,18),(10,18)]:
                ink.line((x,y,15,13),fill="#32877e")
                ink.rectangle((x-1,y-1,x+1,y+1),fill="#69dffa")
            ink.polygon([(15,9),(19,13),(15,17),(11,13)],fill="#68ffdf")
            for x in range(7,25,4):
                ink.line((x,25,x+1,25),fill="#6bffc2" if x<16 else "#72828c",width=2)
        image.save(textures/(name+".png"))
        path="tsuresearch:block/"+name
        if name=="terminal":
            model={"parent":"minecraft:block/orientable","textures":{"front":path,
                "side":"tsuresearch:block/mechanical_steel","top":"tsuresearch:block/mechanical_steel"}}
        else:
            faces=["north","south","west","east","up","down"]
            def box(a,b,mat,shell=False):
                return {"from":a,"to":b,"faces":{d:{"texture":"#"+mat,**({"cullface":d} if shell else {})} for d in faces}}
            parts=[box([0,0,0],[16,16,16],"window",True)]
            for x in (1,14):
                for z in (1,14):
                    parts.append(box([x,1,z],[x+1,15,z+1],"rod"))
                    for y in (2,13):
                        parts.append(box([x-.25,y,z-.25],[x+1.25,y+1,z+1.25],"node"))
            model={"parent":"minecraft:block/block","render_type":"minecraft:cutout","ambientocclusion":False,
                "textures":{"window":path,"particle":path,"rod":"tsuresearch:block/mechanical_steel",
                "node":"tsuresearch:block/mechanical_stripe"},"elements":parts}
        (models/(name+".json")).write_text(json.dumps(model,separators=(",",":"))+"\n")

def generate(assets):
    textures=assets/"textures/block"
    models=assets/"models/block"
    for folder in (textures,models):
        folder.mkdir(parents=True,exist_ok=True)
    entity=assets/"textures/entity"
    entity.mkdir(parents=True,exist_ok=True)
    Image.new("RGBA",(1,1),"white").save(entity/"rig_white.png")
    center(textures,models)
    displays(assets,textures,models)
    for kind,accent in [("mechanical","#52d9ed"),("metallurgical","#ff994c"),("electrical","#cd81ff")]:
        pane=Image.new("RGBA",(32,32))
        ink=ImageDraw.Draw(pane)
        ink.rectangle((0,0,31,31),outline="#283443",width=2)
        ink.line([(1,30),(1,1),(30,1)],fill="#75899a")
        for x in (1,28):
            for y in (1,28):
                ink.rectangle((x,y,x+2,y+2),fill="#3e5164")
                ink.point((x+1,y+1),fill="#d7e5ed")
        for y in (1,30):
            ink.line((10,y,21,y),fill=accent)
        for x,y in [(5,7),(6,9),(24,25)]:
            ink.line((x,y,x+2,y-2),fill=accent)
        pane.save(textures/(kind+".png"))
        elements=[]
        def box(lo,hi,material,outer=False):
            faces={}
            for face in ("up","down","north","south","west","east"):
                face_data={"texture":"#"+material,"uv":[0,0,16,16]}
                if outer: face_data["cullface"]=face
                faces[face]=face_data
            elements.append({"from":lo,"to":hi,"faces":faces})
        box([0,0,0],[16,16,16],"window",True)
        box([2,0.5,2],[14,2,14],"steel")
        box([3,2,3],[13,2.6,13],"stripe")
        if kind=="mechanical":
            box([6,2.6,6],[10,8,9],"steel")
            box([4,7,5],[12,9,10],"stripe")
            for x in (5,10):
                box([x,7.5,4],[x+1,8.5,11],"steel")
        elif kind=="metallurgical":
            box([4,2.6,4],[12,7,12],"steel")
            box([3,6,3],[13,7.5,13],"stripe")
            for x in (2,12):
                box([x,2.6,7],[x+2,10,9],"steel")
        else:
            for x in (3,11):
                box([x,2.6,7],[x+2,11,9],"steel")
                for y in (4,6,8,10):
                    box([x-.5,y,6.5],[x+2.5,y+.7,9.5],"stripe")
        for suffix,color in (("steel","#455365"),("stripe",accent)):
            tile=Image.new("RGBA",(16,16),color)
            pen=ImageDraw.Draw(tile)
            pen.rectangle((0,0,15,15),outline="#203344")
            pen.line((1,14,1,1,14,1),fill="#9aafbf")
            tile.save(textures/(kind+"_"+suffix+".png"))
        base="tsuresearch:block/"+kind
        model={"parent":"minecraft:block/block","render_type":"minecraft:cutout","ambientocclusion":False,
            "textures":{"particle":base+"_steel","window":base,"steel":base+"_steel","stripe":base+"_stripe"},
            "elements":elements}
        (models/("chamber_"+kind+".json")).write_text(json.dumps(model,separators=(",",":"))+"\n")
