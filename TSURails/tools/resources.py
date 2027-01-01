"""Generate directional models, blockstates and markings. Other resources are static."""
from itertools import product
import json
from pathlib import Path
import struct
import zlib
from shutil import copyfile

ROOT = Path(__file__).resolve().parents[1] / 'src/main/resources/assets/tsurails'
ARROW = ('.#**#.', '.#^^#.', '#^^^^#', '^#^^#^', '.#^^#.', '.#^^#.', '.#^^#.', '..##..')
COLORS = {'*': (255,252,205), '^': (255,234,130), '#': (56,45,34)}


def marking(count, green):
    pixels = bytearray(16*16*4)
    def draw(x, y, rows, colors):
        for dy, row in enumerate(rows):
            for dx, c in enumerate(row):
                if c != '.':
                    i = ((y+dy)*16+x+dx)*4
                    pixels[i:i+4] = bytes((*colors[c], 255))
    draw(5, 2, ARROW, COLORS)
    light = {'o': (36,117,76), '*': (140,255,190)} if green else {'o': (121,34,59), '*': (255,145,159)}
    for x in (5,9)[:count]:
        draw(x, 10, ('.o.', 'o*o', '.o.'), light)
    def chunk(tag, data):
        return struct.pack('>I',len(data))+tag+data+struct.pack('>I',zlib.crc32(tag+data))
    lines = b''.join(b'\0'+pixels[i:i+64] for i in range(0,len(pixels),64))
    return (b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>IIBBBBB',16,16,8,6,0,0,0))
            +chunk(b'IDAT',zlib.compress(lines))+chunk(b'IEND',b''))


def obj(path, value):
    (ROOT / (path+'.json')).write_text(json.dumps(value,indent=2)+'\n',encoding='utf-8')


def plane(y, texture, *sides):
    return {'from':[0,y,0], 'to':[16,y,16], 'faces':{
        side:{'uv':[0,0,16,16] if side=='up' else [0,16,16,0], 'texture':'#'+texture}
        for side in sides}}


def generate():
    # Separate the marking from each side of the base to avoid coplanar faces.
    obj('models/block/marked_rail', {'render_type':'minecraft:cutout','ambientocclusion':False,
        'textures':{'particle':'#rail'}, 'elements':[plane(1,'rail','up','down'),
        plane(1.02,'mark','up'),plane(.98,'mark','down')]})
    for count, kind in enumerate(('one_way','signal','chain_signal')):
        lights = (False,True) if count else (False,)
        for lit in lights:
            mark = f'mark_{count}'+('_green' if lit else '')
            (ROOT/f'textures/block/{mark}.png').write_bytes(marking(count,lit))
        for boost in (False,True):
            name = kind+('_boost' if boost else '')
            base = 'minecraft:block/'+('powered_rail' if boost else 'rail')
            obj('models/item/'+name, {'parent':'minecraft:item/generated',
                'textures':{'layer0':base,'layer1':f'tsurails:block/mark_{count}'}})
            variants = {}
            for lit, powered in product(lights, (False,True) if boost else (False,)):
                color = '_green' if lit else ''
                model = name+color+('_powered' if powered else '')
                obj('models/block/'+model, {'parent':'tsurails:block/marked_rail',
                    'textures':{'rail':base+('_on' if powered else ''),'mark':f'tsurails:block/mark_{count}'+color}})
                for i, face in enumerate(('north','east','south','west')):
                    key = 'facing='+face
                    if count: key += ',lit='+str(lit).lower()
                    if boost: key += ',powered='+str(powered).lower()
                    variants[key] = {'model':'tsurails:block/'+model,'y':90*i}
            obj('blockstates/'+name, {'variants':variants})
    for suffix in ('','_powered'):
        file = 'junction_boost'+suffix+'.png'
        copyfile(Path(__file__).parent/'junction-step-curves'/file, ROOT/'textures/block'/file)


if __name__ == '__main__':
    generate()
