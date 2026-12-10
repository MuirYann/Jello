"""Rasterise the original design-study voxel artwork for the native Minecraft UI."""
from pathlib import Path
from PIL import Image, ImageDraw
import ast, math, random, re, xml.etree.ElementTree as ET

repo = Path(__file__).resolve().parents[1]
source = repo / 'design/content-store/tools/build_assets.py'
module = ast.parse(source.read_text(encoding='utf-8'))
art_function = next(node for node in module.body if isinstance(node, ast.FunctionDef) and node.name == 'artwork')
namespace = {'random':random, 'math':math}
exec(compile(ast.Module(body=[art_function],type_ignores=[]),str(source),'exec'),namespace)
output = repo / 'src/main/resources/assets/minecraft/com/mentalfrostbyte/gui/resources/store'
output.mkdir(parents=True,exist_ok=True)

def rgb(value): return tuple(int(value[i:i+2],16) for i in (1,3,5))
def path_polygons(value):
    tokens = re.findall(r'[MmHhVvZz]|-?\d+(?:\.\d+)?',value)
    polygons=[]; points=[]; x=y=0; i=0
    while i<len(tokens):
        command=tokens[i]; i+=1
        if command in 'Mm':
            if points: polygons.append(points)
            x,y=float(tokens[i]),float(tokens[i+1]); i+=2; points=[(x,y)]
        elif command in 'hHvV':
            n=float(tokens[i]);i+=1
            if command=='h': x+=n
            elif command=='H': x=n
            elif command=='v': y+=n
            else: y=n
            points.append((x,y))
        elif command in 'Zz':
            if points: polygons.append(points);points=[]
    if points: polygons.append(points)
    return polygons

for index,name in enumerate(['essentials','forest','dusk']):
    svg=ET.fromstring(namespace['artwork'](index))
    ns={'s':'http://www.w3.org/2000/svg'}
    stops=svg.findall('.//s:linearGradient[@id="sky"]/s:stop',ns)
    a,b=rgb(stops[0].get('stop-color')),rgb(stops[1].get('stop-color'))
    image=Image.new('RGBA',(1600,900));draw=ImageDraw.Draw(image)
    for y in range(900):
        t=y/899
        draw.line((0,y,1599,y),fill=tuple(round(a[c]*(1-t)+b[c]*t) for c in range(3))+(255,))
    for element in svg:
        tag=element.tag.rsplit('}',1)[-1]
        fill=element.get('fill','')
        if tag=='defs' or fill.startswith('url('):continue
        alpha=round(float(element.get('opacity','1'))*255)
        layer=Image.new('RGBA',image.size); pen=ImageDraw.Draw(layer)
        color=rgb(fill)+(alpha,)
        if tag=='polygon':
            coords=[tuple(map(float,p.split(','))) for p in element.get('points').split()]
            pen.polygon(coords,fill=color)
        elif tag=='rect':
            x,y,w,h=[float(element.get(key,0)) for key in ['x','y','width','height']]
            pen.rectangle((x,y,x+w,y+h),fill=color)
        elif tag=='path':
            for polygon in path_polygons(element.get('d','')):pen.polygon(polygon,fill=color)
        image=Image.alpha_composite(image,layer)
    # Text protection lives in the image, while every window panel stays fully opaque.
    shade=Image.new('RGBA',image.size); pen=ImageDraw.Draw(shade)
    for y in range(900):
        t=max(0,min(1,(y-330)/570))
        pen.line((0,y,1599,y),fill=(5,12,22,round(222*t**1.35)))
    image=Image.alpha_composite(image,shade).convert('RGB')
    image.save(output/(name+'.png'),optimize=True)
    print(name, image.size, (output/(name+'.png')).stat().st_size)
