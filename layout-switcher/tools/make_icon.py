"""Writes res/app.ico: "UA" on a teal rounded tile (16..256 px), drawn smooth with Pillow.
The tray icon itself is drawn at run time by ui_tile_icon() in src/ui.c."""
import io, os, struct
from PIL import Image, ImageDraw, ImageFont
TEAL = (0x0E, 0x7C, 0x7B, 255)
FONT = '/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'
root = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..')

def tile(sz):
    k = 8; S = sz * k
    im = Image.new('RGBA', (S, S), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    d.rounded_rectangle((0, 0, S - 1, S - 1), radius=int(S * 0.22), fill=TEAL)
    f = ImageFont.truetype(FONT, int(S * 0.5))
    l, t, r, b = d.textbbox((0, 0), 'UA', font=f)
    scale = min(S * 0.80 / (r - l), S * 0.50 / (b - t), 1.0)
    f = ImageFont.truetype(FONT, int(S * 0.5 * scale))
    l, t, r, b = d.textbbox((0, 0), 'UA', font=f)
    d.text(((S - (r - l)) / 2 - l, (S - (b - t)) / 2 - t), 'UA', font=f, fill=(255, 255, 255, 255))
    return im.resize((sz, sz), Image.LANCZOS)

def bmp_entry(im):
    sz = im.size[0]
    px = im.tobytes('raw', 'BGRA')
    rows = [px[y * sz * 4:(y + 1) * sz * 4] for y in range(sz)][::-1]
    hdr = struct.pack('<IiiHHIIiiII', 40, sz, sz * 2, 1, 32, 0, 0, 0, 0, 0, 0)
    return hdr + b''.join(rows) + b'\0' * (((sz + 31) // 32) * 4 * sz)

def png_entry(im):
    b = io.BytesIO(); im.save(b, 'PNG'); return b.getvalue()

sizes = [16, 20, 24, 32, 40, 48, 64, 256]
imgs = [png_entry(tile(s)) if s == 256 else bmp_entry(tile(s)) for s in sizes]
out = struct.pack('<HHH', 0, 1, len(sizes)); off = 6 + 16 * len(sizes)
for s, d in zip(sizes, imgs):
    out += struct.pack('<BBBBHHII', s % 256, s % 256, 0, 0, 1, 32, len(d), off); off += len(d)
open(os.path.join(root, 'res', 'app.ico'), 'wb').write(out + b''.join(imgs))
tile(256).save('/tmp/claude-0/s/895976911769/scratchpad/app_icon_256.png')
print('res/app.ico written')
