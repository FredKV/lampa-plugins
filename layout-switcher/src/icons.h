#ifndef LS_ICONS_H
#define LS_ICONS_H
#include <stdint.h>
enum { ICON_UA = 0, ICON_EN = 1 };
/* Fills sz*sz pixels (0xAARRGGBB, top-down): "UA" / "EN" on a yellow tile (grey when paused). */
void draw_label(uint32_t *px, int sz, int lang, int enabled);
#endif
