/* Shared between main.c (tray, hook, settings) and ui.c (the program's windows). */
#ifndef LS_APP_H
#define LS_APP_H
#include <windows.h>

#define APP_NAME   L"НеТаМова"
#define APP_VER    L"1.3"
#define APP_SUB    L"Перемикач розкладки · версія " APP_VER
#define APP_AUTHOR L"Федір Кавінський"

/* One line of a list file (excluded_apps.txt / exceptions.txt). */
enum { LL_BLANK, LL_COMMENT, LL_GROUP, LL_ON, LL_OFF };
typedef struct { WCHAR text[64]; BYTE kind; } LLine;
typedef struct { LLine *v; int n, cap; } LList;

/* ---- word exceptions (UI thread only) ---- */
const LList *words_model(void);
int  words_add(const WCHAR *w);        /* 1 if added */
void words_delete(const WCHAR *w);
void words_reload(void);
/* "ghbdsn" -> "привіт": the same keys on the other layout ("" if unknown) */
void convert_word(const WCHAR *in, WCHAR *out, int cap);

/* ---- the user's replacements, replacements.txt (UI thread only) ---- */
typedef struct { WCHAR from[32]; WCHAR to[128]; } Repl;
int  reps_count(void);
const Repl *reps_get(int i);
int  reps_add(const WCHAR *from, const WCHAR *to);   /* replaces an existing "from" */
void reps_delete(int i);

/* ---- excluded programs (UI thread only) ---- */
const LList *apps_model(void);
void apps_set(const WCHAR *exe, int excluded);   /* adds the program if it is not listed */
void apps_delete(const WCHAR *exe);
const WCHAR *app_friendly_name(const WCHAR *exe);  /* NULL if unknown */
void apps_open_file(void);

/* ---- lists.c setup ---- */
void lists_init(const WCHAR *dir);
int  lists_poll(void);                 /* reloads files edited elsewhere; 1 if anything changed */
int  app_excluded(const WCHAR *exe);   /* any thread */
LONG apps_version(void);               /* any thread: changes whenever the program list changes */

/* ---- tray menu: commands it sends to the owner window as WM_COMMAND ---- */
enum { ID_ENABLE = 100, ID_DSHIFT, ID_AUTOSTART, ID_EXCEPTIONS, ID_APP_TOGGLE, ID_APPS_EDIT, ID_ABOUT, ID_EXIT,
       ID_FIX_BASIC, ID_FIX_TYPOS, ID_FIX_SPACES, ID_FIX_BRANDS, ID_FIX_BRANDS_CYR, ID_REPLACEMENTS };
typedef struct {
    int enabled, dshift, autostart;
    int fixBasic, fixTypos, fixSpaces, fixBrands, fixBrandsCyr;   /* autocorrect switches */
    int lang;              /* 0 = UA, 1 = EN */
    int excluded;          /* the active program is in the exclusion list */
    WCHAR app[64];         /* its name for the user; "" = none */
} UiMenu;

/* ---- ui.c ---- */
void  ui_init(HINSTANCE inst);
HICON ui_tile_icon(int lang, int enabled, int size);   /* lang: 0 = UA, 1 = EN */
void  ui_show_about(void);
void  ui_show_words(void);
void  ui_show_apps(void);
void  ui_show_reps(void);
void  ui_lists_changed(void);
void  ui_show_menu(HWND owner, const UiMenu *m);   /* the tray menu, at the cursor */   /* repaint open windows */

#endif
