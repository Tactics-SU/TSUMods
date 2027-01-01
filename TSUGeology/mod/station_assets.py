"""GS-1: original 16px plates, status animation, block and inventory models."""
from pathlib import Path
from PIL import Image,ImageDraw
import json
root=Path(__file__).parent/'resources';assets=root/'assets/tsugeology';data=root/'data/tsugeology'
def put(path,obj):
    path.parent.mkdir(parents=True,exist_ok=True);path.write_text(json.dumps(obj,ensure_ascii=False,indent=2)+'\n')
tex=assets/'textures/block';tex.mkdir(exist_ok=True,parents=True)
for i,c in enumerate(['293643','556c7d','ec9229','79f5d0','96c7ff','f9d56a','101f2a','879aa6','ce7430','142430']):
    img=Image.new('RGB',(16,64 if i==9 else 16),'#'+c);d=ImageDraw.Draw(img)
    if i==9:
        for k in range(4):
            for j in range(6):
                y=16*k+13;d.rectangle((2+2*j,y-2-2*((j+k)%5),2+2*j,y),'#79f5d0')
            d.line((1,16*k+1,14,16*k+1),'#ffbd50')
        put(tex/'gs9.png.mcmeta',{'animation':{'frametime':4}})
    else:
        d.line((0,0,15,0),'#99acaf');d.line((0,15,15,15),'#18232e');
        for x in (1,14):
            for y in (2,13):d.point((x,y),'#374552')
    img.save(tex/f'gs{i}.png')
def box(a,b,c):return {'from':a,'to':b,'faces':{f:{'texture':'#t'+str(c),'uv':[0,0,16,16]} for f in ('up','down','east','west','south','north')}}
def slab(y,h,p,c):return box([p,y,p],[16-p,y+h,16-p],c)
names=['gs_frame','gs_shaker','gs_console','gs_mag','gs_em','gs_gr','gs_mast']
for i,name in enumerate(names):
    rid='tsugeology:'+name;model='tsugeology:block/'+name
    parts=[slab(0,3,0,0),slab(3,10,1,1),slab(13,3,0,7)]
    if i==0:parts+=[slab(6,3,.5,2)]
    if i==1:parts=[slab(0,3,0,2),slab(3,10,3,0),slab(13,3,0,1)]+[slab(y,1,2,8) for y in [4,7,10]]
    if i==2:parts+=[slab(6,7,.25,6),slab(4,1,.25,2)]
    if 3<=i<=5:parts=[slab(0,2,1,1),slab(2,12,4,0),slab(14,2,1,2)]+[slab(y,2,2,i) for y in [3,7,11]]
    if i==6:
        post=[slab(0,3,2,0),slab(3,9,7,7),slab(10,2,6,2)]
        rotor=[box([1,12,7],[15,14,9],1),box([1,11,6.5],[3,15,9.5],2),box([13,11,6.5],[15,15,9.5],3)]
        parts=post+rotor
        for suffix,elements in [('_post',post),('_rotor',rotor)]:
            put(assets/('models/block/'+name+suffix+'.json'),{'parent':'minecraft:block/block','textures':{'t'+str(k):'tsugeology:block/gs'+str(k) for k in (0,1,2,3,7)},'elements':elements})
    states={'':{'model':model}}
    if i==6:states={'lit=false':{'model':model},'lit=true':{'model':model+'_post'}}
    if i==2:states={'lit=false':{'model':model},'lit=true':{'model':model+'_on'}}
    for suffix in (['','_on'] if i==2 else ['']):
        used={f['texture'][1:] for el in parts for f in el['faces'].values()};textures={k:'tsugeology:block/gs'+k[1:] for k in used};textures['particle']='tsugeology:block/gs1'
        if suffix:textures['t6']='tsugeology:block/gs9'
        put(assets/('models/block/'+name+suffix+'.json'),{'parent':'minecraft:block/block','textures':textures,'elements':parts})
    put(assets/('models/item/'+name+'.json'),{'parent':model});put(assets/('blockstates/'+name+'.json'),{'variants':states})
    put(data/('loot_table/blocks/'+name+'.json'),{'type':'minecraft:block','pools':[{'rolls':1,'entries':[{'type':'minecraft:item','name':rid}],'conditions':[{'condition':'minecraft:survives_explosion'}]}]})
    recipe=[['I I',' C ','I I'],['III','IPI','III'],['CGC','IRI','CCC'],[' I ','CRC',' I '],[' C ','CRC',' C '],[' B ','IRI',' I '],[' L ',' C ',' I ']][i]
    keys=dict(I='iron_ingot',C='copper_ingot',G='glass_pane',R='redstone',P='piston',B='iron_block',L='lightning_rod')
    put(data/('recipe/'+name+'.json'),{'type':'minecraft:crafting_shaped','pattern':recipe,'key':{k:{'item':'minecraft:'+v} for k,v in keys.items() if k in ''.join(recipe)},'result':{'id':rid,'count':4 if i==0 else 1}})
pickaxe=root/'data/minecraft/tags/block/mineable/pickaxe.json'
existing=json.loads(pickaxe.read_text())['values'] if pickaxe.exists() else []
put(pickaxe,{'replace':False,'values':['tsugeology:'+s for s in names]+[k for k in existing if not k.startswith('tsugeology:gs_')]})
for loc,titles in [('ru_ru',['Рама','Вибратор','Контроллер','Магнитометр','Индукционный модуль','Гравиметр','Измерительная мачта']),('en_us',['Frame','Shaker','Controller','Magnetometer','Induction module','Gravimeter','Survey mast'])]:
    path=assets/'lang'/(loc+'.json');lang=json.loads(path.read_text());lang.update({'block.tsugeology.'+n:('ГС-1' if loc=='ru_ru' else 'GS-1')+' · '+v for n,v in zip(names,titles)});put(path,lang)
