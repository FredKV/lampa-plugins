#include "icons.h"
#include <math.h>

/* Union Jack at a point (u,v) of a w*h flag; returns 0xRRGGBB.
   Simplified for tiny icons: red diagonals are centred on the white ones. */
static uint32_t union_jack(double u, double v, double w, double h, int tiny) {
    double s = h / 12.0;                                  /* unit = 1/12 of the height */
    double dx = fabs(u - w / 2), dy = fabs(v - h / 2);
    if (dx <= 1.2 * s || dy <= 1.2 * s) return 0xC8102E; /* red cross */
    if (dx <= (tiny ? 1.9 : 2.0) * s || dy <= (tiny ? 1.9 : 2.0) * s) return 0xFFFFFF; /* its white border */
    double diag = sqrt(w * w + h * h);
    double d = fmin(fabs(u * h - v * w), fabs((w - u) * h - v * w)) / diag;
    if (!tiny && d <= 0.55 * s) return 0xC8102E;          /* red saltire (dropped at 16 px: it turns pink) */
    if (d <= (tiny ? 1.1 : 1.5) * s) return 0xFFFFFF;                   /* white saltire */
    return 0x012169;                                      /* blue field */
}

static uint32_t flag_rgb(int kind, double u, double v, double w, double h) {
    if (kind == FLAG_EN) return union_jack(u, v, w, h, w < 22);
    if (v < h / 2) return kind == FLAG_UA ? 0x0057B7 : 0x8A8A8A;
    return kind == FLAG_UA ? 0xFFD700 : 0xC8C8C8;
}

void draw_flag(uint32_t *px, int sz, int kind) {
    int m = sz / 8;                       /* transparent margin above and below */
    double w = sz, h = sz - 2 * m;
    const int N = 4;                      /* 4x4 supersampling for smooth edges */
    for (int y = 0; y < sz; y++) for (int x = 0; x < sz; x++) {
        if (y < m || y >= sz - m) { px[y * sz + x] = 0; continue; }
        unsigned r = 0, g = 0, b = 0;
        for (int j = 0; j < N; j++) for (int i = 0; i < N; i++) {
            uint32_t c = flag_rgb(kind, x + (i + 0.5) / N, y - m + (j + 0.5) / N, w, h);
            r += c >> 16 & 255; g += c >> 8 & 255; b += c & 255;
        }
        px[y * sz + x] = 0xFF000000u | (r / (N * N)) << 16 | (g / (N * N)) << 8 | (b / (N * N));
    }
}
