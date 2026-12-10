from pathlib import Path
import ast, re, xml.etree.ElementTree as ET
from PIL import Image

root = Path(__file__).resolve().parents[1]
source = (root / 'prototype.template.html').read_text(encoding='utf-8')
ast.parse((root / 'tools/build_assets.py').read_text(encoding='utf-8'))
icons = source[source.index('<svg style='):]
icons = icons[:icons.index('</svg>') + 6]
ET.fromstring(icons)
html = (root / 'jello-content-store.html').read_text(encoding='utf-8')
assert not re.search(r'__[A-Z_]+__', html), 'Unexpanded build token'
assert 'backdrop-filter:' not in source, 'Unexpected blur style'
# Ensure the final screenshots are decodable, correctly sized images.
for name, size in [('jello-content-store.png', (1600, 1200)), ('jello-content-store-details.png', (1600, 1200)), ('jello-content-store-compact.png', (1440, 900))]:
    with Image.open(root/name) as image:
        assert image.size == size, (name, image.size)
        image.verify()
# Check local Markdown link destinations, including source references with a line suffix.
spec = (root/'jello-content-store-spec.md').read_text(encoding='utf-8')
links = re.findall(r'\]\(<([^>]+)>\)', spec)
for link in links:
    target = re.sub(r':\d+$', '', link)
    assert (root/target).exists(), target

def luminance(hex_color):
    rgb = [int(hex_color[i:i+2], 16)/255 for i in (1,3,5)]
    channels = [x/12.92 if x <= .04045 else ((x+.055)/1.055)**2.4 for x in rgb]
    return sum(a*b for a,b in zip(channels, [.2126,.7152,.0722]))

def contrast(a, b):
    values = sorted([luminance(a),luminance(b)])
    return round((values[1]+.05)/(values[0]+.05),2)

print('Valid: icon SVG, build source, embedded assets, 3 screenshots, all', len(links), 'specification links.')
print('Contrast primary button ink:', contrast('#29A6FF','#071928'))
print('Contrast secondary text:', contrast('#B0B6C0','#14161A'))
print('Deliverables:', [(name, (root/name).stat().st_size) for name in ['jello-content-store.html','jello-content-store.png','jello-content-store-spec.md']])
