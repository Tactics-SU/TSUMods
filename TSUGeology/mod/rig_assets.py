"""RB-1. Reuse the GS painted steel palette, never rebuild the station."""
from pathlib import Path
import json
base=Path(__file__).parent/'resources';assets=base/'assets/tsugeology';data=base/'data/tsugeology'
def put(p,obj):
    p.parent.mkdir(parents=True,exist_ok=True);p.write_text(json.dumps(obj,ensure_ascii=False,indent=2)+'\n')
def box(x,y,z,X,Y,Z,c):
    return {'from':[x,y,z],'to':[X,Y,Z],'faces':{s:{'texture':'#t'+str(c),'uv':[0,0,16,16]} for s in ('up','down','east','west','south','north')}}
def slab(y,h,p,c):return box(p,y,p,16-p,y+h,16-p,c)
def model(name,parts,item=False):
    textures={'t'+str(i):'tsugeology:block/gs'+str(i) for i in range(10)};textures['particle']=textures['t1']
    put(assets/('models/'+('item/' if item else 'block/')+name+'.json'),{'parent':'minecraft:block/block','textures':textures,'elements':parts})
frame=[box(x,0,z,x+2,16,z+2,2) for x in (1,13) for z in (1,13)]
frame += [box(x,y,1,x+2,y+2,15,0) for x in (1,13) for y in (0,7,14)]
frame += [box(2,y,1,14,y+2,3,7) for y in (0,7,14)]
baseplate=[slab(0,3,0,0),slab(3,10,1,1),slab(13,2,0,2)]
case=[box(1,2,2,15,11,14,1),box(1,11,2,15,13,14,2)]+[box(x,1,1,x+2,14,15,0) for x in (3,11)]
model('rb_bit',[slab(4,7,3,7),slab(10,4,5,0),slab(3,2,2,2)]+[box(x,1,z,x+3,3,z+3,8) for x in (2,11) for z in (2,11)],True)
models={
 'well':[slab(0,4,0,1),slab(4,8,2,0),slab(12,2,1,2),slab(14,2,4,7),slab(16,.1,6,6),box(6,5,14,10,9,15,5)]+[box(x,5,5,x+2,11,11,3) for x in (0,14)],
 'foot':[slab(0,2,0,0),slab(2,7,5,7),slab(9,3,1,2),slab(12,2,2,1)],
 'console':baseplate+[box(2,6,15,14,13,16,6),box(3,7,16,11,12,16.1,3),box(12,7,16,13,9,16.1,2)],
 'receiver':baseplate+[box(3,6,0,13,12,1,0),box(4,7,-.1,12,8,0,5),slab(15,1,3,7)],
 'mast':frame,'drive':[slab(0,3,0,0),slab(3,9,2,2),slab(12,3,1,1),slab(15,1,4,7)]+[slab(y,1,1.5,0) for y in (4,7,10)],
 'shaft':[slab(0,32,6,7),box(6,0,5.75,7,32,6,0)]+[slab(y,1,5.5,8) for y in (2,12,22,30)],
 'head':[slab(0,2,4,0),slab(2,5,3.5,2),slab(7,2,4,0),box(5,3,12.5,11,6,13,3)],
 'rod':[box(x,0,6,x+2,16,9,7) for x in (3,7,11)]+[box(2,y,5,14,y+2,10,2) for y in (2,12)],
 'case':case,'core':case+[box(5,4,1,11,9,2,3),box(5,4,14,11,9,15,3)]}
recipes={'well':['ICI','IPI','ICI'],'foot':['I I','IRI'],'console':['IGI','CRC','III'],'receiver':['III','IHI','CRC'],'mast':['I I','ICI','I I'],'drive':['IRI','IPI','CCC'],'rod':[' I ',' I ',' C '],'case':['WWW','INI','WWW']}
keys=dict(I='iron_ingot',C='copper_ingot',P='piston',R='redstone',H='hopper',G='glass_pane',W='oak_planks',N='iron_nugget')
for key,parts in models.items():
    name='rb_'+key;rid='tsugeology:'+name;block='tsugeology:block/'+name
    model(name,parts,key in ('rod','case','core'))
    if key in ('shaft','head','core'):continue
    if key not in ('rod','case'):
        put(assets/('models/item/'+name+'.json'),{'parent':block})
        states={'':{'model':block}}
        if key in ('well','console','receiver','mast'):
            states={'facing='+front:{'model':block,'y':angle} for front,angle in zip(('south','west','north','east'),(0,90,180,270))}
        put(assets/('blockstates/'+name+'.json'),{'variants':states})
        put(data/('loot_table/blocks/'+name+'.json'),{'type':'minecraft:block','pools':[{'rolls':1,'entries':[{'type':'minecraft:item','name':rid}],'conditions':[{'condition':'minecraft:survives_explosion'}]}]})
    recipe=recipes[key]
    put(data/('recipe/'+name+'.json'),{'type':'minecraft:crafting_shaped','pattern':recipe,'key':{k:{'item':'minecraft:'+v} for k,v in keys.items() if k in ''.join(recipe)},'result':{'id':rid,'count':{'rod':4,'foot':2,'mast':2}.get(key,1)}})
