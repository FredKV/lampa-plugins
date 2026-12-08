#ifndef LS_ICONS_H
#define LS_ICONS_H
#include <stdint.h>
enum { FLAG_UA = 0, FLAG_EN = 1, FLAG_OFF = 2 };
/* Fills sz*sz pixels (0xAARRGGBB, top-down) with a small flag icon. */
void draw_flag(uint32_t *px, int sz, int kind);
#endif
