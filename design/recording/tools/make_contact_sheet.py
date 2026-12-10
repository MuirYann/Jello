from pathlib import Path
from PIL import Image, ImageDraw, ImageFont
import json

ROOT = Path(__file__).resolve().parents[1]
PANELS = [
    ('01  RECORDINGS', 'jello-recording-list.png'),
    ('02  EXPORT SETTINGS', 'jello-recording-settings.png'),
    ('03  DEMO EXPORT PROGRESS', 'jello-recording-exporting.png'),
    ('04  FULLSCREEN EDITOR', 'jello-recording-editor.png'),
    ('05  CONTENT STORE / SHARED SHELL', 'jello-recording-store.png'),
    ('06  HIDE UI / ONLY BACK + ENABLE UI', 'jello-recording-editor-hidden.png'),
]
missing = [name for _, name in PANELS if not (ROOT / name).is_file()]
if missing:
    raise SystemExit('Browser screenshots must be generated first: ' + ', '.join(missing))
try:
    label_font = ImageFont.truetype('C:/Windows/Fonts/segoeui.ttf', 20)
    small_font = ImageFont.truetype('C:/Windows/Fonts/segoeui.ttf', 15)
    title_font = ImageFont.truetype('C:/Windows/Fonts/segoeuil.ttf', 33)
except OSError:
    label_font = small_font = title_font = ImageFont.load_default()

# This is the requested review deliverable, not an image-inspection thumbnail.
margin, gap, tile_w, tile_h, caption_h = 28, 24, 720, 450, 47
sheet_w = margin * 2 + tile_w * 2 + gap
sheet_h = 110 + 3 * (tile_h + caption_h) + 2 * gap + margin
sheet = Image.new('RGB', (sheet_w, sheet_h), '#111317')
draw = ImageDraw.Draw(sheet)
draw.text((margin, 22), 'Jello / Recording studio', font=title_font, fill='#F1F2F5')
draw.text((margin, 67), 'OFFLINE INTERACTIVE DESIGN  /  DEMO RECORDINGS, STILL ARTWORK & SIMULATED EXPORT', font=small_font, fill='#8C96A4')
sizes = {}
for index, (label, filename) in enumerate(PANELS):
    image = Image.open(ROOT / filename)
    image.verify()
    image = Image.open(ROOT / filename).convert('RGB')
    sizes[filename] = list(image.size)
    assert image.size == (1440, 900), (filename, image.size)
    x = margin + (index % 2) * (tile_w + gap)
    y = 110 + (index // 2) * (tile_h + caption_h + gap)
    sheet.paste(image.resize((tile_w, tile_h), Image.Resampling.LANCZOS), (x, y))
    draw.rounded_rectangle((x, y + tile_h + 12, x + 3, y + tile_h + 28), radius=1, fill='#29A6FF')
    draw.text((x + 12, y + tile_h + 9), label, font=label_font, fill='#B0B6C0')
output = ROOT / 'jello-recording-contact-sheet.png'
sheet.save(output, optimize=True)
print(json.dumps({'output': str(output), 'size': list(sheet.size), 'sourceDimensions': sizes}))
