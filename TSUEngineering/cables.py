import json

messages={
    'start':('Select end • Shift: remove • Shift in air: cancel','Выбери конец • Shift: снять • Shift в воздух: отмена'),
    'cancel':('Cancelled','Отмена'),
    'lost':('Endpoint unavailable • Shift in air: cancel','Узел недоступен • Shift в воздух: отмена'),
    'range':('Maximum distance: 24 m','Дальность до 24 м'),
    'denied':('Unavailable or protected','Недоступно или запрещено'),
    'removed':('Removed','Снято'),
    'absent':('No cable here','Нет линии'),
    'duplicate':('Already connected','Уже соединено'),
    'full':('No free connections','Нет места'),
    'obstacle':('Obstacle: %s','Препятствие: %s'),
    'need':('Requires %s m','Нужно %s м'),
    'mounted':('Connected: %s m','Соединено: %s м'),
    'preview':('%s m / %s m','%s м / %s м'),
    'summary':('Lines %s/%s • Nodes %s • %s m%s','Линии %s/%s • Узлы %s • %s м%s'),
    'limit':(' • limit, partial',' • лимит, неполные данные'),
    'partial':(' • partial',' • часть сети'),
    'complete':('',''),
    'faults':('Faulty spans: %s (first 5 shown)','Проблемных пролётов: %s (показано до 5)'),
    'missing':('%s → %s: missing endpoint at %s','%s → %s: нет узла в %s'),
    'unavailable':('%s → %s: unavailable at %s','%s → %s: недоступно в %s'),
    'blocked':('%s → %s: obstacle at %s','%s → %s: препятствие в %s'),
}

def generate(out):
    def put(path,data):
        f=out/(path+'.json')
        f.parent.mkdir(parents=True,exist_ok=True)
        f.write_text(json.dumps(data,ensure_ascii=False))
    base='assets/tsuengineering/'
    names={'data_port':('Data port','Информационный порт'),'junction':('Junction box','Соединительная коробка'),
           'cable_clip':('Cable bracket','Крепление кабеля'),'data_cable':('Data cable (m)','Бухта кабеля (м)')}
    for i,lang in enumerate(('en_us','ru_ru')):
        path=base+'lang/'+lang
        obj=json.loads((out/(path+'.json')).read_text())
        for k,v in names.items():
            obj[('item' if k=='data_cable' else 'block')+'.tsuengineering.'+k]=v[i]
        for k,v in messages.items():
            assert v[0].count('%s')==v[1].count('%s')
            obj['wire.tsuengineering.'+k]=v[i]
        put(path,obj)
    put(base+'models/item/data_cable',{'parent':'minecraft:item/generated','textures':{'layer0':'minecraft:item/string'}})
    mine='data/minecraft/tags/block/mineable/pickaxe'
    tags=json.loads((out/(mine+'.json')).read_text())
    for k in ('data_port','junction','cable_clip'):
        key='tsuengineering:'+k
        model='tsuengineering:block/'+k
        tags['values'].append(key)
        faces=('up','down','north','east','south','west')
        def box(a,b,t):
            return {'from':a,'to':b,'faces':{f:{'texture':'#'+t} for f in faces}}
        if k=='data_port':
            body=[box([0,0,0],[16,16,16],'metal'),box([5,16,5],[11,20,11],'blue')]
            variants={'':{'model':model}}
        else:
            r=5 if k=='junction' else 2
            body=[box([4,0,4],[12,2,12],'metal'),box([7,2,7],[9,6,9],'metal'),
                  box([8-r,5,8-r],[8+r,11,8+r],'blue' if r==2 else 'orange')]
            variants={'facing='+f:{'model':model,'x':x,'y':y} for f,x,y in zip(faces,[0,180,90,90,90,90],[0,0,0,90,180,270])}
        put(base+'blockstates/'+k,{'variants':variants})
        put(base+'models/block/'+k,{'parent':'minecraft:block/block','textures':{'particle':'#metal','metal':'tsuengineering:block/casing','blue':'minecraft:block/cyan_concrete','orange':'minecraft:block/copper_block'},'elements':body})
        put(base+'models/item/'+k,{'parent':model})
        put('data/tsuengineering/loot_table/blocks/'+k,{'type':'minecraft:block','pools':[{'rolls':1,'entries':[{'type':'minecraft:item','name':key}]}]})
    put(mine,tags)
