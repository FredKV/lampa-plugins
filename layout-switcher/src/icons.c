#include "icons.h"

/* Pixel font designed for a 16x16 tile (6x9 per letter, 2 px strokes) and scaled for larger icons. */
static const char *GLYPH_U[9] = { "##..##","##..##","##..##","##..##","##..##","##..##","##..##","######",".####." };
static const char *GLYPH_A[9] = { ".####.","######","##..##","##..##","######","######","##..##","##..##","##..##" };
static const char *GLYPH_E[9] = { "######","######","##....","##....","#####.","##....","##....","######","######" };
static const char *GLYPH_N[9] = { "##..##","###.##","###.##","######","######","##.###","##.###","##..##","##..##" };

#define GW 6
#define GH 9
#define GX0 1      /* left of the first letter in the 16-grid */
#define GGAP 2     /* gap between letters */
#define GY0 4      /* top of the letters */

static int on_text(const char *const *a, const char *const *b, double gx, double gy) {
    int y = (int)(gy - GY0);
    if (gy < GY0 || y >= GH) return 0;
    if (gx >= GX0 && gx < GX0 + GW) return a[y][(int)(gx - GX0)] == '#';
    double x2 = GX0 + GW + GGAP;
    if (gx >= x2 && gx < x2 + GW) return b[y][(int)(gx - x2)] == '#';
    return 0;
}

void draw_label(uint32_t *px, int sz, int lang, int enabled) {
    const char *const *g1 = lang == ICON_EN ? GLYPH_E : GLYPH_U;
    const char *const *g2 = lang == ICON_EN ? GLYPH_N : GLYPH_A;
    uint32_t bg = enabled ? 0xFFD700 : 0xB4B4B4, fg = enabled ? 0x141414 : 0x4A4A4A;
    const double rad = 3.0;                      /* rounded corners, in 16-grid units */
    const int N = 4;                             /* 4x4 supersampling */
    for (int y = 0; y < sz; y++) for (int x = 0; x < sz; x++) {
        unsigned r = 0, g = 0, b = 0, cover = 0;
        for (int j = 0; j < N; j++) for (int i = 0; i < N; i++) {
            double gx = (x + (i + 0.5) / N) * 16.0 / sz, gy = (y + (j + 0.5) / N) * 16.0 / sz;
            double cx = gx < rad ? rad : gx > 16 - rad ? 16 - rad : gx;
            double cy = gy < rad ? rad : gy > 16 - rad ? 16 - rad : gy;
            if ((gx - cx) * (gx - cx) + (gy - cy) * (gy - cy) > rad * rad) continue;   /* corner */
            uint32_t c = on_text(g1, g2, gx, gy) ? fg : bg;
            r += c >> 16 & 255; g += c >> 8 & 255; b += c & 255; cover++;
        }
        /* straight (non-premultiplied) colour, alpha = covered share of the pixel */
        px[y * sz + x] = cover ? ((cover * 255 / (N * N)) << 24 | (r / cover) << 16 | (g / cover) << 8 | (b / cover)) : 0;
    }
}
