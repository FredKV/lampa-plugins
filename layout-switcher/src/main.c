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
#include <shlobj.h>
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

enum { ID_ENABLE = 100, ID_DSHIFT, ID_AUTOSTART, ID_EXCEPTIONS, ID_APP_TOGGLE, ID_APPS_EDIT, ID_ABOUT, ID_EXIT };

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
static int g_trayAdded;          /* the tray may not be ready yet right after logon */
static int g_langIcon = ICON_UA;
static volatile LONG g_enabled = 1, g_doubleShift = 1;
static WCHAR g_dir[MAX_PATH], g_ini[MAX_PATH], g_excFile[MAX_PATH], g_appsFile[MAX_PATH];

/* Programs where the switcher is completely off (remote desktops, VMs, password managers...).
   Guarded by g_appsLock: read by the hook thread, changed by the UI thread. */
#define MAXAPPS 256
static WCHAR g_apps[MAXAPPS][64]; static int g_appsN;
static CRITICAL_SECTION g_appsLock;
static volatile LONG g_appsVer;
static FILETIME g_appsTime;
static WCHAR g_menuApp[64];      /* the program the tray menu offers to switch off/on */
static int g_fgExcluded;         /* UI thread: is the active program excluded */

static const char *DEFAULT_APPS =
    "\xEF\xBB\xBF# Програми, у яких перемикач розкладки повністю вимкнений.\r\n"
    "# Один exe-файл на рядок. Рядки з # — коментарі. Зміни застосовуються автоматично.\r\n"
    "\r\n"
    "# Віддалений робочий стіл: поля паролів усередині не видно\r\n"
    "mstsc.exe\r\nmsrdc.exe\r\nRDCMan.exe\r\nmRemoteNG.exe\r\n"
    "# Citrix\r\nwfica32.exe\r\nCDViewer.exe\r\n"
    "# Віддалений доступ\r\nTeamViewer.exe\r\nAnyDesk.exe\r\nrustdesk.exe\r\n"
    "# Віртуальні машини\r\nvmware.exe\r\nvmplayer.exe\r\nvmware-vmx.exe\r\nVirtualBoxVM.exe\r\nvmconnect.exe\r\n"
    "# Програми на Java (поля паролів у них не розпізнаються)\r\njava.exe\r\njavaw.exe\r\n"
    "# Менеджери паролів\r\nKeePass.exe\r\nKeePassXC.exe\r\n1Password.exe\r\nBitwarden.exe\r\n";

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

/* ---- excluded programs ---- */

static void exe_of_window(HWND w, WCHAR *out, int cap) {
    out[0] = 0;
    DWORD pid = 0; GetWindowThreadProcessId(w, &pid);
    if (!pid) return;
    HANDLE h = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, FALSE, pid);
    if (!h) return;
    WCHAR path[MAX_PATH]; DWORD n = MAX_PATH;
    if (QueryFullProcessImageNameW(h, 0, path, &n)) {
        WCHAR *b = wcsrchr(path, L'\\');
        lstrcpynW(out, b ? b + 1 : path, cap);
    }
    CloseHandle(h);
}

static int app_excluded(const WCHAR *exe) {
    if (!exe[0]) return 0;
    int r = 0;
    EnterCriticalSection(&g_appsLock);
    for (int i = 0; i < g_appsN && !r; i++) if (!lstrcmpiW(g_apps[i], exe)) r = 1;
    LeaveCriticalSection(&g_appsLock);
    return r;
}

/* hook thread: cached per foreground window and list version */
static int fg_excluded(HWND fg) {
    static HWND cachedFg; static LONG cachedVer = -1; static int cached;
    if (fg != cachedFg || cachedVer != g_appsVer) {
        WCHAR exe[64]; exe_of_window(fg, exe, 64);
        cached = app_excluded(exe); cachedFg = fg; cachedVer = g_appsVer;
    }
    return cached;
}

static int file_time(const WCHAR *path, FILETIME *ft) {
    WIN32_FILE_ATTRIBUTE_DATA d;
    if (!GetFileAttributesExW(path, GetFileExInfoStandard, &d)) return 0;
    *ft = d.ftLastWriteTime; return 1;
}

static void load_apps(void) {
    HANDLE f = CreateFileW(g_appsFile, GENERIC_WRITE, 0, NULL, CREATE_NEW, 0, NULL);
    if (f != INVALID_HANDLE_VALUE) {            /* first run: write the default list */
        DWORD wr; WriteFile(f, DEFAULT_APPS, (DWORD)strlen(DEFAULT_APPS), &wr, NULL); CloseHandle(f);
    }
    static WCHAR tmp[MAXAPPS][64]; int n = 0;
    f = CreateFileW(g_appsFile, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE, NULL, OPEN_EXISTING, 0, NULL);
    if (f != INVALID_HANDLE_VALUE) {
        char buf[32768]; DWORD rd = 0;
        ReadFile(f, buf, sizeof buf - 1, &rd, NULL); buf[rd] = 0; CloseHandle(f);
        char *p = buf;
        if (rd >= 3 && (BYTE)p[0] == 0xEF && (BYTE)p[1] == 0xBB && (BYTE)p[2] == 0xBF) p += 3;
        while (*p && n < MAXAPPS) {
            char *e = p; while (*e && *e != '\r' && *e != '\n') e++;
            char save = *e; *e = 0;
            while (*p == ' ' || *p == '\t') p++;
            char *t = p + strlen(p); while (t > p && (t[-1] == ' ' || t[-1] == '\t')) *--t = 0;
            if (*p && *p != '#' && MultiByteToWideChar(CP_UTF8, 0, p, -1, tmp[n], 64) > 1) n++;
            *e = save; p = e; while (*p == '\r' || *p == '\n') p++;
        }
    }
    EnterCriticalSection(&g_appsLock);
    memcpy(g_apps, tmp, sizeof(tmp[0]) * n); g_appsN = n;
    LeaveCriticalSection(&g_appsLock);
    file_time(g_appsFile, &g_appsTime);
    InterlockedIncrement(&g_appsVer);
}

/* Adds or removes one program, keeping the rest of the file (comments included) as it is. */
static void toggle_app(const WCHAR *exe) {
    if (!exe[0]) return;
    char name[256];
    if (WideCharToMultiByte(CP_UTF8, 0, exe, -1, name, sizeof name, NULL, NULL) <= 1) return;
    if (!app_excluded(exe)) {
        HANDLE f = CreateFileW(g_appsFile, FILE_APPEND_DATA, FILE_SHARE_READ, NULL, OPEN_ALWAYS, 0, NULL);
        if (f != INVALID_HANDLE_VALUE) {
            DWORD wr; WriteFile(f, "\r\n", 2, &wr, NULL); WriteFile(f, name, (DWORD)strlen(name), &wr, NULL);
            CloseHandle(f);
        }
    } else {
        HANDLE f = CreateFileW(g_appsFile, GENERIC_READ, FILE_SHARE_READ, NULL, OPEN_EXISTING, 0, NULL);
        if (f == INVALID_HANDLE_VALUE) return;
        static char in[32768], out[32768]; DWORD rd = 0, o = 0;
        ReadFile(f, in, sizeof in - 1, &rd, NULL); in[rd] = 0; CloseHandle(f);
        char *p = in;
        while (*p) {
            char *e = p; while (*e && *e != '\n') e++;
            if (*e == '\n') e++;
            char line[512]; int len = (int)(e - p); if (len > 511) len = 511;
            memcpy(line, p, len); line[len] = 0;
            char *t = line + len; while (t > line && (t[-1] == '\r' || t[-1] == '\n' || t[-1] == ' ' || t[-1] == '\t')) *--t = 0;
            char *h = line; while (*h == ' ' || *h == '\t') h++;
            if (lstrcmpiA(h, name)) { memcpy(out + o, p, e - p); o += (DWORD)(e - p); }
            p = e;
        }
        f = CreateFileW(g_appsFile, GENERIC_WRITE, 0, NULL, CREATE_ALWAYS, 0, NULL);
        if (f != INVALID_HANDLE_VALUE) { DWORD wr; WriteFile(f, out, o, &wr, NULL); CloseHandle(f); }
    }
    load_apps();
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
    if (fg_excluded(fg) || in_password_field(fg)) { reset_all(); return; }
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
    if (fg_excluded(fg) || in_password_field(fg)) { reset_all(); return CallNextHookEx(NULL, code, wp, lp); }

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

/* ---- start with Windows ----
   Two ways, so that it works even where one is blocked by a company policy:
   1) HKCU\...\Run value; 2) a shortcut in the user's Startup folder.
   Windows also keeps an on/off switch for each entry (Task Manager > Startup apps,
   "StartupApproved"); when the user turns autostart on here, that switch is set to "on". */
static const WCHAR *RUN_KEY = L"Software\\Microsoft\\Windows\\CurrentVersion\\Run";
static const WCHAR *APPROVED_RUN = L"Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\StartupApproved\\Run";
static const WCHAR *APPROVED_DIR = L"Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\StartupApproved\\StartupFolder";
#define RUN_NAME L"LayoutSwitcher"
#define LNK_NAME L"LayoutSwitcher.lnk"

static void exe_path(WCHAR *p) { GetModuleFileNameW(NULL, p, MAX_PATH); }

static int startup_lnk(WCHAR *out) {
    WCHAR dir[MAX_PATH];
    if (FAILED(SHGetFolderPathW(NULL, CSIDL_STARTUP, NULL, 0, dir))) return 0;
    swprintf(out, MAX_PATH, L"%ls\\%ls", dir, LNK_NAME);
    return 1;
}

/* 1 = enabled or no record, 0 = switched off in Task Manager */
static int approved(const WCHAR *key, const WCHAR *name) {
    HKEY k; BYTE v[16]; DWORD sz = sizeof v;
    if (RegOpenKeyExW(HKEY_CURRENT_USER, key, 0, KEY_READ, &k)) return 1;
    LONG r = RegQueryValueExW(k, name, NULL, NULL, v, &sz);
    RegCloseKey(k);
    return r != ERROR_SUCCESS || sz < 1 || (v[0] & 1) == 0;   /* 02/06 = on, 03/07 = off */
}
static void set_approved(const WCHAR *key, const WCHAR *name) {
    HKEY k;
    if (RegOpenKeyExW(HKEY_CURRENT_USER, key, 0, KEY_QUERY_VALUE | KEY_SET_VALUE, &k)) return;
    if (RegQueryValueExW(k, name, NULL, NULL, NULL, NULL) == ERROR_SUCCESS) {
        BYTE on[12] = { 2 };
        RegSetValueExW(k, name, 0, REG_BINARY, on, sizeof on);
    }
    RegCloseKey(k);
}

/* Run value present, pointing at this exe, not switched off */
static int run_ok(void) {
    HKEY k; WCHAR v[MAX_PATH * 2], want[MAX_PATH + 4], path[MAX_PATH]; DWORD sz = sizeof v - sizeof(WCHAR), type;
    if (RegOpenKeyExW(HKEY_CURRENT_USER, RUN_KEY, 0, KEY_READ, &k)) return 0;
    LONG r = RegQueryValueExW(k, RUN_NAME, NULL, &type, (BYTE *)v, &sz);
    RegCloseKey(k);
    if (r != ERROR_SUCCESS) return 0;
    v[sz / sizeof(WCHAR)] = 0;
    exe_path(path); swprintf(want, MAX_PATH + 4, L"\"%ls\"", path);
    return !lstrcmpiW(v, want) && approved(APPROVED_RUN, RUN_NAME);
}

static int lnk_ok(void) {
    WCHAR lnk[MAX_PATH];
    return startup_lnk(lnk) && GetFileAttributesW(lnk) != INVALID_FILE_ATTRIBUTES && approved(APPROVED_DIR, LNK_NAME);
}

static int autostart_get(void) { return run_ok() || lnk_ok(); }

static HRESULT make_lnk(const WCHAR *lnk, const WCHAR *target) {
    IShellLinkW *sl = NULL; IPersistFile *pf = NULL;
    HRESULT hr = CoCreateInstance(&CLSID_ShellLink, NULL, CLSCTX_INPROC_SERVER, &IID_IShellLinkW, (void **)&sl);
    if (FAILED(hr)) return hr;
    WCHAR dir[MAX_PATH]; lstrcpynW(dir, target, MAX_PATH);
    WCHAR *sl_ = wcsrchr(dir, L'\\'); if (sl_) *sl_ = 0;
    IShellLinkW_SetPath(sl, target);
    IShellLinkW_SetWorkingDirectory(sl, dir);
    IShellLinkW_SetDescription(sl, APP_NAME);
    hr = IShellLinkW_QueryInterface(sl, &IID_IPersistFile, (void **)&pf);
    if (SUCCEEDED(hr)) { hr = IPersistFile_Save(pf, lnk, TRUE); IPersistFile_Release(pf); }
    IShellLinkW_Release(sl);
    return hr;
}

static void autostart_set(int on) {
    WCHAR path[MAX_PATH], lnk[MAX_PATH]; exe_path(path);
    int haveLnk = startup_lnk(lnk);
    HKEY k;
    if (!on) {
        if (!RegOpenKeyExW(HKEY_CURRENT_USER, RUN_KEY, 0, KEY_SET_VALUE, &k)) { RegDeleteValueW(k, RUN_NAME); RegCloseKey(k); }
        if (haveLnk) DeleteFileW(lnk);
        return;
    }
    /* 1) registry */
    LONG err = RegOpenKeyExW(HKEY_CURRENT_USER, RUN_KEY, 0, KEY_SET_VALUE, &k);
    if (!err) {
        WCHAR v[MAX_PATH + 4]; swprintf(v, MAX_PATH + 4, L"\"%ls\"", path);
        err = RegSetValueExW(k, RUN_NAME, 0, REG_SZ, (BYTE *)v, (DWORD)((wcslen(v) + 1) * sizeof(WCHAR)));
        RegCloseKey(k);
    }
    set_approved(APPROVED_RUN, RUN_NAME);
    /* 2) Startup folder shortcut (also replaces a shortcut to an old location of the exe) */
    HRESULT hr = haveLnk ? make_lnk(lnk, path) : E_FAIL;
    set_approved(APPROVED_DIR, LNK_NAME);

    if (autostart_get()) {
        WCHAR dl[MAX_PATH]; GetEnvironmentVariableW(L"USERPROFILE", dl, MAX_PATH); wcscat(dl, L"\\Downloads\\");
        if (!_wcsnicmp(path, dl, wcslen(dl)))
            MessageBoxW(g_wnd, L"Автозапуск увімкнено.\n\nПорада: програма лежить у папці «Завантаження». "
                L"Якщо її звідти перемістити або видалити, автозапуск перестане працювати — "
                L"краще покладіть exe в постійну папку (наприклад, Документи\\LayoutSwitcher) "
                L"і ввімкніть автозапуск ще раз уже звідти.", APP_NAME, MB_ICONINFORMATION);
        return;
    }
    WCHAR msg[700];
    swprintf(msg, 700, L"Не вдалося ввімкнути автозапуск.\n\n"
        L"Реєстр (HKCU\\…\\Run): помилка %ld\nЯрлик у папці «Автозавантаження»: помилка 0x%08lX\n\n"
        L"Схоже, на цьому комп'ютері автозапуск програм заборонений політикою компанії. "
        L"Програму можна запускати вручну після входу в Windows.", err, (unsigned long)hr);
    MessageBoxW(g_wnd, msg, APP_NAME, MB_ICONWARNING);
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
    int active = g_enabled && !g_fgExcluded;
    HICON ic = g_icons[g_langIcon][active];
    WCHAR tip[128];
    swprintf(tip, 128, L"%ls — %ls%ls%ls", APP_NAME, g_langIcon == ICON_EN ? L"англійська" : L"українська",
             !g_enabled ? L" (на паузі)" : g_fgExcluded ? L"\nвимкнено в " : L"", g_enabled && g_fgExcluded ? g_menuApp : L"");
    if (g_trayAdded && ic == g_shownIcon && !wcscmp(tip, g_nid.szTip)) return;
    g_shownIcon = ic;
    g_nid.hIcon = ic;
    wcscpy(g_nid.szTip, tip);
    if (!g_trayAdded) g_trayAdded = Shell_NotifyIconW(NIM_ADD, &g_nid);
    else if (!Shell_NotifyIconW(NIM_MODIFY, &g_nid)) g_trayAdded = Shell_NotifyIconW(NIM_ADD, &g_nid);
}

/* Follows the layout of the active window so the icon shows the current language. */
static void poll_layout(void) {
    HWND fg = GetForegroundWindow();
    if (fg) {
        WCHAR cls[64] = L"";
        GetClassNameW(fg, cls, 64);
        WCHAR exe[64]; exe_of_window(fg, exe, 64);
        /* While the user clicks the tray icon, focus is on Windows' own shell (taskbar, the
           Windows 11 hidden-icons panel, desktop, Alt+Tab...), which all belong to explorer.exe.
           Ignore those and keep the last real program; real File Explorer windows still count. */
        int shell = fg == g_wnd || !wcscmp(cls, L"Shell_TrayWnd") || !wcscmp(cls, L"NotifyIconOverflowWindow") ||
                    (!lstrcmpiW(exe, L"explorer.exe") && wcscmp(cls, L"CabinetWClass"));
        if (!shell && exe[0]) {
            int l = lang_of(fg_layout(fg));
            if (l == LANG_EN) g_langIcon = ICON_EN;
            else if (l == LANG_UK) g_langIcon = ICON_UA;
            lstrcpynW(g_menuApp, exe, 64);
            g_fgExcluded = app_excluded(g_menuApp);
        }
    }
    FILETIME ft;   /* the list was edited in Notepad: reload it */
    if (file_time(g_appsFile, &ft) && CompareFileTime(&ft, &g_appsTime)) { load_apps(); g_fgExcluded = app_excluded(g_menuApp); }
    update_tray();
}

static void show_menu(HWND w) {
    HMENU m = CreatePopupMenu();
    AppendMenuW(m, MF_STRING | (g_enabled ? MF_CHECKED : 0), ID_ENABLE, L"Автоперемикання увімкнено");
    AppendMenuW(m, MF_STRING | (g_doubleShift ? MF_CHECKED : 0), ID_DSHIFT, L"Подвійний Shift = виправити слово");
    AppendMenuW(m, MF_STRING | (autostart_get() ? MF_CHECKED : 0), ID_AUTOSTART, L"Запускати разом з Windows");
    AppendMenuW(m, MF_SEPARATOR, 0, NULL);
    if (g_menuApp[0]) {
        WCHAR t[128];
        if (!lstrcmpiW(g_menuApp, L"explorer.exe")) swprintf(t, 128, L"Вимкнути в Провіднику Windows (explorer.exe)");
        else swprintf(t, 128, L"Вимкнути в «%ls»", g_menuApp);
        AppendMenuW(m, MF_STRING | (app_excluded(g_menuApp) ? MF_CHECKED : 0), ID_APP_TOGGLE, t);
    }
    AppendMenuW(m, MF_STRING, ID_APPS_EDIT, L"Програми-виключення…");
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
    L"У віддаленому робочому столі, Citrix, віртуальних машинах, Java-програмах і менеджерах паролів "
    L"програма вимкнена (список — меню «Програми-виключення»). Будь-яку програму можна вимкнути "
    L"пунктом «Вимкнути в …» у меню, поки вона активна.\n"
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
        case ID_APP_TOGGLE:
            toggle_app(g_menuApp); g_fgExcluded = app_excluded(g_menuApp); update_tray(); break;
        case ID_APPS_EDIT:
            load_apps();   /* creates the file with the default list if it is missing */
            ShellExecuteW(w, L"open", L"notepad.exe", g_appsFile, NULL, SW_SHOWNORMAL);
            break;
        case ID_ABOUT: MessageBoxW(w, ABOUT_TEXT, APP_NAME, MB_ICONINFORMATION); break;
        case ID_EXIT: DestroyWindow(w); break;
        }
        return 0;
    case WM_DESTROY:
        Shell_NotifyIconW(NIM_DELETE, &g_nid);
        PostQuitMessage(0);
        return 0;
    }
    if (msg == taskbarCreated && taskbarCreated) { g_trayAdded = 0; update_tray(); return 0; }
    return DefWindowProcW(w, msg, wp, lp);
}

int WINAPI wWinMain(HINSTANCE inst, HINSTANCE prev, PWSTR cmd, int show) {
    (void)prev; (void)cmd; (void)show;
    g_inst = inst;
    HANDLE mutex = CreateMutexW(NULL, TRUE, L"Local\\LayoutSwitcher_single_instance");
    if (GetLastError() == ERROR_ALREADY_EXISTS) {
        MessageBoxW(NULL, L"Програма вже запущена — шукайте жовту іконку UA/EN у треї.", APP_NAME, MB_ICONINFORMATION);
        return 0;
    }

    GetModuleFileNameW(NULL, g_dir, MAX_PATH);
    WCHAR *slash = wcsrchr(g_dir, L'\\'); if (slash) slash[1] = 0;
    swprintf(g_ini, MAX_PATH, L"%lssettings.ini", g_dir);
    swprintf(g_excFile, MAX_PATH, L"%lsexceptions.txt", g_dir);
    swprintf(g_appsFile, MAX_PATH, L"%lsexcluded_apps.txt", g_dir);
    InitializeCriticalSection(&g_appsLock);
    load_apps();
    g_enabled = GetPrivateProfileIntW(L"main", L"Enabled", 1, g_ini);
    g_doubleShift = GetPrivateProfileIntW(L"main", L"DoubleShift", 1, g_ini);

    CoInitializeEx(NULL, COINIT_APARTMENTTHREADED);   /* for the Startup-folder shortcut */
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
    g_trayAdded = Shell_NotifyIconW(NIM_ADD, &g_nid);
    poll_layout();   /* the timer keeps retrying until the icon is in the tray */

    CreateThread(NULL, 0, password_watch_thread, NULL, 0, NULL);
    CreateThread(NULL, 0, hook_thread, NULL, 0, NULL);

    MSG m;
    while (GetMessageW(&m, NULL, 0, 0) > 0) { TranslateMessage(&m); DispatchMessageW(&m); }
    if (mutex) CloseHandle(mutex);
    return 0;
}
