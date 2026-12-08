"""Writes res/app.ico ("UA" tile, 16/32/48 px) using the drawing code from src/icons.c.
Usage: python3 tools/make_icon.py  (needs gcc)."""
import struct, os, subprocess, tempfile
root = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..')
src = '#include "icons.h"\n#include <stdio.h>\nint main(int c,char**v){int sz=0;sscanf(v[1],"%d",&sz);' \
      'static uint32_t px[64*64];draw_label(px,sz,ICON_UA,1);fwrite(px,4,sz*sz,stdout);return 0;}\n'
d = tempfile.mkdtemp(); exe = os.path.join(d, 'draw')
open(os.path.join(d, 'm.c'), 'w').write(src)
subprocess.check_call(['gcc', '-O2', '-I', os.path.join(root, 'src'), '-o', exe, os.path.join(d, 'm.c'),
                       os.path.join(root, 'src', 'icons.c'), '-lm'])
def entry(sz):
    px = subprocess.run([exe, str(sz)], capture_output=True, check=True).stdout
    rows = [px[y * sz * 4:(y + 1) * sz * 4] for y in range(sz)][::-1]       # BGRA, bottom-up
    hdr = struct.pack('<IiiHHIIiiII', 40, sz, sz * 2, 1, 32, 0, 0, 0, 0, 0, 0)
    return hdr + b''.join(rows) + b'\0' * (((sz + 31) // 32) * 4 * sz)
sizes = [16, 32, 48]; imgs = [entry(s) for s in sizes]
out = struct.pack('<HHH', 0, 1, len(sizes)); off = 6 + 16 * len(sizes)
for s, img in zip(sizes, imgs):
    out += struct.pack('<BBBBHHII', s, s, 0, 0, 1, 32, len(img), off); off += len(img)
open(os.path.join(root, 'res', 'app.ico'), 'wb').write(out + b''.join(imgs))
print('res/app.ico written')
