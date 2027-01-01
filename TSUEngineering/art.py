"""Repaint the four original machine faces. Source assets, not a build dependency."""
from pathlib import Path
from PIL import Image,ImageDraw
from random import Random

root=Path(__file__).resolve().parent
steel="#536674"; light="#91abb3"; edge="#253744"; dark="#111e28"
teal="#42d4c2"; glow="#baffed"; brass="#e59942"; gold="#ffd47a"
def panel(name):
    im=Image.new("RGB",(32,32),dark)
    d=ImageDraw.Draw(im)
    def bevel(x,y,X,Y,base,hi=light,lo=edge):
        d.rectangle((x,y,X,Y),base)
        d.line((x,Y,x,y,X,y),hi)
        d.line((x,Y,X,Y,X,y),lo)
    def rim(r,c):
        d.ellipse((16-r,16-r,15+r,15+r),fill=c)
    bevel(1,1,30,30,steel)
    bevel(3,3,28,28,"#405363",dark,light)
    bevel(4,4,27,27,"#4c6370","#69838e",edge)
    for x in (2,27):
        for y in (2,27):
            bevel(x,y,x+2,y+2,edge,light,dark)
            d.point((x+1,y+1),steel)
    if name=="casing":
        # Recessed service plate with staggered vents.
        bevel(6,7,25,24,"#354857",edge,"#718c98")
        for y in (10,14,18):
            bevel(8,y,23,y+2,dark,"#192e39","#607985")
            d.line((9,y+1,19,y+1),edge)
        d.rectangle((9,22,14,22),brass)
        d.rectangle((16,22,18,22),light)
    if name=="lid":
        for x in (6,23):
            bevel(x,5,x+2,26,"#4a626e","#6c8590",edge)
        bevel(10,6,21,25,"#39505a",edge,light)
        for y in (10,14,18):
            d.line((12,y,19,y),dark)
            d.line((12,y+1,19,y+1),steel)
        d.line((13,23,18,23),brass)
    if name=="item_port":
        bevel(5,5,26,26,"#835331",gold,"#492e23")
        bevel(6,6,25,25,"#164451",dark,brass)
        bevel(8,16,23,22,dark,edge,light)
        d.rectangle((10,20,21,20),"#0d151c")
        for y in (8,12):
            d.line((10,y,15,y+4,16,y+4,21,y),teal,2)
            d.line((12,y,15,y+2,16,y+2,19,y),glow)
        for x in (8,22):
            d.rectangle((x,8,x+1,10),brass)
    if name=="shaft_drive":
        for r,c in ((12,dark),(11,gold),(10,brass),(9,"#7e4928"),(8,edge),(7,light),(6,steel),(5,dark)):
            rim(r,c)
        for x,y in ((15,5),(15,25),(5,15),(25,15)):
            d.rectangle((x,y,x+1,y+1),edge)
        bevel(12,12,19,19,"#14232b",dark,light)
        bevel(14,14,17,17,"#263944",steel,dark)
    rng=Random(name)
    for y in range(32):
        for x in range(32):
            jitter=rng.randint(-4,4)+(15-y)//4
            im.putpixel((x,y),tuple(max(0,min(255,n+jitter)) for n in im.getpixel((x,y))))
    return im

for name in ("casing","lid","item_port","shaft_drive"):
    target=root/"resources/assets/tsuengineering/textures/block"
    target.mkdir(parents=True,exist_ok=True)
    panel(name).save(target/(name+".png"))
