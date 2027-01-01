"""RKK-1. Coordinates face south. Reuse GS steel, glass and hazard paint."""
from pathlib import Path
import json
from PIL import Image,ImageDraw
root=Path(__file__).parent/'resources'; a=root/'assets/tsugeology'; d=root/'data/tsugeology'
def put(p,obj):
    p.parent.mkdir(parents=True,exist_ok=True); p.write_text(json.dumps(obj,ensure_ascii=False,indent=2)+'\n')
def model(name,parts):
    elements=[dict(**{'from':v[:3],'to':v[3:6]},faces={k:dict(texture='#t'+str(v[6]),uv=[0,0,16,16]) for k in ['north','south','up','down','east','west']}) for v in parts]
    tex={'particle':'tsugeology:block/gs1',**{'t'+str(v[6]):'tsugeology:block/gs'+str(v[6]) for v in parts}}
    put(a/f'models/block/{name}.json',dict(parent='minecraft:block/block',textures=tex,elements=elements))
body=[[-16,0,1,32,4,31,0],[-15,4,2,31,6,30,7],[-14,6,2,30,18,29,2],[-15,18,1,31,20,30,0],
      [-12,20,5,4,22,25,7],[-11,22,6,3,29,24,4],[-12,29,5,4,31,25,2],
      [12,20,5,28,26,26,1],[3,6,0,13,16,2,6],[4,7,0,12,10,1,5],[5,11,0,11,15,1,9],
      [2,6,24,14,30,32,0],[4,7,25,12,31,31,7],[6,7,30,10,30,32,6]]
for x in [-15,27]:
    body += [[x,1,0,x+4,21,32,1],[x,15,0,x+4,18,32,5],[x,18,30,x+4,21,32,3]]
for x in range(13,28,3):body.append([x,26,6,x+1,28,25,6])
for y in range(8,17,3):body.append([-11,y,1,0,y+1,3,0])
# Receiving throat above the front crossmember, open from above.
body += [[-2,30,19,18,31,31,6],[-4,29,18,-2,32,32,5],[18,29,18,20,32,32,5],[-2,30,18,18,32,19,7],[-2,30,31,18,32,32,7]]
# Both connector faces belong to the anchor, not to the neighbouring shell.
img=Image.new('RGB',(32,32),'#132332');pen=ImageDraw.Draw(img)
for x,color in [(0,'#52f0dd'),(16,'#ffb32f')]:
    pen.rectangle((x,0,x+15,31),outline=color,width=2)
    for y in [3,27]:pen.line((x+4,y,x+11,y),fill='#798a97')
pen.polygon([(8,6),(13,6),(9,14),(13,14),(5,25),(7,17),(3,17)],fill='#52f0dd')
pen.polygon([(19,8),(28,8),(25,13),(25,16),(22,16),(22,13)],fill='#ffb32f')
pen.polygon([(22,17),(25,17),(25,20),(28,20),(24,25),(19,20),(22,20)],fill='#ffb32f')
img.save(a/'textures/block/rkk_port.png')
model('rkk',body);model('rkk_shell',[])
p=a/'models/block/rkk.json';m=json.loads(p.read_text());m['textures']['port']='tsugeology:block/rkk_port'
for face,begin,end in [('north',[1,-0.01,-.05],[15,14,0]),('down',[1,-.05,1],[15,0,15])]:
    m['elements'].append({'from':begin,'to':end,'faces':{face:{'texture':'#port','uv':[0,0,16,16]}}})
put(p,m)
# EK-1: BER draws the large body, the static anchor keeps the actual connectors.
model('ek1',[[0,0,0,16,16,16,0]])
# Two channels per anchor face. Bolt + inward chevrons, crate + outward arrow.
plate=Image.new('RGB',(64,64),'#122232');ink=ImageDraw.Draw(plate)
for left,color in [(0,'#52f0dd'),(32,'#ffb32f')]:
    ink.rounded_rectangle((left+1,2,left+30,61),radius=5,outline=color,width=3)
ink.polygon([(15,8),(25,8),(17,22),(25,22),(9,40),(13,27),(7,27)],fill='#52f0dd')
for y in (41,49):ink.line([(7,y+6),(16,y),(24,y+6)],fill='#52f0dd',width=3)
ink.rectangle((39,11,56,28),outline='#ffb32f',width=3);ink.rectangle((46,11,49,18),fill='#ffb32f')
ink.polygon([(45,32),(51,32),(51,43),(58,43),(48,55),(38,43),(45,43)],fill='#ffb32f')
plate.save(a/'textures/block/ek_port.png')
p=a/'models/block/ek1.json';port=json.loads(p.read_text());port['textures']['port']='tsugeology:block/ek_port'
for face in ('north','down'):port['elements'][0]['faces'][face]['texture']='#port'
put(p,port)
put(a/'blockstates/ek1.json',{'variants':{'facing='+f:{'model':'tsugeology:block/ek1','y':i*90} for i,f in enumerate(['south','west','north','east'])}})
house=[[-16,1,1,32,5,31,0],[-15,5,1,31,7,31,7],[-13,7,2,29,17,29,2],[-14,17,1,30,19,30,0],
       [-14,8,1,30,17,7,1],[-13,19,8,0,21,29,2],[-12,21,9,-1,30,28,4],[-13,30,8,0,32,29,2],
       [16,19,6,29,25,26,1],[0,19,15,16,22,32,6],[0,22,16,2,25,32,5],[14,22,16,16,25,32,5],[2,22,16,14,25,18,5]]
for x in range(17,29,3):house.append([x,25,7,x+1,27,25,6])
for x in [-16,27]:house.extend([[x,0,1,x+5,9,31,1],[x,7,1,x+5,9,31,5]])
model('rkk_house',house)
model('rkk_jack',[[0,0,0,16,4,16,0],[4,4,4,12,25,12,8],[2,17,2,14,30,14,2],[1,28,1,15,32,15,5]])
model('rkk_sleeve',[[2,2,0,14,14,16,1],[1,1,13,15,15,16,5],[4,14,0,12,15,13,2]])
model('rkk_rod',[[3,3,0,13,13,16,8],[2,2,14,14,14,16,0]])
put(a/'models/item/ek1.json',{'parent':'tsugeology:block/rkk_house','display':{'gui':{'rotation':[30,225,0],'scale':[.27]*3,'translation':[1,-2,0]},'firstperson_righthand':{'scale':[.25]*3},'thirdperson_righthand':{'scale':[.25]*3}}})
put(d/'loot_table/blocks/ek1.json',dict(type='minecraft:block',pools=[dict(rolls=1,entries=[dict(type='minecraft:item',name='tsugeology:ek1')])]))
put(d/'recipe/ek1.json',dict(type='minecraft:crafting_shaped',pattern=['IPI','GCG','PBP'],key={c:{'item':'minecraft:'+n} for c,n in zip('IPGCB',['iron_block','piston','gold_ingot','comparator','barrel'])},result={'id':'tsugeology:ek1'}))
# Shared large platform for the rotary prototype. Keep the two inventory icons distinct.
put(a/'blockstates/rk1.json',json.loads((a/'blockstates/ek1.json').read_text()))
icon=json.loads((a/'models/item/ek1.json').read_text());icon['display']['gui']['rotation']=[30,135,0]
put(a/'models/item/rk1.json',icon)
put(d/'loot_table/blocks/rk1.json',dict(type='minecraft:block',pools=[dict(rolls=1,entries=[dict(type='minecraft:item',name='tsugeology:rk1')])]))
put(d/'recipe/rk1.json',dict(type='minecraft:crafting_shaped',pattern=['IPI','GCG','PBP'],key={c:{'item':'minecraft:'+n} for c,n in zip('IPGCB',['iron_block','piston','gold_ingot','repeater','barrel'])},result={'id':'tsugeology:rk1'}))
model('rkk_beam',[[3,3,0,13,13,16,0],[2,11,0,14,14,16,2],[5,4,0,11,6,16,7]])
model('rkk_rotor',[[1,4,4,15,12,12,1],[2,2,2,5,14,14,8],[11,2,2,14,14,14,8],[0,6,6,16,10,10,5]]+[[2,13,6,14,16,11,7],[2,0,5,14,3,10,7],[2,6,0,14,11,3,7],[2,5,13,14,10,16,7]])
# Open toward the machine (-Z); three metre cutting lip, cheeks and teeth.
model('rkk_bucket',[[-16,1,1,32,3,16,7],[-16,3,13,32,15,16,2],[-16,3,1,-14,14,13,1],[30,3,1,32,14,13,1],
    [-15,13,12,31,16,15,5],[4,12,6,12,19,14,0]]+[[x,0,-3,x+3,3,3,8] for x in range(-15,30,6)])
model('rkk_fill',[[-13,3,2,29,11,12,0],[-10,11,4,25,14,11,0]])
p=a/'models/block/rkk_fill.json';m=json.loads(p.read_text());m['textures']['t0']='minecraft:block/gravel';put(p,m)
for name,base,pattern,material in [('wheel','rotor',[' D ','IPI',' D '],'diamond'),('bucket','bucket',['I I','IPI','DDD'],'iron_ingot')]:
    item='rkk_'+name
    put(a/f'models/item/{item}.json',{'parent':'tsugeology:block/rkk_'+base,'display':{'gui':{'rotation':[24,210,0],'scale':[.3 if name=='bucket' else .8]*3}}})
    put(d/f'recipe/{item}.json',dict(type='minecraft:crafting_shaped',pattern=pattern,key={c:{'item':'minecraft:'+n} for c,n in zip('IPD',['iron_block','piston',material])},result={'id':'tsugeology:'+item}))
put(a/'blockstates/rkk.json',{'variants':{'facing='+f:{'model':'tsugeology:block/rkk','y':i*90} for i,f in enumerate(['south','west','north','east'])}})
put(a/'blockstates/rkk_shell.json',{'variants':{'':{'model':'tsugeology:block/rkk_shell'}}})
put(a/'models/item/rkk.json',{'parent':'tsugeology:block/rkk','display':{'gui':{'rotation':[30,225,0],'scale':[.27]*3,'translation':[1,-2,0]},'firstperson_righthand':{'scale':[.25]*3},'thirdperson_righthand':{'scale':[.25]*3}}})
put(d/'loot_table/blocks/rkk.json',dict(type='minecraft:block',pools=[dict(rolls=1,entries=[dict(type='minecraft:item',name='tsugeology:rkk')])]))
put(d/'recipe/rkk.json',dict(type='minecraft:crafting_shaped',pattern=['IPI','GCG','IBI'],key={c:{'item':'minecraft:'+n} for c,n in zip('IPGCB',['iron_block','piston','gold_ingot','comparator','barrel'])},result={'id':'tsugeology:rkk'}))
