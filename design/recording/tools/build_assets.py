from pathlib import Path
import re
import json

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT.parent / 'content-store' / 'jello-content-store.html'
html = SOURCE.read_text(encoding='utf-8')
fonts = re.findall(r"@font-face\{[^\n]*?src:url\('([^']+)'\)", html)
assert len(fonts) == 3, 'Expected three embedded project fonts in existing Content Store.'
assets = dict(zip(['LIGHT_FONT', 'MEDIUM_FONT', 'REGULAR_FONT'], fonts))
for key, css in [('ART_ESSENTIALS', '--art1'), ('ART_FOREST', '--art2'), ('ART_DUSK', '--art3')]:
    match = re.search(re.escape(css) + r":url\('([^']+)'\)", html)
    assert match, key
    assets[key] = match[1]
match = re.search(r"\.game\{[^}]*background-image:url\('([^']+)'\)", html)
assert match, 'Existing original voxel background missing.'
assets['GAME_BACKGROUND'] = match[1]
source = (ROOT / 'prototype.template.html').read_text(encoding='utf-8')
for key, value in assets.items():
    source = source.replace('__' + key + '__', value)
assert not re.search(r'__[A-Z_]+__', source), 'Unreplaced asset placeholder.'
output = ROOT / 'jello-recording.html'
output.write_text(source, encoding='utf-8')
print(json.dumps({'output': str(output), 'bytes': output.stat().st_size,
                  'assets': 'Three existing project fonts, three original voxel covers and one original voxel world background copied verbatim from Content Store data URIs.',
                  'networkDependencies': 0}, ensure_ascii=False))
