/* The program's windows ("Про програму", "Слова-виключення", "Програми-виключення"), the tray menu and its
 * icons. Light Windows 11 look with a teal accent; shapes are drawn with GDI+ (smooth edges),
 * text with GDI (ClearType). Everything is laid out in 96-DPI units and scaled per monitor. */
#define WIN32_LEAN_AND_MEAN
#define COBJMACROS
#include <windows.h>
#include <windowsx.h>
#include <commctrl.h>
#include <objidl.h>
#include <gdiplus.h>
#include <stdio.h>
#include <wchar.h>
#include "app.h"

/* ------------------------------------------------------------------ colours */
#define ARGB_(c)   (0xFF000000u | (c))
#define C_ACC      0x0E7C7B
#define C_ACC_HOV  0x0A6766
#define C_BG       0xF3F3F3
#define C_CARD     0xFFFFFF
#define C_BORDER   0xE3E3E3
#define C_SEP      0xF0F0F0
#define C_TEXT     0x1B1B1B
#define C_GREY     0x5C5C5C
#define C_GREY2    0x6B6B6B
#define C_HOVER    0xF5F5F5
#define C_CLAYTXT  0xB85C3C
#define C_PAUSED   0x8A9099
static COLORREF rgb(DWORD c) { return RGB((c >> 16) & 255, (c >> 8) & 255, c & 255); }

/* ------------------------------------------------------------------ panels */
enum { P_ABOUT, P_WORDS, P_APPS, P_REPL, P_MENU, P_FLY, P_COUNT };
enum { F_BODY, F_SMALL, F_SMALLB, F_H1, F_H2, F_MONO, F_BTN, F_CAPS, F_TILE, F_KBD, F_BOLD, F_MNAME, F_MTILE, F_COUNT };
enum { A_NONE, A_CLOSE, A_ADD, A_DEL, A_TOGGLE, A_OPENFILE, A_CMD, A_FLYOUT };

typedef struct { RECT r; int act, arg; } Hit;
typedef struct Panel Panel;
struct Panel {
    int kind; HWND wnd, edit, edit2; UINT dpi;
    HFONT f[F_COUNT];
    int scroll, maxScroll;
    RECT list;                 /* the scrolling list card, in pixels */
    Hit hits[300]; int nh;
    int hover, pressed;        /* index into hits, -1 = none */
    UiMenu menu; HWND owner; int rounded;   /* P_MENU only */
    int flyRowY;                            /* P_MENU: top of the "Автовиправлення" row */
    int flyKeys;                            /* P_MENU: the keyboard is in the autocorrect panel */
    Panel *parent;                          /* P_FLY: its menu */
};

static HINSTANCE g_inst;
static Panel *g_panels[P_COUNT];
static ULONG_PTR g_gdipToken;
static const WCHAR *PANEL_CLASS = L"NeTaMovaPanel";
static const WCHAR *MENU_CLASS = L"NeTaMovaMenu";

static UINT (WINAPI *pGetDpiForWindow)(HWND);
static BOOL (WINAPI *pAdjustWindowRectExForDpi)(LPRECT, DWORD, BOOL, DWORD, UINT);
static HRESULT (WINAPI *pDwmSetWindowAttribute)(HWND, DWORD, LPCVOID, DWORD);

#define S(v) MulDiv((v), (int)p->dpi, 96)

/* ------------------------------------------------------------------ drawing helpers */
typedef struct { HDC dc; GpGraphics *g; Panel *p; RECT *clip; } Ctx;

static void path_round(GpPath *path, float x, float y, float w, float h, float r) {
    float d = r * 2;
    if (d > w) d = w;
    if (d > h) d = h;
    GdipAddPathArc(path, x, y, d, d, 180, 90);
    GdipAddPathArc(path, x + w - d, y, d, d, 270, 90);
    GdipAddPathArc(path, x + w - d, y + h - d, d, d, 0, 90);
    GdipAddPathArc(path, x, y + h - d, d, d, 90, 90);
    GdipClosePathFigure(path);
}
static void fill_round(Ctx *c, int x, int y, int w, int h, int r, DWORD col) {
    GpPath *path; GpSolidFill *br;
    GdipCreatePath(FillModeAlternate, &path);
    path_round(path, (float)x, (float)y, (float)w, (float)h, (float)r);
    GdipCreateSolidFill(ARGB_(col), &br);
    GdipFillPath(c->g, (GpBrush *)br, path);
    GdipDeleteBrush((GpBrush *)br); GdipDeletePath(path);
}
static void stroke_round(Ctx *c, int x, int y, int w, int h, int r, DWORD col) {
    GpPath *path; GpPen *pen;
    GdipCreatePath(FillModeAlternate, &path);
    path_round(path, x + 0.5f, y + 0.5f, w - 1.0f, h - 1.0f, (float)r);
    GdipCreatePen1(ARGB_(col), 1.0f, UnitPixel, &pen);
    GdipDrawPath(c->g, pen, path);
    GdipDeletePen(pen); GdipDeletePath(path);
}
static void fill_circle(Ctx *c, float cx, float cy, float r, DWORD col) {
    GpSolidFill *br; GdipCreateSolidFill(ARGB_(col), &br);
    GdipFillEllipse(c->g, (GpBrush *)br, cx - r, cy - r, r * 2, r * 2);
    GdipDeleteBrush((GpBrush *)br);
}
static void line(Ctx *c, float x1, float y1, float x2, float y2, DWORD col, float w) {
    GpPen *pen; GdipCreatePen1(ARGB_(col), w, UnitPixel, &pen);
    GdipSetPenStartCap(pen, LineCapRound); GdipSetPenEndCap(pen, LineCapRound);
    GdipDrawLine(c->g, pen, x1, y1, x2, y2);
    GdipDeletePen(pen);
}
static void fill_rect(Ctx *c, int x, int y, int w, int h, DWORD col) {
    GpSolidFill *br; GdipCreateSolidFill(ARGB_(col), &br);
    GdipFillRectangleI(c->g, (GpBrush *)br, x, y, w, h);
    GdipDeleteBrush((GpBrush *)br);
}

/* GDI text on the GDI+ surface. Returns the height used (DT_CALCRECT when calc). */
static int text_ex(Ctx *c, int x, int y, int w, int h, const WCHAR *s, int font, DWORD col, UINT fmt, int calc) {
    HDC dc; GdipGetDC(c->g, &dc);
    int saved = SaveDC(dc);
    if (c->clip) IntersectClipRect(dc, c->clip->left, c->clip->top, c->clip->right, c->clip->bottom);
    SelectObject(dc, c->p->f[font]);
    SetBkMode(dc, TRANSPARENT);
    SetTextColor(dc, rgb(col));
    RECT r = { x, y, x + w, y + h };
    int out = DrawTextW(dc, s, -1, &r, fmt | DT_NOPREFIX | (calc ? DT_CALCRECT : 0));
    RestoreDC(dc, saved);
    GdipReleaseDC(c->g, dc);
    return calc ? r.bottom - r.top : out;
}
static void text(Ctx *c, int x, int y, int w, int h, const WCHAR *s, int font, DWORD col, UINT fmt) {
    text_ex(c, x, y, w, h, s, font, col, fmt, 0);
}
static int text_w(Ctx *c, const WCHAR *s, int font) {
    HDC dc; GdipGetDC(c->g, &dc);
    HGDIOBJ old = SelectObject(dc, c->p->f[font]);
    SIZE sz; GetTextExtentPoint32W(dc, s, (int)wcslen(s), &sz);
    SelectObject(dc, old);
    GdipReleaseDC(c->g, dc);
    return sz.cx;
}

static int add_hit(Panel *p, int x, int y, int w, int h, int act, int arg) {
    if (p->nh >= (int)(sizeof p->hits / sizeof p->hits[0])) return -1;
    Hit *t = &p->hits[p->nh]; SetRect(&t->r, x, y, x + w, y + h); t->act = act; t->arg = arg;
    return p->nh++;
}
/* is the hit that will be added next hovered? (hits are re-added in the same order each paint) */
static int hot_next(Panel *p) { return p->hover == p->nh; }

static void button(Ctx *c, int x, int y, int w, int h, const WCHAR *label, int primary, int act) {
    Panel *p = c->p;
    int hot = hot_next(p);
    if (primary) fill_round(c, x, y, w, h, S(4), hot ? C_ACC_HOV : C_ACC);
    else { fill_round(c, x, y, w, h, S(4), hot ? C_HOVER : 0xFFFFFF); stroke_round(c, x, y, w, h, S(4), 0xCFCFCF); }
    text(c, x, y, w, h, label, F_BTN, primary ? 0xFFFFFF : C_TEXT, DT_CENTER | DT_VCENTER | DT_SINGLELINE);
    add_hit(p, x, y, w, h, act, 0);
}

static void kbd(Ctx *c, int *x, int y, int h, const WCHAR *label) {   /* draws right-to-left */
    Panel *p = c->p;
    int w = text_w(c, label, F_KBD) + S(12);
    *x -= w;
    int bh = S(20), by = y + (h - bh) / 2;
    fill_round(c, *x, by, w, bh, S(4), 0xF0F0F0);
    stroke_round(c, *x, by, w, bh, S(4), 0xD6D6D6);
    text(c, *x, by, w, bh, label, F_KBD, C_TEXT, DT_CENTER | DT_VCENTER | DT_SINGLELINE);
}
static void rtext(Ctx *c, int *x, int y, int h, const WCHAR *s, int font, DWORD col) {
    int w = text_w(c, s, font);
    *x -= w;
    text(c, *x, y, w + 2, h, s, font, col, DT_LEFT | DT_VCENTER | DT_SINGLELINE);
}

static void cross(Ctx *c, int x, int y, int sz, DWORD col) {
    float a = (float)sz * 0.32f, cx = x + sz / 2.0f, cy = y + sz / 2.0f;
    line(c, cx - a, cy - a, cx + a, cy + a, col, 1.4f * c->p->dpi / 96);
    line(c, cx - a, cy + a, cx + a, cy - a, col, 1.4f * c->p->dpi / 96);
}

static void toggle(Ctx *c, int x, int y, int on) {
    Panel *p = c->p;
    int w = S(40), h = S(20);
    if (on) {
        fill_round(c, x, y, w, h, h / 2, hot_next(p) ? C_ACC_HOV : C_ACC);
        fill_circle(c, x + w - h / 2.0f, y + h / 2.0f, S(6), 0xFFFFFF);
    } else {
        fill_round(c, x, y, w, h, h / 2, hot_next(p) ? C_HOVER : 0xFFFFFF);
        stroke_round(c, x, y, w, h, h / 2, 0x8A8A8A);
        fill_circle(c, x + h / 2.0f, y + h / 2.0f, S(6), C_GREY);
    }
}

/* ------------------------------------------------------------------ icons */

/* A rounded tile with "UA"/"EN" in Segoe UI Bold, anti-aliased at the exact pixel size. */
HICON ui_tile_icon(int lang, int enabled, int sz) {
    BITMAPINFO bi; ZeroMemory(&bi, sizeof bi);
    bi.bmiHeader.biSize = sizeof bi.bmiHeader; bi.bmiHeader.biWidth = sz; bi.bmiHeader.biHeight = -sz;
    bi.bmiHeader.biPlanes = 1; bi.bmiHeader.biBitCount = 32;
    void *bits; HDC sdc = GetDC(NULL);
    HBITMAP color = CreateDIBSection(sdc, &bi, DIB_RGB_COLORS, &bits, NULL, 0);
    ReleaseDC(NULL, sdc);
    if (!color) return NULL;
    ZeroMemory(bits, (size_t)sz * sz * 4);

    GpBitmap *bmp = NULL; GpGraphics *g = NULL;
    GdipCreateBitmapFromScan0(sz, sz, sz * 4, PixelFormat32bppARGB, (BYTE *)bits, &bmp);
    GdipGetImageGraphicsContext((GpImage *)bmp, &g);
    GdipSetSmoothingMode(g, SmoothingModeAntiAlias);
    GdipSetPixelOffsetMode(g, PixelOffsetModeHalf);
    Ctx c = { NULL, g, NULL, NULL };
    fill_round(&c, 0, 0, sz, sz, (int)(sz * 0.22f + 0.5f), enabled ? C_ACC : C_PAUSED);

    /* the text as a path, centred on its real glyph bounds */
    const WCHAR *txt = lang == 1 ? L"EN" : L"UA";
    GpFontFamily *ff = NULL;
    if (GdipCreateFontFamilyFromName(L"Segoe UI", NULL, &ff) != Ok) GdipGetGenericFontFamilySansSerif(&ff);
    GpPath *path; GdipCreatePath(FillModeWinding, &path);
    RectF lay = { 0, 0, (REAL)sz * 4, (REAL)sz * 4 };
    float em = sz * 0.64f;
    GdipAddPathString(path, txt, -1, ff, FontStyleBold, em, &lay, NULL);
    RectF b; GdipGetPathWorldBounds(path, &b, NULL, NULL);
    float maxW = sz * 0.80f, maxH = sz * 0.50f, k = 1.0f;
    if (b.Width > maxW) k = maxW / b.Width;
    if (b.Height * k > maxH) k = maxH / b.Height;
    GpMatrix *m; GdipCreateMatrix(&m);
    GdipTranslateMatrix(m, sz / 2.0f, sz / 2.0f, MatrixOrderAppend);
    GdipScaleMatrix(m, k, k, MatrixOrderPrepend);
    GdipTranslateMatrix(m, -(b.X + b.Width / 2), -(b.Y + b.Height / 2), MatrixOrderPrepend);
    GdipTransformPath(path, m);
    GpSolidFill *white; GdipCreateSolidFill(0xFFFFFFFF, &white);
    GdipFillPath(g, (GpBrush *)white, path);
    GdipDeleteBrush((GpBrush *)white); GdipDeleteMatrix(m); GdipDeletePath(path); GdipDeleteFontFamily(ff);
    GdipDeleteGraphics(g); GdipDisposeImage((GpImage *)bmp);

    HBITMAP mask = CreateBitmap(sz, sz, 1, 1, NULL);
    ICONINFO ii = { TRUE, 0, 0, mask, color };
    HICON ic = CreateIconIndirect(&ii);
    DeleteObject(color); DeleteObject(mask);
    return ic;
}

/* ------------------------------------------------------------------ fonts & layout */

static HFONT mkfont(Panel *p, int px, int weight, const WCHAR *face) {
    return CreateFontW(-S(px), 0, 0, 0, weight, 0, 0, 0, DEFAULT_CHARSET, OUT_DEFAULT_PRECIS,
                       CLIP_DEFAULT_PRECIS, CLEARTYPE_QUALITY, DEFAULT_PITCH, face);
}
static void make_fonts(Panel *p) {
    for (int i = 0; i < F_COUNT; i++) if (p->f[i]) DeleteObject(p->f[i]);
    p->f[F_BODY]   = mkfont(p, 14, FW_NORMAL, L"Segoe UI");
    p->f[F_SMALL]  = mkfont(p, 12, FW_NORMAL, L"Segoe UI");
    p->f[F_SMALLB] = mkfont(p, 12, FW_BOLD, L"Segoe UI");
    p->f[F_H1]     = mkfont(p, 26, FW_BOLD, L"Segoe UI");
    p->f[F_H2]     = mkfont(p, 19, FW_SEMIBOLD, L"Segoe UI");
    p->f[F_MONO]   = mkfont(p, 14, FW_NORMAL, L"Consolas");
    p->f[F_BTN]    = mkfont(p, 13, FW_SEMIBOLD, L"Segoe UI");
    p->f[F_CAPS]   = mkfont(p, 11, FW_SEMIBOLD, L"Segoe UI");
    p->f[F_TILE]   = mkfont(p, 25, FW_BOLD, L"Segoe UI");
    p->f[F_KBD]    = mkfont(p, 12, FW_NORMAL, L"Segoe UI");
    p->f[F_BOLD]   = mkfont(p, 14, FW_SEMIBOLD, L"Segoe UI");
    p->f[F_MNAME]  = mkfont(p, 15, FW_BOLD, L"Segoe UI");
    p->f[F_MTILE]  = mkfont(p, 14, FW_BOLD, L"Segoe UI");
    if (p->edit) SendMessageW(p->edit, WM_SETFONT, (WPARAM)p->f[F_BODY], TRUE);
    if (p->edit2) SendMessageW(p->edit2, WM_SETFONT, (WPARAM)p->f[F_BODY], TRUE);
}

#define MENU_W 340
static int menu_height(const Panel *p) { return 72 + (p->menu.app[0] ? 78 : 4) + 3 * 36 + 11 + 3 * 36 + 11 + 36 + 6; }
#define FLY_W 370
#define FLY_ROW 54
static int fly_height(void) { return 44 + 5 * FLY_ROW + 11 + 36 + 40; }
static int panel_height(int kind) { return kind == P_ABOUT ? 388 : 520; }
#define PANEL_W 440

static void place_edit(Panel *p) {
    if (!p->edit) return;
    if (p->edit2) {   /* "що пишу" → "на що замінити" */
        int full = PANEL_W - 48 - 8 - 84, w1 = 116;
        SetWindowPos(p->edit, NULL, S(24), S(84), S(w1), S(32), SWP_NOZORDER | SWP_NOACTIVATE);
        SetWindowPos(p->edit2, NULL, S(24 + w1 + 26), S(84), S(full - w1 - 26), S(32), SWP_NOZORDER | SWP_NOACTIVATE);
        return;
    }
    SetWindowPos(p->edit, NULL, S(24), S(84), S(PANEL_W - 48 - 8 - 84), S(32), SWP_NOZORDER | SWP_NOACTIVATE);
}

static void fit_window(Panel *p, const RECT *suggested) {
    if (p->kind == P_MENU || p->kind == P_FLY) {
        if (suggested) SetWindowPos(p->wnd, NULL, suggested->left, suggested->top,
                                    S(p->kind == P_MENU ? MENU_W : FLY_W), S(p->kind == P_MENU ? menu_height(p) : fly_height()),
                                    SWP_NOZORDER | SWP_NOACTIVATE);
        return;
    }
    RECT r = { 0, 0, S(PANEL_W), S(panel_height(p->kind)) };
    DWORD st = (DWORD)GetWindowLongW(p->wnd, GWL_STYLE), ex = (DWORD)GetWindowLongW(p->wnd, GWL_EXSTYLE);
    if (pAdjustWindowRectExForDpi) pAdjustWindowRectExForDpi(&r, st, FALSE, ex, p->dpi);
    else AdjustWindowRectEx(&r, st, FALSE, ex);
    int w = r.right - r.left, h = r.bottom - r.top, x, y;
    if (suggested) { x = suggested->left; y = suggested->top; }
    else {
        POINT pt; GetCursorPos(&pt);
        MONITORINFO mi; ZeroMemory(&mi, sizeof mi); mi.cbSize = sizeof mi;
        GetMonitorInfoW(MonitorFromPoint(pt, MONITOR_DEFAULTTONEAREST), &mi);
        x = (mi.rcWork.left + mi.rcWork.right - w) / 2; y = (mi.rcWork.top + mi.rcWork.bottom - h) / 2;
    }
    SetWindowPos(p->wnd, NULL, x, y, w, h, SWP_NOZORDER | SWP_NOACTIVATE);
    place_edit(p);
}

/* ------------------------------------------------------------------ painting */

static void paint_about(Ctx *c) {
    Panel *p = c->p;
    int W = S(PANEL_W), x0 = S(28), cw = W - 2 * x0;
    int y = S(22);
    fill_round(c, x0, y, S(64), S(64), S(14), C_ACC);
    text(c, x0, y, S(64), S(64), L"UA", F_TILE, 0xFFFFFF, DT_CENTER | DT_VCENTER | DT_SINGLELINE);
    text(c, x0 + S(80), y + S(6), cw - S(80), S(34), APP_NAME, F_H1, C_TEXT, DT_LEFT | DT_SINGLELINE);
    text(c, x0 + S(80), y + S(40), cw - S(80), S(20), APP_SUB, F_SMALL, C_GREY, DT_LEFT | DT_SINGLELINE);
    y += S(84);

    const WCHAR *para = L"Сама виправляє слова, набрані не в тій розкладці, і перемикає мову. "
                        L"Поля паролів не чіпає.";
    int ph = text_ex(c, x0, y, cw, S(200), para, F_BODY, 0x333333, DT_WORDBREAK, 1);
    text(c, x0, y, cw, ph, para, F_BODY, 0x333333, DT_WORDBREAK);
    y += ph + S(16);

    int rowH = S(38), cardH = rowH * 3 + S(8);
    fill_round(c, x0, y, cw, cardH, S(6), C_CARD);
    stroke_round(c, x0, y, cw, cardH, S(6), C_BORDER);
    int ry = y + S(4), lx = x0 + S(14), rx;
    for (int i = 0; i < 3; i++) {
        if (i) fill_rect(c, lx, ry, cw - S(28), 1, C_SEP);
        rx = x0 + cw - S(14);
        if (i == 0) {
            text(c, lx, ry, cw, rowH, L"Виправити останнє слово", F_BODY, C_TEXT, DT_LEFT | DT_VCENTER | DT_SINGLELINE);
            rtext(c, &rx, ry, rowH, L" ×2", F_BODY, C_TEXT); kbd(c, &rx, ry, rowH, L"Shift");
            rtext(c, &rx, ry, rowH, L" або ", F_BODY, C_GREY); kbd(c, &rx, ry, rowH, L"Pause");
        } else if (i == 1) {
            text(c, lx, ry, cw, rowH, L"Скасувати виправлення", F_BODY, C_TEXT, DT_LEFT | DT_VCENTER | DT_SINGLELINE);
            kbd(c, &rx, ry, rowH, L"Pause"); rtext(c, &rx, ry, rowH, L"одразу ", F_BODY, C_GREY);
        } else {
            text(c, lx, ry, cw, rowH, L"Пауза", F_BODY, C_TEXT, DT_LEFT | DT_VCENTER | DT_SINGLELINE);
            rtext(c, &rx, ry, rowH, L"подвійний клік по значку", F_BODY, C_GREY);
        }
        ry += rowH;
    }
    y += cardH + S(18);

    fill_rect(c, x0, y, cw, 1, 0xE1E1E1);
    y += S(16);
    int lh = S(21), ax = x0;
    ax = x0;
    text(c, ax, y, S(60), lh, L"Автор: ", F_BODY, C_GREY, DT_LEFT | DT_VCENTER | DT_SINGLELINE);
    ax += text_w(c, L"Автор: ", F_BODY);
    text(c, ax, y, cw, lh, APP_AUTHOR, F_BOLD, C_TEXT, DT_LEFT | DT_VCENTER | DT_SINGLELINE);
    ax = x0;
    text(c, ax, y + lh, S(120), lh, L"Створено з ", F_BODY, C_GREY, DT_LEFT | DT_VCENTER | DT_SINGLELINE);
    ax += text_w(c, L"Створено з ", F_BODY);
    text(c, ax, y + lh, S(80), lh, L"Claude", F_BOLD, C_CLAYTXT, DT_LEFT | DT_VCENTER | DT_SINGLELINE);
    button(c, x0 + cw - S(110), y + S(4), S(110), S(34), L"Закрити", 1, A_CLOSE);
}

/* Words / apps windows: header, input row, scrolling list, footer. */
static void paint_header(Ctx *c, const WCHAR *title, const WCHAR *sub) {
    Panel *p = c->p;
    text(c, S(24), S(18), S(PANEL_W - 48), S(28), title, F_H2, C_TEXT, DT_LEFT | DT_SINGLELINE);
    text(c, S(24), S(48), S(PANEL_W - 48), S(22), sub, F_BODY, C_GREY, DT_LEFT | DT_SINGLELINE);
    button(c, S(PANEL_W - 24 - 84), S(84), S(84), S(32), L"Додати", 1, A_ADD);
}

static int list_begin(Ctx *c, int listH) {
    Panel *p = c->p;
    SetRect(&p->list, S(24), S(130), S(PANEL_W - 24), S(130 + listH));
    fill_round(c, p->list.left, p->list.top, p->list.right - p->list.left, p->list.bottom - p->list.top, S(6), C_CARD);
    stroke_round(c, p->list.left, p->list.top, p->list.right - p->list.left, p->list.bottom - p->list.top, S(6), C_BORDER);
    static RECT inner;
    inner = p->list; InflateRect(&inner, -1, -1);
    c->clip = &inner;
    GdipSetClipRectI(c->g, inner.left, inner.top, inner.right - inner.left, inner.bottom - inner.top, CombineModeReplace);
    return p->list.top - p->scroll;
}
static void list_end(Ctx *c, int contentBottom) {
    Panel *p = c->p;
    GdipResetClip(c->g);
    c->clip = NULL;
    int content = contentBottom + p->scroll - p->list.top;
    int view = p->list.bottom - p->list.top;
    p->maxScroll = content > view ? content - view : 0;
    if (p->maxScroll) {   /* thin scrollbar */
        int th = view * view / content, ty = p->list.top + (view - th) * p->scroll / p->maxScroll;
        fill_round(c, p->list.right - S(6), ty + S(2), S(3), th - S(4), S(2), 0xC4C4C4);
    }
}
static int row_visible(Panel *p, int y, int h) { return y + h > p->list.top && y < p->list.bottom; }

static void paint_words(Ctx *c) {
    Panel *p = c->p;
    paint_header(c, L"Слова-виключення", L"Ці слова ніколи не виправлятимуться.");
    const LList *L = words_model();
    int x = S(24), w = S(PANEL_W - 48), rowH = S(44);
    int y = list_begin(c, 270), count = 0;
    for (int i = 0; i < L->n; i++) {
        if (L->v[i].kind != LL_ON) continue;
        if (count) fill_rect(c, x + S(14), y, w - S(28), 1, C_SEP);
        if (row_visible(p, y, rowH)) {
            text(c, x + S(14), y, w / 2, rowH, L->v[i].text, F_MONO, C_TEXT, DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS);
            WCHAR alt[64], note[96]; convert_word(L->v[i].text, alt, 64);
            if (alt[0]) {
                swprintf(note, 96, L"інакше «%ls»", alt);
                text(c, x + w / 2, y, w / 2 - S(46), rowH, note, F_SMALL, C_GREY2, DT_RIGHT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS);
            }
            int bx = x + w - S(40), by = y + (rowH - S(30)) / 2;
            if (hot_next(p)) fill_round(c, bx, by, S(30), S(30), S(4), 0xECECEC);
            cross(c, bx, by, S(30), C_GREY);
            if (by >= p->list.top && by + S(30) <= p->list.bottom) add_hit(p, bx, by, S(30), S(30), A_DEL, i);
        }
        y += rowH; count++;
    }
    if (!count) text(c, x, p->list.top, w, p->list.bottom - p->list.top,
                     L"Поки що порожньо", F_BODY, C_GREY2, DT_CENTER | DT_VCENTER | DT_SINGLELINE);
    list_end(c, y);

    int fy = p->list.bottom + S(12);
    text(c, x, fy, w, S(40), L"Слово додається саме, коли ви скасовуєте виправлення клавішею Pause.",
         F_SMALL, C_GREY, DT_WORDBREAK);
    fy += S(44);
    WCHAR cnt[48];
    int m10 = count % 10, m100 = count % 100;
    swprintf(cnt, 48, L"%d %ls", count, (m10 == 1 && m100 != 11) ? L"слово" :
             (m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14)) ? L"слова" : L"слів");
    text(c, x, fy, S(200), S(34), cnt, F_SMALL, C_GREY, DT_LEFT | DT_VCENTER | DT_SINGLELINE);
    button(c, x + w - S(110), fy, S(110), S(34), L"Готово", 0, A_CLOSE);
}


static void paint_reps(Ctx *c) {
    Panel *p = c->p;
    paint_header(c, L"Мої заміни", L"Пишете зліва — програма ставить те, що справа.");
    text(c, S(24 + 116), S(84), S(26), S(32), L"→", F_BODY, C_GREY, DT_CENTER | DT_VCENTER | DT_SINGLELINE);
    int x = S(24), w = S(PANEL_W - 48), rowH = S(44), n = reps_count();
    int y = list_begin(c, 270);
    for (int i = 0; i < n; i++) {
        const Repl *r = reps_get(i);
        if (i) fill_rect(c, x + S(14), y, w - S(28), 1, C_SEP);
        if (row_visible(p, y, rowH)) {
            text(c, x + S(14), y, S(110), rowH, r->from, F_MONO, C_TEXT, DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS);
            text(c, x + S(128), y, S(20), rowH, L"→", F_BODY, C_GREY2, DT_LEFT | DT_VCENTER | DT_SINGLELINE);
            text(c, x + S(150), y, w - S(150 + 48), rowH, r->to, F_BODY, C_TEXT, DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS);
            int bx = x + w - S(40), by = y + (rowH - S(30)) / 2;
            if (hot_next(p)) fill_round(c, bx, by, S(30), S(30), S(4), 0xECECEC);
            cross(c, bx, by, S(30), C_GREY);
            if (by >= p->list.top && by + S(30) <= p->list.bottom) add_hit(p, bx, by, S(30), S(30), A_DEL, i);
        }
        y += rowH;
    }
    if (!n) text(c, x, p->list.top, w, p->list.bottom - p->list.top,
                 L"Поки що порожньо. Наприклад: актоп → ACTOP", F_BODY, C_GREY2, DT_CENTER | DT_VCENTER | DT_SINGLELINE);
    list_end(c, y);
    int fy = p->list.bottom + S(12);
    text(c, x, fy, w, S(40), L"Вбудований список брендів працює сам. Ваші заміни мають перевагу. Enter — додати, Tab — до другого поля.",
         F_SMALL, C_GREY, DT_WORDBREAK);
    fy += S(44);
    WCHAR cnt[48];
    int m10 = n % 10, m100 = n % 100;
    swprintf(cnt, 48, L"%d %ls", n, (m10 == 1 && m100 != 11) ? L"заміна" :
             (m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14)) ? L"заміни" : L"замін");
    text(c, x, fy, S(200), S(34), cnt, F_SMALL, C_GREY, DT_LEFT | DT_VCENTER | DT_SINGLELINE);
    button(c, x + w - S(110), fy, S(110), S(34), L"Готово", 0, A_CLOSE);
}

static void paint_apps(Ctx *c) {
    Panel *p = c->p;
    paint_header(c, L"Програми-виключення", L"У цих програмах перемикач повністю вимкнений.");
    const LList *L = apps_model();
    int x = S(24), w = S(PANEL_W - 48), rowH = S(38), grpH = S(30);
    int y = list_begin(c, 316), first = 1, inUser = 0, items = 0;
    for (int i = 0; i < L->n; i++) {
        const LLine *ln = &L->v[i];
        if (ln->kind == LL_GROUP) {
            /* a group header only when something follows it */
            int has = 0;
            for (int j = i + 1; j < L->n && L->v[j].kind != LL_GROUP; j++) if (L->v[j].kind == LL_ON || L->v[j].kind == LL_OFF) has = 1;
            if (!has) continue;
            if (!first) fill_rect(c, x + 1, y, w - 2, 1, C_SEP);
            WCHAR up[64]; lstrcpynW(up, ln->text, 64); CharUpperW(up);
            if (row_visible(p, y, grpH)) text(c, x + S(14), y + S(8), w, grpH - S(8), up, F_CAPS, C_GREY, DT_LEFT | DT_VCENTER | DT_SINGLELINE);
            inUser = !lstrcmpiW(ln->text, L"Додано вами");
            y += grpH; first = 0;
            continue;
        }
        if (ln->kind != LL_ON && ln->kind != LL_OFF) continue;
        first = 0; items++;
        if (row_visible(p, y, rowH)) {
            const WCHAR *nm = app_friendly_name(ln->text);
            int tx = x + S(14), right = x + w - S(14) - S(40) - (inUser ? S(36) : 0) - S(8);
            if (nm) {
                text(c, tx, y, right - tx, rowH, nm, F_BODY, ln->kind == LL_ON ? C_TEXT : C_GREY2, DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS);
                int nw = text_w(c, nm, F_BODY) + S(8);
                if (tx + nw < right) text(c, tx + nw, y + S(1), right - tx - nw, rowH, ln->text, F_SMALL, C_GREY2, DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS);
            } else {
                text(c, tx, y, right - tx, rowH, ln->text, F_BODY, ln->kind == LL_ON ? C_TEXT : C_GREY2, DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS);
            }
            int ty = y + (rowH - S(20)) / 2, txx = x + w - S(14) - S(40);
            int vis = ty >= p->list.top && ty + S(20) <= p->list.bottom;
            if (inUser) {
                int bx = txx - S(36), by = y + (rowH - S(28)) / 2;
                if (hot_next(p)) fill_round(c, bx, by, S(28), S(28), S(4), 0xECECEC);
                cross(c, bx, by, S(28), C_GREY);
                if (vis) add_hit(p, bx, by, S(28), S(28), A_DEL, i);
            }
            toggle(c, txx, ty, ln->kind == LL_ON);
            if (vis) add_hit(p, txx - S(4), ty - S(6), S(48), S(32), A_TOGGLE, i);
        }
        y += rowH;
    }
    if (!items) text(c, x, p->list.top, w, p->list.bottom - p->list.top,
                     L"Список порожній", F_BODY, C_GREY2, DT_CENTER | DT_VCENTER | DT_SINGLELINE);
    list_end(c, y + S(6));

    int fy = p->list.bottom + S(16);
    const WCHAR *lnk = L"Відкрити файл списку";
    int lw = text_w(c, lnk, F_BODY);
    int hot = hot_next(p);
    text(c, x, fy, lw + 2, S(34), lnk, F_BODY, hot ? C_ACC_HOV : C_ACC, DT_LEFT | DT_VCENTER | DT_SINGLELINE);
    if (hot) fill_rect(c, x, fy + S(25), lw, 1, C_ACC_HOV);
    add_hit(p, x, fy, lw, S(34), A_OPENFILE, 0);
    button(c, x + w - S(110), fy, S(110), S(34), L"Готово", 0, A_CLOSE);
}


/* ------------------------------------------------------------------ tray menu */

static void stroke_circle(Ctx *c, float cx, float cy, float r, DWORD col, float w) {
    GpPen *pen; GdipCreatePen1(ARGB_(col), w, UnitPixel, &pen);
    GdipDrawEllipse(c->g, pen, cx - r, cy - r, r * 2, r * 2);
    GdipDeletePen(pen);
}

enum { MI_WORDS, MI_APPS, MI_ABOUT, MI_EXIT, MI_FIX, MI_REPL };
static void menu_icon(Ctx *c, int kind, int x, int y, DWORD col) {   /* 16x16 line icons */
    Panel *p = c->p;
    float k = p->dpi / 96.0f, w = 1.5f * k;
#define X(v) (x + (v) * k)
#define Y(v) (y + (v) * k)
    switch (kind) {
    case MI_WORDS:
        line(c, X(3), Y(4), X(13), Y(4), col, w); line(c, X(3), Y(8), X(13), Y(8), col, w); line(c, X(3), Y(12), X(9), Y(12), col, w);
        break;
    case MI_APPS: {
        GpPath *path; GpPen *pen;
        GdipCreatePath(FillModeAlternate, &path);
        path_round(path, X(2), Y(3), 12 * k, 10 * k, 2 * k);
        GdipCreatePen1(ARGB_(col), w, UnitPixel, &pen);
        GdipDrawPath(c->g, pen, path);
        GdipDeletePen(pen); GdipDeletePath(path);
        line(c, X(2), Y(6.5f), X(14), Y(6.5f), col, w);
        break;
    }
    case MI_ABOUT:
        stroke_circle(c, X(8), Y(8), 6 * k, col, w);
        line(c, X(8), Y(7.5f), X(8), Y(11), col, w);
        fill_circle(c, X(8), Y(5), 0.9f * k, col);
        break;
    case MI_FIX:     /* a pen with a small spark */
        line(c, X(3), Y(13), X(10.5f), Y(5.5f), col, w); line(c, X(3), Y(13), X(5.5f), Y(13), col, w);
        line(c, X(10.5f), Y(5.5f), X(12.5f), Y(7.5f), col, w); line(c, X(12.5f), Y(7.5f), X(5.5f), Y(13), col, w);
        line(c, X(13), Y(1.5f), X(13), Y(4.5f), col, w * 0.8f); line(c, X(11.5f), Y(3), X(14.5f), Y(3), col, w * 0.8f);
        break;
    case MI_REPL:    /* "ab → AB" */
        line(c, X(2), Y(5), X(10), Y(5), col, w); line(c, X(2), Y(11), X(7), Y(11), col, w);
        line(c, X(12.5f), Y(3), X(12.5f), Y(13), col, w); line(c, X(10), Y(10.5f), X(12.5f), Y(13), col, w);
        line(c, X(12.5f), Y(13), X(15), Y(10.5f), col, w);
        break;
    case MI_EXIT:
        line(c, X(6), Y(3), X(3), Y(3), col, w); line(c, X(3), Y(3), X(3), Y(13), col, w); line(c, X(3), Y(13), X(6), Y(13), col, w);
        line(c, X(7), Y(8), X(14), Y(8), col, w); line(c, X(11), Y(5), X(14), Y(8), col, w); line(c, X(14), Y(8), X(11), Y(11), col, w);
        break;
    }
#undef X
#undef Y
}

static int count_on(const LList *L) {
    int n = 0;
    for (int i = 0; i < L->n; i++) if (L->v[i].kind == LL_ON) n++;
    return n;
}

#define C_MBG    0xF9F9F9
#define C_MHOV   0xE3F1F0

/* a full-width row: hover background, then the caller draws its content */
static int menu_row(Ctx *c, int y, int cmd) {
    Panel *p = c->p;
    int hot = hot_next(p);
    if (hot) fill_round(c, S(6), y, S(MENU_W - 12), S(36), S(6), C_MHOV);
    add_hit(p, S(6), y, S(MENU_W - 12), S(36), A_CMD, cmd);
    return hot;
}
static void menu_sep(Ctx *c, int *y) {
    Panel *p = c->p;
    fill_rect(c, 0, *y + S(5), S(MENU_W), 1, 0xE6E6E6);
    *y += S(11);
}
static void menu_link(Ctx *c, int *y, int icon, const WCHAR *label, int count, int cmd) {
    Panel *p = c->p;
    menu_row(c, *y, cmd);
    menu_icon(c, icon, S(20), *y + S(10), icon == MI_EXIT ? C_GREY : C_ACC);
    text(c, S(48), *y, S(MENU_W - 120), S(36), label, F_BODY, C_TEXT, DT_LEFT | DT_VCENTER | DT_SINGLELINE);
    if (count >= 0) {
        WCHAR n[16]; swprintf(n, 16, L"%d", count);
        text(c, S(MENU_W - 80), *y, S(60), S(36), n, F_BODY, C_GREY, DT_RIGHT | DT_VCENTER | DT_SINGLELINE);
    }
    *y += S(36);
}
static void menu_switch(Ctx *c, int *y, const WCHAR *label, int on, int cmd) {
    Panel *p = c->p;
    menu_row(c, *y, cmd);
    p->nh--;                                  /* let the toggle see the row's hover state */
    text(c, S(20), *y, S(MENU_W - 90), S(36), label, F_BODY, C_TEXT, DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS);
    toggle(c, S(MENU_W - 20 - 40), *y + S(8), on);
    p->nh++;
    *y += S(36);
}

static void paint_menu(Ctx *c) {
    Panel *p = c->p;
    const UiMenu *m = &p->menu;
    int W = S(MENU_W), y;

    /* header: tile, name, state, main switch */
    fill_rect(c, 0, 0, W, S(72), 0xFFFFFF);
    fill_rect(c, 0, S(72) - 1, W, 1, 0xE6E6E6);
    int active = m->enabled && !m->excluded;
    fill_round(c, S(18), S(18), S(36), S(36), S(8), active ? C_ACC : C_PAUSED);
    text(c, S(18), S(18), S(36), S(36), m->lang ? L"EN" : L"UA", F_MTILE, 0xFFFFFF, DT_CENTER | DT_VCENTER | DT_SINGLELINE);
    text(c, S(66), S(16), W - S(66 + 70), S(22), APP_NAME, F_MNAME, C_TEXT, DT_LEFT | DT_VCENTER | DT_SINGLELINE);
    WCHAR st[96];
    if (!m->enabled) lstrcpyW(st, L"На паузі");
    else if (m->excluded) lstrcpyW(st, L"Вимкнено в цій програмі");
    else swprintf(st, 96, L"Працює · розкладка %ls", m->lang ? L"EN" : L"UA");
    text(c, S(66), S(38), W - S(66 + 70), S(18), st, F_SMALL, C_GREY, DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS);
    toggle(c, W - S(18 + 40), S(26), m->enabled);
    add_hit(p, W - S(18 + 48), S(18), S(56), S(36), A_CMD, ID_ENABLE);

    /* the active program */
    y = S(72);
    if (m->app[0]) {
        int cx = S(12), cy = y + S(10), cw = W - S(24), ch = S(62);
        fill_round(c, cx, cy, cw, ch, S(8), 0xFFFFFF);
        stroke_round(c, cx, cy, cw, ch, S(8), C_BORDER);
        const WCHAR *bl = m->excluded ? L"Прибрати" : L"+ У виключення";
        int bw = text_w(c, bl, F_BTN) + S(22), bh = S(28);
        int bx = cx + cw - S(12) - bw, by = cy + S(24);
        text(c, cx + S(12), cy + S(8), cw - S(24), S(16), m->excluded ? L"Вимкнено в цій програмі" : L"Зараз відкрито",
             F_SMALL, C_GREY, DT_LEFT | DT_VCENTER | DT_SINGLELINE);
        text(c, cx + S(12), by, bx - cx - S(20), bh, m->app, F_BOLD, C_TEXT, DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS);
        button(c, bx, by, bw, bh, bl, !m->excluded, A_CMD);
        p->hits[p->nh - 1].arg = ID_APP_TOGGLE;
        y += S(78);
    } else y += S(4);

    menu_switch(c, &y, L"Подвійний Shift = виправити слово", m->dshift, ID_DSHIFT);
    menu_switch(c, &y, L"Запускати разом з Windows", m->autostart, ID_AUTOSTART);
    {   /* "Автовиправлення ‹": opens the panel beside the menu */
        int hot = hot_next(p) || g_panels[P_FLY];
        if (hot) fill_round(c, S(6), y, S(MENU_W - 12), S(36), S(6), C_MHOV);
        add_hit(p, S(6), y, S(MENU_W - 12), S(36), A_FLYOUT, 0);
        p->flyRowY = y;
        menu_icon(c, MI_FIX, S(20), y + S(10), C_ACC);
        text(c, S(48), y, S(MENU_W - 150), S(36), L"Автовиправлення", F_BODY, C_TEXT, DT_LEFT | DT_VCENTER | DT_SINGLELINE);
        int on = !!m->fixBasic + !!m->fixBrands + !!m->fixBrandsCyr + !!m->fixTypos + !!m->fixSpaces;
        WCHAR cnt[16]; swprintf(cnt, 16, L"%d з 5", on);
        text(c, S(MENU_W - 120), y, S(80), S(36), cnt, F_SMALL, C_GREY, DT_RIGHT | DT_VCENTER | DT_SINGLELINE);
        float k = p->dpi / 96.0f, cx = S(MENU_W - 26), cy = y + S(18);
        line(c, cx + 2.5f * k, cy - 4.5f * k, cx - 2 * k, cy, C_ACC, 1.6f * k);
        line(c, cx - 2 * k, cy, cx + 2.5f * k, cy + 4.5f * k, C_ACC, 1.6f * k);
        y += S(36);
    }
    menu_sep(c, &y);
    menu_link(c, &y, MI_WORDS, L"Слова-виключення", count_on(words_model()), ID_EXCEPTIONS);
    menu_link(c, &y, MI_APPS, L"Програми-виключення", count_on(apps_model()), ID_APPS_EDIT);
    menu_link(c, &y, MI_ABOUT, L"Про програму", -1, ID_ABOUT);
    menu_sep(c, &y);
    menu_link(c, &y, MI_EXIT, L"Вихід", -1, ID_EXIT);
}


/* ---- the autocorrect panel beside the menu ---- */
static void fly_option(Ctx *c, int *y, const WCHAR *title, const WCHAR *sub, int on, int cmd) {
    Panel *p = c->p;
    int hot = hot_next(p);
    if (hot) fill_round(c, S(6), *y, S(FLY_W - 12), S(FLY_ROW), S(6), C_MHOV);
    text(c, S(20), *y + S(8), S(FLY_W - 90), S(20), title, F_BOLD, C_TEXT, DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS);
    text(c, S(20), *y + S(29), S(FLY_W - 90), S(18), sub, F_SMALL, C_GREY, DT_LEFT | DT_VCENTER | DT_SINGLELINE | DT_END_ELLIPSIS);
    toggle(c, S(FLY_W - 20 - 40), *y + (S(FLY_ROW) - S(20)) / 2, on);
    add_hit(p, S(6), *y, S(FLY_W - 12), S(FLY_ROW), A_CMD, cmd);
    *y += S(FLY_ROW);
}

static void paint_fly(Ctx *c) {
    Panel *p = c->p;
    const UiMenu *m = &p->parent->menu;
    int y = S(12);
    menu_icon(c, MI_FIX, S(20), y + S(4), C_ACC);
    text(c, S(46), y, S(FLY_W - 60), S(24), L"Автовиправлення", F_MNAME, C_TEXT, DT_LEFT | DT_VCENTER | DT_SINGLELINE);
    y = S(44);
    fly_option(c, &y, L"Апострофи й великі літери", L"пять → п'ять · ПРивіт → Привіт · після крапки", m->fixBasic, ID_FIX_BASIC);
    fly_option(c, &y, L"Назви брендів", L"ikea → IKEA · iphone → iPhone · bmw → BMW", m->fixBrands, ID_FIX_BRANDS);
    fly_option(c, &y, L"Бренди кирилицею → латиницею", L"Хюндай → Hyundai · ікея → IKEA (початкова форма)", m->fixBrandsCyr, ID_FIX_BRANDS_CYR);
    fly_option(c, &y, L"Помилки в словах", L"привит → привіт · може зачепити рідкісне слово", m->fixTypos, ID_FIX_TYPOS);
    fly_option(c, &y, L"Злиті слова", L"якщоти → якщо ти", m->fixSpaces, ID_FIX_SPACES);
    menu_sep(c, &y);
    menu_row(c, y, ID_REPLACEMENTS);
    menu_icon(c, MI_REPL, S(20), y + S(10), C_ACC);
    text(c, S(48), y, S(FLY_W - 130), S(36), L"Мої заміни…", F_BODY, C_TEXT, DT_LEFT | DT_VCENTER | DT_SINGLELINE);
    WCHAR n[16]; swprintf(n, 16, L"%d", reps_count());
    text(c, S(FLY_W - 90), y, S(70), S(36), n, F_BODY, C_GREY, DT_RIGHT | DT_VCENTER | DT_SINGLELINE);
    y += S(36);
    text(c, S(20), y + S(4), S(FLY_W - 40), S(32), L"Невдале виправлення — Pause або Shift×2 одразу після нього.",
         F_SMALL, C_GREY, DT_LEFT | DT_WORDBREAK);
}

static void fly_close(void) { if (g_panels[P_FLY]) DestroyWindow(g_panels[P_FLY]->wnd); }

static void fly_open(Panel *menu) {
    if (g_panels[P_FLY]) return;
    Panel *p = HeapAlloc(GetProcessHeap(), HEAP_ZERO_MEMORY, sizeof *p);
    if (!p) return;
    p->kind = P_FLY; p->hover = p->pressed = -1; p->dpi = menu->dpi; p->parent = menu;
    HWND w = CreateWindowExW(WS_EX_TOOLWINDOW | WS_EX_TOPMOST | WS_EX_NOACTIVATE, MENU_CLASS, APP_NAME, WS_POPUP,
                             0, 0, 1, 1, menu->wnd, NULL, g_inst, p);
    if (!w) { HeapFree(GetProcessHeap(), 0, p); return; }
    g_panels[P_FLY] = p;
    make_fonts(p);
    if (pDwmSetWindowAttribute) {
        DWORD round = 2;
        p->rounded = SUCCEEDED(pDwmSetWindowAttribute(w, 33, &round, sizeof round));
    }
    RECT mr; GetWindowRect(menu->wnd, &mr);
    int ww = S(FLY_W), wh = S(fly_height());
    MONITORINFO mi; ZeroMemory(&mi, sizeof mi); mi.cbSize = sizeof mi;
    GetMonitorInfoW(MonitorFromWindow(menu->wnd, MONITOR_DEFAULTTONEAREST), &mi);
    RECT a = mi.rcWork;
    int x = mr.left - ww - S(4);                       /* the tray is on the right: open to the left */
    if (x < a.left) x = mr.right + S(4);
    int y = mr.top + menu->flyRowY - S(44);
    if (y + wh > a.bottom) y = a.bottom - wh;
    if (y < a.top) y = a.top;
    SetWindowPos(w, HWND_TOPMOST, x, y, ww, wh, SWP_NOACTIVATE | SWP_SHOWWINDOW);
    InvalidateRect(menu->wnd, NULL, FALSE);
}

/* A switch flips in place and the menu stays open; everything else closes it first. */
static void menu_cmd(Panel *p, int cmd) {
    Panel *m = p->kind == P_FLY ? p->parent : p;     /* the menu holds the state */
    HWND owner = m->owner;
    UiMenu *u = &m->menu;
    switch (cmd) {
    case ID_ENABLE:         u->enabled = !u->enabled; break;
    case ID_DSHIFT:         u->dshift = !u->dshift; break;
    case ID_AUTOSTART:      u->autostart = !u->autostart; break;
    case ID_FIX_BASIC:      u->fixBasic = !u->fixBasic; break;
    case ID_FIX_TYPOS:      u->fixTypos = !u->fixTypos; break;
    case ID_FIX_SPACES:     u->fixSpaces = !u->fixSpaces; break;
    case ID_FIX_BRANDS:     u->fixBrands = !u->fixBrands; break;
    case ID_FIX_BRANDS_CYR: u->fixBrandsCyr = !u->fixBrandsCyr; break;
    default:
        DestroyWindow(m->wnd);            /* frees the menu and the panel beside it */
        PostMessageW(owner, WM_COMMAND, (WPARAM)cmd, 0);
        return;
    }
    InvalidateRect(m->wnd, NULL, FALSE);
    if (g_panels[P_FLY]) InvalidateRect(g_panels[P_FLY]->wnd, NULL, FALSE);
    PostMessageW(owner, WM_COMMAND, (WPARAM)cmd, 0);
}

static void paint(Panel *p) {
    PAINTSTRUCT ps; HDC wdc = BeginPaint(p->wnd, &ps);
    RECT cr; GetClientRect(p->wnd, &cr);
    HDC dc = CreateCompatibleDC(wdc);
    HBITMAP bm = CreateCompatibleBitmap(wdc, cr.right, cr.bottom);
    HGDIOBJ old = SelectObject(dc, bm);
    GpGraphics *g; GdipCreateFromHDC(dc, &g);
    GdipSetSmoothingMode(g, SmoothingModeAntiAlias);
    GdipSetPixelOffsetMode(g, PixelOffsetModeHalf);
    Ctx c = { dc, g, p, NULL };
    int popup = p->kind == P_MENU || p->kind == P_FLY;
    fill_rect(&c, 0, 0, cr.right, cr.bottom, popup ? C_MBG : C_BG);
    p->nh = 0;
    if (popup) {
        if (p->kind == P_MENU) paint_menu(&c); else paint_fly(&c);
        if (!pDwmSetWindowAttribute || !p->rounded) {   /* Windows 10: square corners, draw a border */
            GdipSetSmoothingMode(g, SmoothingModeNone);
            GpPen *pen; GdipCreatePen1(ARGB_(0xC9CED4), 1.0f, UnitPixel, &pen);
            GdipDrawRectangleI(g, pen, 0, 0, cr.right - 1, cr.bottom - 1);
            GdipDeletePen(pen);
        }
    }
    else if (p->kind == P_ABOUT) paint_about(&c);
    else if (p->kind == P_WORDS) paint_words(&c);
    else if (p->kind == P_REPL) paint_reps(&c);
    else paint_apps(&c);
    GdipDeleteGraphics(g);
    BitBlt(wdc, 0, 0, cr.right, cr.bottom, dc, 0, 0, SRCCOPY);
    SelectObject(dc, old); DeleteObject(bm); DeleteDC(dc);
    EndPaint(p->wnd, &ps);
}

/* ------------------------------------------------------------------ input */

static int hit_at(Panel *p, int x, int y) {
    POINT pt = { x, y };
    for (int i = p->nh - 1; i >= 0; i--) if (PtInRect(&p->hits[i].r, pt)) return i;
    return -1;
}

static void trim(WCHAR *s) {
    WCHAR *a = s; while (*a == L' ' || *a == L'\t') a++;
    if (a != s) memmove(s, a, (wcslen(a) + 1) * sizeof(WCHAR));
    int n = (int)wcslen(s); while (n && (s[n - 1] == L' ' || s[n - 1] == L'\t')) s[--n] = 0;
}

static void do_add(Panel *p) {
    if (p->kind == P_REPL) {
        WCHAR f[40], t2[140];
        GetWindowTextW(p->edit, f, 40); GetWindowTextW(p->edit2, t2, 140);
        trim(f); trim(t2);
        if (!f[0] || wcschr(f, L' ')) { SetFocus(p->edit); SendMessageW(p->edit, EM_SETSEL, 0, -1); return; }
        if (!t2[0]) { SetFocus(p->edit2); return; }
        reps_add(f, t2);
        SetWindowTextW(p->edit, L""); SetWindowTextW(p->edit2, L"");
        SetFocus(p->edit);
        ui_lists_changed();
        return;
    }
    WCHAR t[64]; GetWindowTextW(p->edit, t, 64);
    WCHAR *s = t; while (*s == L' ') s++;
    int n = (int)wcslen(s); while (n && s[n - 1] == L' ') s[--n] = 0;
    if (!*s) { SetFocus(p->edit); return; }
    if (p->kind == P_WORDS) words_add(s);
    else {
        if (!wcschr(s, L'.')) wcscat(s, L".exe");
        apps_set(s, 1);
    }
    SetWindowTextW(p->edit, L"");
    SetFocus(p->edit);
    ui_lists_changed();
}

static void act(Panel *p, const Hit *h) {
    switch (h->act) {
    case A_CLOSE: DestroyWindow(p->wnd); break;
    case A_ADD: do_add(p); break;
    case A_OPENFILE: apps_open_file(); break;
    case A_CMD: menu_cmd(p, h->arg); break;
    case A_FLYOUT:
        if (g_panels[P_FLY]) { if (p->flyKeys) { p->flyKeys = 0; fly_close(); } else { p->flyKeys = 1; g_panels[P_FLY]->hover = 0; InvalidateRect(g_panels[P_FLY]->wnd, NULL, FALSE); } }
        else { fly_open(p); p->flyKeys = 1; if (g_panels[P_FLY]) g_panels[P_FLY]->hover = 0; }
        break;
    case A_DEL: {
        if (p->kind == P_REPL) { reps_delete(h->arg); ui_lists_changed(); break; }
        WCHAR t[64];
        const LList *L = p->kind == P_WORDS ? words_model() : apps_model();
        if (h->arg >= L->n) break;
        lstrcpynW(t, L->v[h->arg].text, 64);
        if (p->kind == P_WORDS) words_delete(t); else apps_delete(t);
        ui_lists_changed();
        break;
    }
    case A_TOGGLE: {
        const LList *L = apps_model();
        if (h->arg >= L->n) break;
        WCHAR t[64]; lstrcpynW(t, L->v[h->arg].text, 64);
        apps_set(t, L->v[h->arg].kind != LL_ON);
        ui_lists_changed();
        break;
    }
    }
}

static LRESULT CALLBACK edit_proc(HWND w, UINT m, WPARAM wp, LPARAM lp, UINT_PTR id, DWORD_PTR ref) {
    Panel *p = (Panel *)ref; (void)id;
    if (m == WM_KEYDOWN && wp == VK_RETURN) { do_add(p); return 0; }
    if (m == WM_KEYDOWN && wp == VK_TAB && p->edit2) { SetFocus(w == p->edit ? p->edit2 : p->edit); return 0; }
    if (m == WM_CHAR && wp == L'\t') return 0;
    if (m == WM_KEYDOWN && wp == VK_ESCAPE) { DestroyWindow(p->wnd); return 0; }
    if (m == WM_CHAR && (wp == L'\r' || wp == 27)) return 0;
    return DefSubclassProc(w, m, wp, lp);
}

static LRESULT CALLBACK panel_proc(HWND w, UINT m, WPARAM wp, LPARAM lp) {
    Panel *p = (Panel *)GetWindowLongPtrW(w, GWLP_USERDATA);
    switch (m) {
    case WM_NCCREATE: {
        p = (Panel *)((CREATESTRUCTW *)lp)->lpCreateParams;
        p->wnd = w;
        SetWindowLongPtrW(w, GWLP_USERDATA, (LONG_PTR)p);
        break;
    }
    case WM_ERASEBKGND: return 1;
    case WM_PAINT: paint(p); return 0;
    case WM_CTLCOLOREDIT: {
        SetBkColor((HDC)wp, RGB(255, 255, 255));
        return (LRESULT)GetStockObject(WHITE_BRUSH);
    }
    case WM_MOUSEMOVE: {
        int h = hit_at(p, GET_X_LPARAM(lp), GET_Y_LPARAM(lp));
        if (h != p->hover) {
            p->hover = h; InvalidateRect(w, NULL, FALSE);
            if (p->kind == P_MENU && h >= 0) {             /* the panel follows the mouse */
                if (p->hits[h].act == A_FLYOUT) fly_open(p);
                else { fly_close(); InvalidateRect(w, NULL, FALSE); }
                p->flyKeys = 0;
            }
        }
        TRACKMOUSEEVENT t = { sizeof t, TME_LEAVE, w, 0 }; TrackMouseEvent(&t);
        return 0;
    }
    case WM_MOUSELEAVE: if (p->hover != -1) { p->hover = -1; InvalidateRect(w, NULL, FALSE); } return 0;
    case WM_SETCURSOR:
        if (LOWORD(lp) == HTCLIENT && p->hover >= 0 && p->kind != P_MENU && p->kind != P_FLY) { SetCursor(LoadCursorW(NULL, IDC_HAND)); return TRUE; }
        break;
    case WM_LBUTTONDOWN: p->pressed = hit_at(p, GET_X_LPARAM(lp), GET_Y_LPARAM(lp)); SetCapture(w); return 0;
    case WM_LBUTTONUP: {
        ReleaseCapture();
        int h = hit_at(p, GET_X_LPARAM(lp), GET_Y_LPARAM(lp));
        if (h >= 0 && h == p->pressed) { Hit hh = p->hits[h]; p->pressed = -1; act(p, &hh); }
        else p->pressed = -1;
        return 0;
    }
    case WM_MOUSEWHEEL: {
        if (!p->maxScroll) return 0;
        p->scroll -= GET_WHEEL_DELTA_WPARAM(wp) * S(44) / WHEEL_DELTA;
        if (p->scroll < 0) p->scroll = 0;
        if (p->scroll > p->maxScroll) p->scroll = p->maxScroll;
        p->hover = -1;
        InvalidateRect(w, NULL, FALSE);
        return 0;
    }
    case WM_MOUSEACTIVATE:
        if (p && p->kind == P_FLY) return MA_NOACTIVATE;   /* the menu keeps the focus */
        break;
    case WM_ACTIVATE:
        if (p && p->kind == P_MENU && LOWORD(wp) == WA_INACTIVE) { PostMessageW(w, WM_CLOSE, 0, 0); return 0; }
        break;
    case WM_TIMER:   /* the menu may not get activated (focus rules): close it on a click elsewhere */
        if (p && p->kind == P_MENU) {
            if ((GetAsyncKeyState(VK_LBUTTON) | GetAsyncKeyState(VK_RBUTTON) | GetAsyncKeyState(VK_MBUTTON)) & 0x8000) {
                POINT pt; GetCursorPos(&pt);
                RECT wr; GetWindowRect(w, &wr);
                RECT fr = { 0, 0, 0, 0 };
                if (g_panels[P_FLY]) GetWindowRect(g_panels[P_FLY]->wnd, &fr);
                if (!PtInRect(&wr, pt) && !PtInRect(&fr, pt)) DestroyWindow(w);
            }
            return 0;
        }
        break;
    case WM_KEYDOWN:
        if (p->kind == P_MENU && p->flyKeys && g_panels[P_FLY]) {   /* arrows and Enter go to the panel */
            Panel *f = g_panels[P_FLY];
            if (wp == VK_DOWN || wp == VK_TAB) { f->hover = (f->hover + 1) % (f->nh ? f->nh : 1); InvalidateRect(f->wnd, NULL, FALSE); return 0; }
            if (wp == VK_UP) { f->hover = f->hover <= 0 ? f->nh - 1 : f->hover - 1; InvalidateRect(f->wnd, NULL, FALSE); return 0; }
            if ((wp == VK_RETURN || wp == VK_SPACE) && f->hover >= 0 && f->hover < f->nh) { Hit hh = f->hits[f->hover]; act(f, &hh); return 0; }
            if (wp == VK_ESCAPE || wp == VK_RIGHT) { p->flyKeys = 0; fly_close(); InvalidateRect(w, NULL, FALSE); return 0; }
        }
        if (p->kind == P_MENU && p->nh && wp == VK_LEFT && p->hover >= 0 && p->hits[p->hover].act == A_FLYOUT) {
            Hit hh = p->hits[p->hover]; act(p, &hh); return 0;
        }
        if (p->kind == P_MENU && p->nh) {
            if (wp == VK_DOWN || wp == VK_TAB) { p->hover = (p->hover + 1) % p->nh; InvalidateRect(w, NULL, FALSE); return 0; }
            if (wp == VK_UP) { p->hover = p->hover <= 0 ? p->nh - 1 : p->hover - 1; InvalidateRect(w, NULL, FALSE); return 0; }
            if ((wp == VK_RETURN || wp == VK_SPACE) && p->hover >= 0) { Hit hh = p->hits[p->hover]; act(p, &hh); return 0; }
        }
        if (wp == VK_ESCAPE || (p->kind == P_ABOUT && wp == VK_RETURN)) { DestroyWindow(w); return 0; }
        break;
    case WM_DPICHANGED: {
        p->dpi = HIWORD(wp);
        make_fonts(p);
        fit_window(p, (RECT *)lp);
        InvalidateRect(w, NULL, FALSE);
        return 0;
    }
    case WM_DESTROY:
        if (p->kind == P_MENU) KillTimer(w, 1);
        if (p->kind == P_FLY && g_panels[P_MENU]) InvalidateRect(g_panels[P_MENU]->wnd, NULL, FALSE);
        g_panels[p->kind] = NULL;
        for (int i = 0; i < F_COUNT; i++) if (p->f[i]) DeleteObject(p->f[i]);
        HICON ic = (HICON)SendMessageW(w, WM_GETICON, ICON_SMALL, 0); if (ic) DestroyIcon(ic);
        ic = (HICON)SendMessageW(w, WM_GETICON, ICON_BIG, 0); if (ic) DestroyIcon(ic);
        HeapFree(GetProcessHeap(), 0, p);
        SetWindowLongPtrW(w, GWLP_USERDATA, 0);
        return 0;
    }
    return DefWindowProcW(w, m, wp, lp);
}

static void show_panel(int kind) {
    if (g_panels[kind]) {
        HWND w = g_panels[kind]->wnd;
        if (IsIconic(w)) ShowWindow(w, SW_RESTORE);
        SetForegroundWindow(w);
        return;
    }
    Panel *p = HeapAlloc(GetProcessHeap(), HEAP_ZERO_MEMORY, sizeof *p);
    if (!p) return;
    p->kind = kind; p->hover = p->pressed = -1; p->dpi = 96;
    const WCHAR *title = kind == P_ABOUT ? L"Про програму" : kind == P_WORDS ? L"Слова-виключення" :
                         kind == P_REPL ? L"Мої заміни" : L"Програми-виключення";
    WCHAR full[96]; swprintf(full, 96, L"%ls — %ls", title, APP_NAME);
    HWND w = CreateWindowExW(0, PANEL_CLASS, full, WS_OVERLAPPED | WS_CAPTION | WS_SYSMENU | WS_MINIMIZEBOX,
                             CW_USEDEFAULT, CW_USEDEFAULT, 100, 100, NULL, NULL, g_inst, p);
    if (!w) { HeapFree(GetProcessHeap(), 0, p); return; }
    g_panels[kind] = p;
    if (pGetDpiForWindow) p->dpi = pGetDpiForWindow(w);
    else { HDC dc = GetDC(NULL); p->dpi = GetDeviceCaps(dc, LOGPIXELSY); ReleaseDC(NULL, dc); }
    if (kind != P_ABOUT) {
        p->edit = CreateWindowExW(WS_EX_CLIENTEDGE, L"EDIT", L"", WS_CHILD | WS_VISIBLE | WS_TABSTOP | ES_AUTOHSCROLL,
                                  0, 0, 10, 10, w, NULL, g_inst, NULL);
        SendMessageW(p->edit, EM_LIMITTEXT, kind == P_REPL ? 30 : 60, 0);
        SendMessageW(p->edit, EM_SETCUEBANNER, FALSE,
                     (LPARAM)(kind == P_WORDS ? L"Нове слово, як набрано" : kind == P_REPL ? L"що пишу" : L"Наприклад, notepad.exe"));
        SetWindowSubclass(p->edit, edit_proc, 1, (DWORD_PTR)p);
        if (kind == P_REPL) {
            p->edit2 = CreateWindowExW(WS_EX_CLIENTEDGE, L"EDIT", L"", WS_CHILD | WS_VISIBLE | WS_TABSTOP | ES_AUTOHSCROLL,
                                       0, 0, 10, 10, w, NULL, g_inst, NULL);
            SendMessageW(p->edit2, EM_LIMITTEXT, 120, 0);
            SendMessageW(p->edit2, EM_SETCUEBANNER, FALSE, (LPARAM)L"на що замінити");
            SetWindowSubclass(p->edit2, edit_proc, 1, (DWORD_PTR)p);
        }
    }
    make_fonts(p);
    fit_window(p, NULL);
    SendMessageW(w, WM_SETICON, ICON_SMALL, (LPARAM)ui_tile_icon(0, 1, GetSystemMetrics(SM_CXSMICON)));
    SendMessageW(w, WM_SETICON, ICON_BIG, (LPARAM)ui_tile_icon(0, 1, GetSystemMetrics(SM_CXICON)));
    ShowWindow(w, SW_SHOW);
    SetForegroundWindow(w);
    if (p->edit) SetFocus(p->edit);
}

void ui_show_about(void) { show_panel(P_ABOUT); }
void ui_show_words(void) { show_panel(P_WORDS); }
void ui_show_apps(void)  { show_panel(P_APPS); }
void ui_show_reps(void)  { show_panel(P_REPL); }


void ui_show_menu(HWND owner, const UiMenu *m) {
    if (g_panels[P_MENU]) DestroyWindow(g_panels[P_MENU]->wnd);
    Panel *p = HeapAlloc(GetProcessHeap(), HEAP_ZERO_MEMORY, sizeof *p);
    if (!p) return;
    p->kind = P_MENU; p->hover = p->pressed = -1; p->dpi = 96;
    p->menu = *m; p->owner = owner;
    POINT pt; GetCursorPos(&pt);
    HWND w = CreateWindowExW(WS_EX_TOOLWINDOW | WS_EX_TOPMOST, MENU_CLASS, APP_NAME, WS_POPUP,
                             pt.x, pt.y, 1, 1, owner, NULL, g_inst, p);
    if (!w) { HeapFree(GetProcessHeap(), 0, p); return; }
    g_panels[P_MENU] = p;
    if (pGetDpiForWindow) p->dpi = pGetDpiForWindow(w);
    else { HDC dc = GetDC(NULL); p->dpi = GetDeviceCaps(dc, LOGPIXELSY); ReleaseDC(NULL, dc); }
    make_fonts(p);
    if (pDwmSetWindowAttribute) {
        DWORD round = 2;   /* DWMWA_WINDOW_CORNER_PREFERENCE = DWMWCP_ROUND (Windows 11) */
        p->rounded = SUCCEEDED(pDwmSetWindowAttribute(w, 33, &round, sizeof round));
    }
    /* open above-left of the cursor (the tray is usually bottom-right), kept on the screen */
    int ww = S(MENU_W), wh = S(menu_height(p));
    MONITORINFO mi; ZeroMemory(&mi, sizeof mi); mi.cbSize = sizeof mi;
    GetMonitorInfoW(MonitorFromPoint(pt, MONITOR_DEFAULTTONEAREST), &mi);
    RECT a = mi.rcWork;
    int x = pt.x - ww, y = pt.y - wh;
    if (x < a.left) x = pt.x;
    if (y < a.top) y = pt.y;
    if (x + ww > a.right) x = a.right - ww;
    if (y + wh > a.bottom) y = a.bottom - wh;
    if (x < a.left) x = a.left;
    if (y < a.top) y = a.top;
    SetWindowPos(w, HWND_TOPMOST, x, y, ww, wh, SWP_NOACTIVATE);
    SetForegroundWindow(owner);   /* we got the tray click, so this is allowed */
    ShowWindow(w, SW_SHOW);
    SetForegroundWindow(w);
    SetFocus(w);
    SetTimer(w, 1, 50, NULL);
}

void ui_lists_changed(void) {
    for (int i = 0; i < P_COUNT; i++) if (g_panels[i]) {
        g_panels[i]->hover = -1;
        InvalidateRect(g_panels[i]->wnd, NULL, FALSE);
    }
}

void ui_init(HINSTANCE inst) {
    g_inst = inst;
    INITCOMMONCONTROLSEX icc = { sizeof icc, ICC_STANDARD_CLASSES };
    InitCommonControlsEx(&icc);
    GdiplusStartupInput in = { 1, NULL, FALSE, FALSE };
    GdiplusStartup(&g_gdipToken, &in, NULL);
    HMODULE u = GetModuleHandleW(L"user32.dll");
    pGetDpiForWindow = (UINT (WINAPI *)(HWND))(void *)GetProcAddress(u, "GetDpiForWindow");
    pAdjustWindowRectExForDpi = (BOOL (WINAPI *)(LPRECT, DWORD, BOOL, DWORD, UINT))(void *)GetProcAddress(u, "AdjustWindowRectExForDpi");
    WNDCLASSW wc = {0};
    wc.lpfnWndProc = panel_proc; wc.hInstance = inst; wc.lpszClassName = PANEL_CLASS;
    wc.hCursor = LoadCursorW(NULL, IDC_ARROW);
    RegisterClassW(&wc);
    wc.lpszClassName = MENU_CLASS;
    wc.style = CS_DROPSHADOW;
    RegisterClassW(&wc);
    HMODULE dwm = LoadLibraryW(L"dwmapi.dll");
    if (dwm) pDwmSetWindowAttribute = (HRESULT (WINAPI *)(HWND, DWORD, LPCVOID, DWORD))(void *)GetProcAddress(dwm, "DwmSetWindowAttribute");
}
