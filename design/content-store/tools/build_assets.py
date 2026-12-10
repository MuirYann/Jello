from pathlib import Path
import base64, json, math, random

ROOT = Path(__file__).resolve().parents[1]
REPO = ROOT.parents[1]
FONT = REPO / 'src/main/resources/assets/minecraft/com/mentalfrostbyte/gui/resources/font'
ROOT.mkdir(parents=True, exist_ok=True)

def data_uri(raw, mime):
    return 'data:' + mime + ';base64,' + base64.b64encode(raw).decode('ascii')

def artwork(kind=0, backdrop=False):
    rng = random.Random(31 + kind)
    palettes = [
        dict(sky='#17283e', far='#233d54', stone=('#d0dce3','#8299ac','#586d83'), land=('#6f9a91','#456861','#354f54'), glow='#88c8f5'),
        dict(sky='#1d302f', far='#2b4643', stone=('#c8d7c8','#849b89','#597465'), land=('#8aa27c','#526e55','#354e45'), glow='#c1d8ae'),
        dict(sky='#302b32', far='#4b3d46', stone=('#e2c5af','#b18c7b','#7a666a'), land=('#a29b86','#776d62','#544f50'), glow='#e7bea1')
    ]
    p = palettes[kind % 3]
    out = [f'<svg xmlns="http://www.w3.org/2000/svg" width="1600" height="900" viewBox="0 0 1600 900"><defs><linearGradient id="sky" x2="0" y2="1"><stop stop-color="{p["sky"]}"/><stop offset="1" stop-color="{p["far"]}"/></linearGradient><linearGradient id="fog" x2="0" y2="1"><stop stop-color="{p["far"]}" stop-opacity="0"/><stop offset="1" stop-color="{p["far"]}" stop-opacity=".65"/></linearGradient></defs><path fill="url(#sky)" d="M0 0h1600v900H0z"/>']
    # Square stars and a block moon keep the artwork recognisably voxel based.
    for _ in range(54):
        x, y, s = rng.randrange(30,1580), rng.randrange(30,440), rng.choice([2,2,3,4])
        out.append(f'<rect x="{x}" y="{y}" width="{s}" height="{s}" fill="#dde8ec" opacity="{rng.uniform(.12,.52):.2f}"/>')
    out.append(f'<path d="M1250 98h62v62h-62z M1240 110h82v38h-82z" fill="{p["glow"]}" opacity=".6"/>')
    out.append(f'<path d="M0 560h90v-50h90v-100h80v70h100v-120h85v60h95v120h125v-85h80v-80h100v110h90v-40h130v-80h120v120h110v-45h80v45h125v-100h100v170H0z" fill="{p["far"]}" opacity=".55"/>')
    out.append('<path d="M0 710h130v-80h130v40h130v-110h130v100h190v-70h100v100h170v-90h100v60h150v-75h130v85h240v230H0z" fill="#111f2c" opacity=".28"/>')
    cubes = {}
    unit = 28 if not backdrop else 38
    cx, cy = (1060, 430) if not backdrop else (800, 535)
    def add(x,y,z,palette):
        cubes[(x,y,z)] = palette
    for x in range(-8,9):
        for y in range(-7,8):
            r = (x/8.7)**2 + (y/7.8)**2
            if r > .97 + rng.uniform(-.09,.09):
                continue
            top = max(0, round(2.8 - r*2 + math.sin(x*.64)*.65 + math.cos(y*.7)*.6))
            bottom = -max(1,round((1-r)*5.4 + rng.uniform(-.7,.7)))
            for z in range(bottom,top+1):
                if z == top:
                    pal = p['land']
                else:
                    pal = ('#6a7d86','#435566','#344656') if kind == 0 else (('#69796c','#45594c','#34473f') if kind == 1 else ('#8b807c','#65585b','#49454d'))
                add(x,y,z,pal)
    # An open stone arch, a stairway, and small spruce trees.
    stone = p['stone']
    for x in [-4,-3,3,4]:
        for z in range(3,11):
            for y in [-3,-2]:
                add(x,y,z,stone)
    for x in range(-3,4):
        for y in [-3,-2]:
            for z in [10,11]:
                add(x,y,z,stone)
    for x in [-2,-1,0,1,2]:
        add(x,-2,12,stone)
    for y in range(-1,7):
        z = max(1,4-(y//2))
        for x in [-1,0,1]:
            add(x,y,z,stone)
    for tx,ty in [(6,0),(-6,-1),(4,5),(-4,4)]:
        for z in range(3,7):
            add(tx,ty,z,('#a8957c','#6c665d','#514f4a'))
        leaf = ('#6b9289','#3f6866','#2c4e50') if kind == 0 else (('#7a9674','#486b50','#325140') if kind == 1 else ('#a29682','#766e63','#545554'))
        for z,spread in [(6,1),(7,1),(8,0)]:
            for dx in range(-spread,spread+1):
                for dy in range(-spread,spread+1):
                    if abs(dx)+abs(dy)<=spread+1:
                        add(tx+dx,ty+dy,z,leaf)
    def xy(x,y,z):
        return cx+(x-y)*unit, cy+(x+y)*unit*.5-z*unit
    def pts(items):
        return ' '.join(f'{a:.1f},{b:.1f}' for a,b in items)
    for (x,y,z),pal in sorted(cubes.items(),key=lambda item:(sum(item[0][:2])+item[0][2]*.25,item[0][2])):
        a,b,c,d = xy(x,y,z+1),xy(x+1,y,z+1),xy(x+1,y+1,z+1),xy(x,y+1,z+1)
        e,f,g = xy(x+1,y,z),xy(x+1,y+1,z),xy(x,y+1,z)
        out.append(f'<polygon points="{pts([b,c,f,e])}" fill="{pal[2]}"/><polygon points="{pts([d,c,f,g])}" fill="{pal[1]}"/><polygon points="{pts([a,b,c,d])}" fill="{pal[0]}"/>')
    out.append('<path fill="url(#fog)" d="M0 700h1600v200H0z"/></svg>')
    return ''.join(out)

assets = {
    'LIGHT_FONT': data_uri((FONT/'helvetica-neue-light.ttf').read_bytes(),'font/ttf'),
    'MEDIUM_FONT': data_uri((FONT/'helvetica-neue medium.ttf').read_bytes(),'font/ttf'),
    'REGULAR_FONT': data_uri((FONT/'SF-UI-Display-Regular.ttf').read_bytes(),'font/ttf'),
    'ART_ESSENTIALS': data_uri(artwork(0).encode(),'image/svg+xml'),
    'ART_FOREST': data_uri(artwork(1).encode(),'image/svg+xml'),
    'ART_DUSK': data_uri(artwork(2).encode(),'image/svg+xml'),
    'GAME_BACKGROUND': data_uri(artwork(1,True).encode(),'image/svg+xml'),
}
source = ROOT/'prototype.template.html'
output = ROOT/'jello-content-store.html'
html = source.read_text(encoding='utf-8')
for key,value in assets.items():
    html = html.replace('__'+key+'__',value)
remaining = [key for key in assets if '__'+key+'__' in html]
assert not remaining, remaining
output.write_text(html,encoding='utf-8')
print(json.dumps({'output':str(output),'bytes':output.stat().st_size,'artwork':'original procedural voxel illustrations','fonts':'existing project assets'},ensure_ascii=False))
