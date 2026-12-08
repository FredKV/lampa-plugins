/* LayoutSwitcher: portable automatic UA <-> EN keyboard layout switcher for Windows.
 *
 * A low-level keyboard hook (on its own thread) records the keys of the word being typed.
 * When the word ends (space, Enter, Tab, punctuation) the same keys are translated with
 * both installed layouts and core_should_switch() decides whether the user meant the other
 * layout. If so, the word is erased with Backspace, retyped as Unicode text and the
 * foreground window is switched to the other layout.
 *
 * Pause/Break or a double tap of Shift converts the current/last word by hand, and
 * reverts an automatic conversion (the word is then remembered as an exception).
 */
#define WIN32_LEAN_AND_MEAN
#define COBJMACROS
#define _WIN32_WINNT 0x0601
#include <windows.h>
#include <shellapi.h>
#include <ole2.h>
#include <uiautomation.h>
#include <stdio.h>
#include <wchar.h>
#include "core.h"
#include "icons.h"

#define APP_NAME   L"Перемикач розкладки"
#define APP_CLASS  L"LayoutSwitcherWnd"
#define WM_TRAY    (WM_APP + 1)
#define WM_DOWORK  (WM_APP + 2)
#define MAXK       48
#define TAP_MS     400

enum { ID_ENABLE = 100, ID_DSHIFT, ID_AUTOSTART, ID_EXCEPTIONS, ID_ABOUT, ID_EXIT };

typedef struct { DWORD vk, scan; BYTE shift, caps; } Key;

typedef struct {
    Key keys[MAXK]; int n;
    HKL hklCur, hklAlt;
    WCHAR curStr[MAXK + 1], altStr[MAXK + 1];
    int hasTerm; DWORD termVk; WCHAR termCur, termAlt;   /* terminator typed after the word */
    int converted;   /* the text on screen is currently altStr */
    int autoConv;    /* converted automatically (reverting adds an exception) */
} Record;

typedef struct {
    int backspaces;
    WCHAR text[MAXK + 1];
    int termKind; DWORD termVk; WCHAR termCh;   /* 0 none, 1 virtual key, 2 character */
    HKL switchTo; HWND fg;
    WCHAR exception[MAXK + 1];
} Work;

static HWND g_wnd;
static HINSTANCE g_inst;
static NOTIFYICONDATAW g_nid;
static HICON g_icons[2][2];    /* [ICON_UA/ICON_EN][paused/enabled] */
static HICON g_shownIcon;
static int g_langIcon = ICON_UA;
static volatile LONG g_enabled = 1, g_doubleShift = 1;
static WCHAR g_dir[MAX_PATH], g_ini[MAX_PATH], g_excFile[MAX_PATH];

/* hook-thread state */
static Key g_cur[MAXK]; static int g_curN;
static Record g_last; static int g_lastValid;
static HWND g_lastFg;
static volatile LONG g_uiaPassword;   /* set by the UI Automation watcher thread */
static int g_shiftClean, g_shiftHeld; static DWORD g_lastTap;

/* ------------------------------------------------------------------ helpers */

static int lang_of(HKL h) {
    switch (PRIMARYLANGID(LOWORD((UINT_PTR)h))) {
        case LANG_UKRAINIAN: return LANG_UK;
        case LANG_ENGLISH:   return LANG_EN;
    }
    return LANG_NONE;
}

static HKL find_layout(int lang) {
    HKL list[32]; int n = GetKeyboardLayoutList(32, list);
    for (int i = 0; i < n; i++) if (lang_of(list[i]) == lang) return list[i];
    return NULL;
}

static HKL fg_layout(HWND fg) {
    GUITHREADINFO gti; ZeroMemory(&gti, sizeof gti); gti.cbSize = sizeof gti;
    DWORD tid = GetWindowThreadProcessId(fg, NULL);
    if (GetGUIThreadInfo(tid, &gti) && gti.hwndFocus)
        tid = GetWindowThreadProcessId(gti.hwndFocus, NULL);
    return GetKeyboardLayout(tid);
}

static WCHAR translate(const Key *k, HKL hkl) {
    BYTE ks[256] = {0}; WCHAR buf[8];
    if (k->shift) ks[VK_SHIFT] = ks[VK_LSHIFT] = 0x80;
    if (k->caps) ks[VK_CAPITAL] = 0x01;
    int r = ToUnicodeEx(k->vk, k->scan, ks, buf, 8, 0x4 /* do not change keyboard state */, hkl);
    return r == 1 ? buf[0] : 0;
}

static int is_word_char(WCHAR c) {
    return c && (IsCharAlphaW(c) || c == L'\'' || c == 0x2019 || c == 0x2BC);
}

static void reset_all(void) { g_curN = 0; g_lastValid = 0; }

static void keys_to_str(const Key *keys, int n, HKL hkl, WCHAR *out) {
    int j = 0;
    for (int i = 0; i < n; i++) { WCHAR c = translate(&keys[i], hkl); if (c) out[j++] = c; }
    out[j] = 0;
}

static void post_work(Work *w) {
    Work *p = HeapAlloc(GetProcessHeap(), 0, sizeof *p);
    if (!p) return;
    *p = *w;
    if (!PostMessageW(g_wnd, WM_DOWORK, 0, (LPARAM)p)) HeapFree(GetProcessHeap(), 0, p);
}

static void set_term(Work *w, const Record *r, int toAlt) {
    if (!r->hasTerm) { w->termKind = 0; return; }
    if (r->termVk == VK_SPACE || r->termVk == VK_RETURN || r->termVk == VK_TAB) {
        w->termKind = 1; w->termVk = r->termVk;
    } else {
        w->termKind = 2; w->termCh = toAlt ? r->termAlt : r->termCur;
        if (!w->termCh) w->termKind = 0;
    }
}

/* Toggle the text of a record between curStr and altStr. */
static void toggle_record(Record *r, HWND fg) {
    Work w; ZeroMemory(&w, sizeof w);
    int toAlt = !r->converted;
    const WCHAR *onScreen = r->converted ? r->altStr : r->curStr;
    w.backspaces = (int)wcslen(onScreen) + (r->hasTerm ? 1 : 0);
    wcscpy(w.text, toAlt ? r->altStr : r->curStr);
    set_term(&w, r, toAlt);
    w.switchTo = toAlt ? r->hklAlt : r->hklCur;
    w.fg = fg;
    if (!toAlt && r->autoConv) {          /* a wrong automatic fix: never touch this word again */
        core_add_exception(r->curStr);     /* the exception set is only used on this thread */
        wcscpy(w.exception, r->curStr);    /* the UI thread appends it to exceptions.txt */
    }
    r->converted = toAlt;
    if (!toAlt) r->autoConv = 0;
    post_work(&w);
}

static int fill_record(Record *r, HWND fg) {
    r->hklCur = fg_layout(fg);
    int cl = lang_of(r->hklCur);
    if (cl == LANG_NONE) return 0;
    r->hklAlt = find_layout(cl == LANG_UK ? LANG_EN : LANG_UK);
    if (!r->hklAlt) return 0;
    memcpy(r->keys, g_cur, sizeof(Key) * g_curN); r->n = g_curN;
    keys_to_str(r->keys, r->n, r->hklCur, r->curStr);
    keys_to_str(r->keys, r->n, r->hklAlt, r->altStr);
    r->hasTerm = 0; r->converted = 0; r->autoConv = 0;
    return r->curStr[0] && r->altStr[0];
}

/* Password fields are never touched. Two checks:
   - classic Win32 edit boxes with ES_PASSWORD (asked directly, cheap);
   - everything else (browsers, modern apps) via UI Automation "IsPassword",
     polled on a separate thread because it is a slow cross-process call. */
static int in_password_field(HWND fg) {
    if (g_uiaPassword) return 1;
    GUITHREADINFO gti; ZeroMemory(&gti, sizeof gti); gti.cbSize = sizeof gti;
    if (!GetGUIThreadInfo(GetWindowThreadProcessId(fg, NULL), &gti) || !gti.hwndFocus) return 0;
    WCHAR cls[128] = L"";
    GetClassNameW(gti.hwndFocus, cls, 128);
    CharLowerW(cls);
    return wcsstr(cls, L"edit") && (GetWindowLongW(gti.hwndFocus, GWL_STYLE) & ES_PASSWORD);
}

static DWORD WINAPI password_watch_thread(LPVOID arg) {
    (void)arg;
    if (FAILED(CoInitializeEx(NULL, COINIT_MULTITHREADED))) return 1;
    IUIAutomation *uia = NULL;
    if (FAILED(CoCreateInstance(&CLSID_CUIAutomation, NULL, CLSCTX_INPROC_SERVER, &IID_IUIAutomation, (void **)&uia)) || !uia)
        return 1;
    for (;;) {
        BOOL pw = FALSE;
        if (g_enabled) {
            IUIAutomationElement *el = NULL;
            if (SUCCEEDED(IUIAutomation_GetFocusedElement(uia, &el)) && el) {
                if (FAILED(IUIAutomationElement_get_CurrentIsPassword(el, &pw))) pw = FALSE;
                IUIAutomationElement_Release(el);
            }
        }
        InterlockedExchange(&g_uiaPassword, pw ? 1 : 0);
        Sleep(100);
    }
}

/* Manual conversion: Pause/Break or double Shift. */
static void manual_convert(HWND fg) {
    if (in_password_field(fg)) { reset_all(); return; }
    if (g_curN > 0) {
        if (fill_record(&g_last, fg)) { g_lastValid = 1; toggle_record(&g_last, fg); }
        g_curN = 0;
    } else if (g_lastValid) {
        toggle_record(&g_last, fg);
    }
}

/* ------------------------------------------------------------------ hooks */

static int down(int vk) { return (GetAsyncKeyState(vk) & 0x8000) != 0; }

static LRESULT CALLBACK kb_proc(int code, WPARAM wp, LPARAM lp) {
    if (code != HC_ACTION) return CallNextHookEx(NULL, code, wp, lp);
    KBDLLHOOKSTRUCT *k = (KBDLLHOOKSTRUCT *)lp;
    if (k->flags & LLKHF_INJECTED) return CallNextHookEx(NULL, code, wp, lp);
    DWORD vk = k->vkCode;
    int isDown = (wp == WM_KEYDOWN || wp == WM_SYSKEYDOWN);
    int isShift = (vk == VK_SHIFT || vk == VK_LSHIFT || vk == VK_RSHIFT);

    if (!isDown) {
        if (isShift) {
            g_shiftHeld = 0;
            if (g_shiftClean && g_doubleShift && g_enabled) {
                DWORD now = GetTickCount();
                if (g_lastTap && now - g_lastTap < TAP_MS) { g_lastTap = 0; manual_convert(GetForegroundWindow()); }
                else g_lastTap = now;
            }
            g_shiftClean = 0;
        }
        return CallNextHookEx(NULL, code, wp, lp);
    }

    if (isShift) {
        if (!g_shiftHeld) { g_shiftHeld = 1; g_shiftClean = 1; }
        return CallNextHookEx(NULL, code, wp, lp);
    }
    g_shiftClean = 0; g_lastTap = 0;
    if (!g_enabled) return CallNextHookEx(NULL, code, wp, lp);

    HWND fg = GetForegroundWindow();
    if (fg != g_lastFg) { reset_all(); g_lastFg = fg; }
    /* nothing typed into a password field is recorded or changed */
    if (in_password_field(fg)) { reset_all(); return CallNextHookEx(NULL, code, wp, lp); }

    int ctrl = down(VK_CONTROL), alt = down(VK_MENU), win = down(VK_LWIN) || down(VK_RWIN);

    if (vk == VK_PAUSE && !ctrl && !alt && !win) { manual_convert(fg); return 1; }
    if (vk == VK_CAPITAL) return CallNextHookEx(NULL, code, wp, lp);
    if (ctrl || alt || win || vk == VK_CONTROL || vk == VK_LCONTROL || vk == VK_RCONTROL ||
        vk == VK_MENU || vk == VK_LMENU || vk == VK_RMENU || vk == VK_LWIN || vk == VK_RWIN) {
        reset_all(); return CallNextHookEx(NULL, code, wp, lp);
    }
    if (vk == VK_BACK) {
        if (g_curN > 0) g_curN--; else g_lastValid = 0;
        return CallNextHookEx(NULL, code, wp, lp);
    }

    HKL hCur = fg_layout(fg);
    int cl = lang_of(hCur);
    HKL hAlt = cl == LANG_NONE ? NULL : find_layout(cl == LANG_UK ? LANG_EN : LANG_UK);
    if (!hAlt) { reset_all(); return CallNextHookEx(NULL, code, wp, lp); }

    Key key = { vk, k->scanCode, (BYTE)(down(VK_SHIFT) ? 1 : 0), (BYTE)(GetKeyState(VK_CAPITAL) & 1) };
    WCHAR cCur = translate(&key, hCur), cAlt = translate(&key, hAlt);

    int isTerm = (vk == VK_SPACE || vk == VK_RETURN || vk == VK_TAB);
    if (!isTerm) {
        /* letters and punctuation (e.g. "ghbdsn&" = "привіт?") are collected until whitespace */
        if (is_word_char(cCur) || is_word_char(cAlt) || cCur >= 0x20 || cAlt >= 0x20) {
            if (g_curN < MAXK) g_cur[g_curN++] = key; else g_curN = 0;
            return CallNextHookEx(NULL, code, wp, lp);
        }
        reset_all(); return CallNextHookEx(NULL, code, wp, lp);   /* arrows, F-keys, Esc, Del... */
    }

    /* the word has ended */
    if (g_curN == 0) { g_lastValid = 0; return CallNextHookEx(NULL, code, wp, lp); }
    Record *r = &g_last;
    if (!fill_record(r, fg)) { reset_all(); return CallNextHookEx(NULL, code, wp, lp); }
    g_curN = 0; g_lastValid = 1;
    r->hasTerm = 1; r->termVk = vk; r->termCur = cCur; r->termAlt = cAlt;

    int hasDigit = 0;
    for (int i = 0; r->curStr[i]; i++) if (iswdigit(r->curStr[i])) hasDigit = 1;
    if (!hasDigit && core_should_switch(lang_of(r->hklCur), r->curStr, lang_of(r->hklAlt), r->altStr)) {
        Work w; ZeroMemory(&w, sizeof w);
        w.backspaces = (int)wcslen(r->curStr);          /* the terminator was swallowed */
        wcscpy(w.text, r->altStr);
        set_term(&w, r, 1);
        w.switchTo = r->hklAlt; w.fg = fg;
        r->converted = 1; r->autoConv = 1;
        post_work(&w);
        return 1;
    }
    return CallNextHookEx(NULL, code, wp, lp);
}

static LRESULT CALLBACK mouse_proc(int code, WPARAM wp, LPARAM lp) {
    if (code == HC_ACTION && wp != WM_MOUSEMOVE && wp != WM_MOUSEWHEEL && wp != WM_MOUSEHWHEEL) {
        reset_all(); g_shiftClean = 0; g_lastTap = 0;
    }
    return CallNextHookEx(NULL, code, wp, lp);
}

static DWORD WINAPI hook_thread(LPVOID arg) {
    (void)arg;
    HHOOK kb = SetWindowsHookExW(WH_KEYBOARD_LL, kb_proc, g_inst, 0);
    HHOOK ms = SetWindowsHookExW(WH_MOUSE_LL, mouse_proc, g_inst, 0);
    if (!kb) { MessageBoxW(NULL, L"Не вдалося встановити перехоплення клавіатури.", APP_NAME, MB_ICONERROR); return 1; }
    MSG m;
    while (GetMessageW(&m, NULL, 0, 0) > 0) { TranslateMessage(&m); DispatchMessageW(&m); }
    UnhookWindowsHookEx(kb); if (ms) UnhookWindowsHookEx(ms);
    return 0;
}

/* ------------------------------------------------------------------ worker (UI thread) */

static void add_key(INPUT *in, int *n, WORD vk, WCHAR ch, int unicode) {
    for (int up = 0; up < 2; up++) {
        INPUT *i = &in[(*n)++]; ZeroMemory(i, sizeof *i);
        i->type = INPUT_KEYBOARD;
        if (unicode) { i->ki.wScan = ch; i->ki.dwFlags = KEYEVENTF_UNICODE; }
        else i->ki.wVk = vk;
        if (up) i->ki.dwFlags |= KEYEVENTF_KEYUP;
    }
}

static void save_exception(const WCHAR *w) {
    char utf8[256];
    int n = WideCharToMultiByte(CP_UTF8, 0, w, -1, utf8, sizeof utf8, NULL, NULL);
    if (n <= 1) return;
    HANDLE f = CreateFileW(g_excFile, FILE_APPEND_DATA, FILE_SHARE_READ, NULL, OPEN_ALWAYS, 0, NULL);
    if (f == INVALID_HANDLE_VALUE) return;
    DWORD wr; WriteFile(f, utf8, n - 1, &wr, NULL); WriteFile(f, "\r\n", 2, &wr, NULL);
    CloseHandle(f);
}

static void do_work(Work *w) {
    if (w->switchTo && w->fg) {
        GUITHREADINFO gti; ZeroMemory(&gti, sizeof gti); gti.cbSize = sizeof gti;
        HWND target = w->fg;
        if (GetGUIThreadInfo(GetWindowThreadProcessId(w->fg, NULL), &gti) && gti.hwndFocus) target = gti.hwndFocus;
        PostMessageW(target, WM_INPUTLANGCHANGEREQUEST, 0, (LPARAM)w->switchTo);
        if (target != w->fg) PostMessageW(w->fg, WM_INPUTLANGCHANGEREQUEST, 0, (LPARAM)w->switchTo);
    }
    INPUT in[2 * (MAXK * 2 + 4)]; int n = 0;
    for (int i = 0; i < w->backspaces && i < MAXK + 1; i++) add_key(in, &n, VK_BACK, 0, 0);
    for (int i = 0; w->text[i]; i++) add_key(in, &n, 0, w->text[i], 1);
    if (w->termKind == 1) add_key(in, &n, (WORD)w->termVk, 0, 0);
    else if (w->termKind == 2) add_key(in, &n, 0, w->termCh, 1);
    SendInput(n, in, sizeof(INPUT));
    if (w->exception[0]) save_exception(w->exception);
}

/* ------------------------------------------------------------------ settings & tray */

static void load_exceptions(void) {
    HANDLE f = CreateFileW(g_excFile, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE, NULL, OPEN_EXISTING, 0, NULL);
    if (f == INVALID_HANDLE_VALUE) return;
    DWORD size = GetFileSize(f, NULL), rd = 0;
    if (size == INVALID_FILE_SIZE || size > (8u << 20)) { CloseHandle(f); return; }
    char *buf = HeapAlloc(GetProcessHeap(), 0, size + 1);
    if (!buf) { CloseHandle(f); return; }
    ReadFile(f, buf, size, &rd, NULL); buf[rd] = 0; CloseHandle(f);
    char *p = buf;
    if (rd >= 3 && (BYTE)p[0] == 0xEF && (BYTE)p[1] == 0xBB && (BYTE)p[2] == 0xBF) p += 3;
    while (*p) {
        char *e = p; while (*e && *e != '\r' && *e != '\n') e++;
        char save = *e; *e = 0;
        WCHAR w[MAXK + 1];
        int n = MultiByteToWideChar(CP_UTF8, 0, p, -1, w, MAXK + 1);
        if (n > 1 && w[0] != L'#') core_add_exception(w);
        *e = save; p = e; while (*p == '\r' || *p == '\n') p++;
    }
    HeapFree(GetProcessHeap(), 0, buf);
}

static void save_settings(void) {
    WritePrivateProfileStringW(L"main", L"Enabled", g_enabled ? L"1" : L"0", g_ini);
    WritePrivateProfileStringW(L"main", L"DoubleShift", g_doubleShift ? L"1" : L"0", g_ini);
}

static const WCHAR *RUN_KEY = L"Software\\Microsoft\\Windows\\CurrentVersion\\Run";

static int autostart_get(void) {
    HKEY k; WCHAR v[MAX_PATH * 2]; DWORD sz = sizeof v, type;
    if (RegOpenKeyExW(HKEY_CURRENT_USER, RUN_KEY, 0, KEY_READ, &k)) return 0;
    LONG r = RegQueryValueExW(k, L"LayoutSwitcher", NULL, &type, (BYTE *)v, &sz);
    RegCloseKey(k);
    return r == ERROR_SUCCESS;
}

static void autostart_set(int on) {
    HKEY k;
    if (RegOpenKeyExW(HKEY_CURRENT_USER, RUN_KEY, 0, KEY_SET_VALUE, &k)) return;
    if (on) {
        WCHAR path[MAX_PATH], v[MAX_PATH + 4];
        GetModuleFileNameW(NULL, path, MAX_PATH);
        swprintf(v, MAX_PATH + 4, L"\"%ls\"", path);
        RegSetValueExW(k, L"LayoutSwitcher", 0, REG_SZ, (BYTE *)v, (DWORD)((wcslen(v) + 1) * sizeof(WCHAR)));
    } else RegDeleteValueW(k, L"LayoutSwitcher");
    RegCloseKey(k);
}

/* Tray icons: "UA" / "EN" on a yellow tile, grey when paused. */
static HICON make_icon(int lang, int enabled) {
    int sz = GetSystemMetrics(SM_CXSMICON);
    BITMAPINFO bi; ZeroMemory(&bi, sizeof bi);
    bi.bmiHeader.biSize = sizeof bi.bmiHeader; bi.bmiHeader.biWidth = sz; bi.bmiHeader.biHeight = -sz;
    bi.bmiHeader.biPlanes = 1; bi.bmiHeader.biBitCount = 32;
    void *bits; HDC dc = GetDC(NULL);
    HBITMAP color = CreateDIBSection(dc, &bi, DIB_RGB_COLORS, &bits, NULL, 0);
    ReleaseDC(NULL, dc);
    draw_label((uint32_t *)bits, sz, lang, enabled);
    HBITMAP mask = CreateBitmap(sz, sz, 1, 1, NULL);
    ICONINFO ii = { TRUE, 0, 0, mask, color };
    HICON ic = CreateIconIndirect(&ii);
    DeleteObject(color); DeleteObject(mask);
    return ic;
}

static void update_tray(void) {
    HICON ic = g_icons[g_langIcon][g_enabled ? 1 : 0];
    if (ic == g_shownIcon) return;
    g_shownIcon = ic;
    g_nid.hIcon = ic;
    swprintf(g_nid.szTip, 128, L"%ls — %ls%ls", APP_NAME,
             g_langIcon == ICON_EN ? L"англійська" : L"українська", g_enabled ? L"" : L" (на паузі)");
    Shell_NotifyIconW(NIM_MODIFY, &g_nid);
}

/* Follows the layout of the active window so the icon shows the current language. */
static void poll_layout(void) {
    HWND fg = GetForegroundWindow();
    if (fg) {
        WCHAR cls[64] = L"";
        GetClassNameW(fg, cls, 64);
        /* the taskbar/tray itself is focused while the user clicks the icon: keep the last language */
        if (wcscmp(cls, L"Shell_TrayWnd") && wcscmp(cls, L"NotifyIconOverflowWindow") && fg != g_wnd) {
            int l = lang_of(fg_layout(fg));
            if (l == LANG_EN) g_langIcon = ICON_EN;
            else if (l == LANG_UK) g_langIcon = ICON_UA;
        }
    }
    update_tray();
}

static void show_menu(HWND w) {
    HMENU m = CreatePopupMenu();
    AppendMenuW(m, MF_STRING | (g_enabled ? MF_CHECKED : 0), ID_ENABLE, L"Автоперемикання увімкнено");
    AppendMenuW(m, MF_STRING | (g_doubleShift ? MF_CHECKED : 0), ID_DSHIFT, L"Подвійний Shift = виправити слово");
    AppendMenuW(m, MF_STRING | (autostart_get() ? MF_CHECKED : 0), ID_AUTOSTART, L"Запускати разом з Windows");
    AppendMenuW(m, MF_SEPARATOR, 0, NULL);
    AppendMenuW(m, MF_STRING, ID_EXCEPTIONS, L"Слова-виключення…");
    AppendMenuW(m, MF_STRING, ID_ABOUT, L"Довідка");
    AppendMenuW(m, MF_SEPARATOR, 0, NULL);
    AppendMenuW(m, MF_STRING, ID_EXIT, L"Вихід");
    POINT p; GetCursorPos(&p);
    SetForegroundWindow(w);
    TrackPopupMenu(m, TPM_RIGHTBUTTON, p.x, p.y, 0, w, NULL);
    PostMessageW(w, WM_NULL, 0, 0);
    DestroyMenu(m);
}

static const WCHAR *ABOUT_TEXT =
    L"Перемикач розкладки — автоматично виправляє слова, набрані не в тій розкладці "
    L"(українська ↔ англійська), і перемикає мову.\n\n"
    L"• ghbdsn + пробіл → привіт\n"
    L"• руддщ + пробіл → hello\n\n"
    L"Pause/Break або двічі Shift — перемкнути останнє слово вручну.\n"
    L"Якщо слово виправлено помилково, одразу натисніть Pause (або двічі Shift): "
    L"слово повернеться і більше не виправлятиметься (список — у exceptions.txt).\n\n"
    L"У полях для паролів програма нічого не змінює.\n"
    L"Іконка в треї показує поточну мову: UA або EN; сіра — пауза.\n"
    L"Подвійний клік по іконці в треї — пауза/увімкнення.\n"
    L"Програма портативна: налаштування зберігаються поруч з exe.";

static LRESULT CALLBACK wnd_proc(HWND w, UINT msg, WPARAM wp, LPARAM lp) {
    static UINT taskbarCreated;
    switch (msg) {
    case WM_CREATE:
        taskbarCreated = RegisterWindowMessageW(L"TaskbarCreated");
        SetTimer(w, 1, 300, NULL);
        return 0;
    case WM_TIMER:
        poll_layout();
        return 0;
    case WM_DOWORK: {
        Work *wk = (Work *)lp; do_work(wk); HeapFree(GetProcessHeap(), 0, wk); return 0;
    }
    case WM_TRAY:
        if (LOWORD(lp) == WM_RBUTTONUP || LOWORD(lp) == WM_CONTEXTMENU) show_menu(w);
        else if (LOWORD(lp) == WM_LBUTTONDBLCLK) { g_enabled = !g_enabled; save_settings(); update_tray(); }
        return 0;
    case WM_COMMAND:
        switch (LOWORD(wp)) {
        case ID_ENABLE: g_enabled = !g_enabled; save_settings(); update_tray(); break;
        case ID_DSHIFT: g_doubleShift = !g_doubleShift; save_settings(); break;
        case ID_AUTOSTART: autostart_set(!autostart_get()); break;
        case ID_EXCEPTIONS: {
            HANDLE f = CreateFileW(g_excFile, GENERIC_WRITE, 0, NULL, CREATE_NEW, 0, NULL);
            if (f != INVALID_HANDLE_VALUE) {
                const char *hdr = "\xEF\xBB\xBF# Слова, які ніколи не виправляти (по одному на рядок, як набрано)\r\n";
                DWORD wr; WriteFile(f, hdr, (DWORD)strlen(hdr), &wr, NULL); CloseHandle(f);
            }
            ShellExecuteW(w, L"open", L"notepad.exe", g_excFile, NULL, SW_SHOWNORMAL);
            MessageBoxW(w, L"Після редагування файлу перезапустіть програму, щоб зміни застосувалися.", APP_NAME, MB_ICONINFORMATION);
            break;
        }
        case ID_ABOUT: MessageBoxW(w, ABOUT_TEXT, APP_NAME, MB_ICONINFORMATION); break;
        case ID_EXIT: DestroyWindow(w); break;
        }
        return 0;
    case WM_DESTROY:
        Shell_NotifyIconW(NIM_DELETE, &g_nid);
        PostQuitMessage(0);
        return 0;
    }
    if (msg == taskbarCreated && taskbarCreated) { Shell_NotifyIconW(NIM_ADD, &g_nid); g_shownIcon = NULL; update_tray(); return 0; }
    return DefWindowProcW(w, msg, wp, lp);
}

int WINAPI wWinMain(HINSTANCE inst, HINSTANCE prev, PWSTR cmd, int show) {
    (void)prev; (void)cmd; (void)show;
    g_inst = inst;
    HANDLE mutex = CreateMutexW(NULL, TRUE, L"Local\\LayoutSwitcher_single_instance");
    if (GetLastError() == ERROR_ALREADY_EXISTS) {
        MessageBoxW(NULL, L"Програма вже запущена — шукайте іконку-прапорець у треї.", APP_NAME, MB_ICONINFORMATION);
        return 0;
    }

    GetModuleFileNameW(NULL, g_dir, MAX_PATH);
    WCHAR *slash = wcsrchr(g_dir, L'\\'); if (slash) slash[1] = 0;
    swprintf(g_ini, MAX_PATH, L"%lssettings.ini", g_dir);
    swprintf(g_excFile, MAX_PATH, L"%lsexceptions.txt", g_dir);
    g_enabled = GetPrivateProfileIntW(L"main", L"Enabled", 1, g_ini);
    g_doubleShift = GetPrivateProfileIntW(L"main", L"DoubleShift", 1, g_ini);

    core_init();
    load_exceptions();

    WNDCLASSW wc = {0};
    wc.lpfnWndProc = wnd_proc; wc.hInstance = inst; wc.lpszClassName = APP_CLASS;
    RegisterClassW(&wc);
    g_wnd = CreateWindowExW(0, APP_CLASS, APP_NAME, 0, 0, 0, 0, 0, NULL, NULL, inst, NULL);

    for (int l = 0; l < 2; l++) for (int e = 0; e < 2; e++) g_icons[l][e] = make_icon(l, e);
    g_nid.cbSize = sizeof g_nid; g_nid.hWnd = g_wnd; g_nid.uID = 1;
    g_nid.uFlags = NIF_ICON | NIF_MESSAGE | NIF_TIP;
    g_nid.uCallbackMessage = WM_TRAY; g_nid.hIcon = g_icons[ICON_UA][1];
    wcscpy(g_nid.szTip, APP_NAME);
    Shell_NotifyIconW(NIM_ADD, &g_nid);
    poll_layout();

    CreateThread(NULL, 0, password_watch_thread, NULL, 0, NULL);
    CreateThread(NULL, 0, hook_thread, NULL, 0, NULL);

    MSG m;
    while (GetMessageW(&m, NULL, 0, 0) > 0) { TranslateMessage(&m); DispatchMessageW(&m); }
    if (mutex) CloseHandle(mutex);
    return 0;
}
