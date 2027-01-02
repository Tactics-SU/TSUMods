"""Original fixed instruments; shared frame textures from station_assets.py."""
import json
from pathlib import Path
assets=Path(__file__).parent/'resources/assets/tsugeology'
def put(name,obj):
    (assets/(name+'.json')).write_text(json.dumps(obj,ensure_ascii=False,indent=2)+'\n')
def box(a,b,c):
    return {'from':a,'to':b,'faces':{f:{'texture':f'#t{c}','uv':[0,0,16,16]} for f in ('up','down','east','west','south','north')}}
def slab(y,h,p,c):return box([p,y,p],[16-p,y+h,16-p],c)
def model(name,parts):
    textures={f't{i}':f'tsugeology:block/gs{i}' for i in range(9)}
    textures['particle']='tsugeology:block/gs1'
    put('models/block/'+name,dict(parent='minecraft:block/block',textures=textures,elements=parts))
base=[slab(0,2,1,1),slab(14,2,2,7)]
mag=[slab(2,12,6,0)]+[box([x,3,6],[x+2,13,10],3) for x in (2,12)]
em=[slab(2,12,7,0)]
for z in (2,7,12):
    for x in (1,14):em.append(box([x,3,z],[x+1,13,z+2],8))
    for y in (2,13):em.append(box([1,y,z],[15,y+1,z+2],2))
gr=[slab(2,3,1,0),slab(5,6,3,5),slab(11,3,1,0)]+[box([x,3,z],[x+1,14,z+1],7) for x in (1,14) for z in (1,14)]
seis=[slab(2,12,5,7)]+[slab(y,1,2,2) for y in (3,6,9,12)]
for name,kit,shape in zip(['gs_mag','gs_em','gs_gr','gs_seis'],['ms1','ems1','grs1','ss1'],[mag,em,gr,seis]):
    model(name,base+shape);put('models/item/'+kit,{'parent':'tsugeology:block/'+name})
put('models/item/rb1',{'parent':'tsugeology:block/rb_well'})
put('models/item/gs_seis',{'parent':'tsugeology:block/gs_seis'})
put('blockstates/gs_seis',{'variants':{'':{'model':'tsugeology:block/gs_seis'}}})
model('em_loop',[box([1,4,7],[15,5,9],8),box([1,13,7],[15,14,9],8)]+[box([x,4,7],[x+1,14,9],2) for x in (1,14)])
model('gr_mass',[slab(5,5,4,5),slab(10,1,3,0)])
model('seis_ram',[slab(3,5,3,0),slab(8,2,2,2)])
# Standard shapeless recipes are shown by EMI and the vanilla crafting system alike.
def recipe(name,*parts):
    obj={'type':'minecraft:crafting_shapeless','ingredients':[{'item':p if ':' in p else 'tsugeology:'+p} for p in parts],
         'result':{'id':'tsugeology:'+name,'count':1}}
    put('../../data/tsugeology/recipe/'+name,obj)
recipe('gs_seis','gs_gr','minecraft:diamond','minecraft:piston','minecraft:iron_block')
for kit,sensor in zip(['ms1','ems1','grs1','ss1'],['gs_mag','gs_em','gs_gr','gs_seis']):
    recipe(kit,'gs_shaker','gs_console','gs_mast',sensor,*(['gs_frame']*4))
recipe('rb1','rb_well','rb_foot','rb_foot','rb_console','rb_receiver','rb_mast','rb_mast','rb_drive')
