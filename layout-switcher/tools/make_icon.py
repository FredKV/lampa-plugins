"""Writes res/app.ico: the Ukrainian flag (16/32/48 px, 32-bit)."""
import struct, os
def bmp(sz):
    m = sz // 8
    rows = []
    for y in range(sz - 1, -1, -1):  # bottom-up
        row = b''
        for x in range(sz):
            if y < m or y >= sz - m: row += b'\0\0\0\0'
            elif y < sz // 2: row += bytes((0xB7, 0x57, 0x00, 0xFF))
            else: row += bytes((0x00, 0xD7, 0xFF, 0xFF))
        rows.append(row)
    hdr = struct.pack('<IiiHHIIiiII', 40, sz, sz * 2, 1, 32, 0, 0, 0, 0, 0, 0)
    mask = b'\0' * (((sz + 31) // 32) * 4 * sz)
    return hdr + b''.join(rows) + mask
sizes = [16, 32, 48]; imgs = [bmp(s) for s in sizes]
out = struct.pack('<HHH', 0, 1, len(sizes)); off = 6 + 16 * len(sizes)
for s, d in zip(sizes, imgs):
    out += struct.pack('<BBBBHHII', s, s, 0, 0, 1, 32, len(d), off); off += len(d)
out += b''.join(imgs)
open(os.path.join(os.path.dirname(__file__), '..', 'res', 'app.ico'), 'wb').write(out)
