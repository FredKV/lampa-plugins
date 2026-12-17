/* НеТаМова (NeTaMova): portable automatic UA <-> EN keyboard layout switcher for Windows.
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
#include <stdarg.h>
#include <wchar.h>
#include "core.h"
#include "app.h"

#define APP_CLASS  L"NeTaMovaWnd"
enum { ICON_UA = 0, ICON_EN = 1 };
#define WM_TRAY    (WM_APP + 1)
#define WM_DOWORK  (WM_APP + 2)
#define WM_SHOWME  (WM_APP + 3)   /* sent by a second copy: "the user is looking for the icon" */
#define AUTO_ARG   L"/autostart"
#define MAXK       48
#define TAP_MS     400
#define HIST       3      /* words kept before the current one, for "z yt" -> "я не" */
#define FIXCAP     160    /* a corrected word or a user replacement ("звпр" -> "З повагою, …") */
#define WTEXT      ((MAXK + 2) * HIST + FIXCAP + 8)


typedef struct { DWORD vk, scan; BYTE shift, caps; } Key;

typedef struct {
    Key keys[MAXK]; int n;
    HKL hklCur, hklAlt;
    WCHAR curStr[MAXK + 1], altStr[MAXK + 1];
    int hasTerm; DWORD termVk; WCHAR termCur, termAlt;   /* terminator typed after the word */
    int converted;   /* the text on screen is currently altStr */
    int autoConv;    /* converted automatically (reverting adds an exception) */
    int fixed;       /* autocorrected: the text on screen is fixStr */
    int fixWord;     /* the fix changed the word itself, not just its first letter */
    int fixUser;     /* it was one of the user's own replacements */
    WCHAR fixStr[FIXCAP];
} Record;

typedef struct {
    int backspaces;
    WCHAR text[WTEXT];
    int termKind; DWORD termVk; WCHAR termCh;   /* 0 none, 1 virtual key, 2 character */
    HKL switchTo; HWND fg;
    WCHAR exception[MAXK + 1];
    int capsOff;     /* CapsLock was left on: switch it off */
} Work;

static HWND g_wnd;
static HINSTANCE g_inst;
static NOTIFYICONDATAW g_nid;
static HICON g_icons[2][2];    /* [ICON_UA/ICON_EN][paused/enabled] */
static HICON g_shownIcon;
static int g_trayAdded;          /* the tray may not be ready yet right after logon */
static int g_langIcon = ICON_UA;
static volatile LONG g_enabled = 1, g_doubleShift = 1;
static volatile LONG g_fix = FIX_BASIC | FIX_BRANDS;   /* autocorrect switches, FIX_* */
static WCHAR g_dir[MAX_PATH], g_ini[MAX_PATH];

/* netamova.log next to the exe: one line per start, tray trouble and crashes, so an autostart
   that "did not happen" can be told apart from one that started without an icon. */
static WCHAR g_log[MAX_PATH];
static void log_line(const WCHAR *fmt, ...) {
    if (!g_log[0]) return;
    WCHAR msg[512]; va_list a; va_start(a, fmt); vswprintf(msg, 512, fmt, a); va_end(a);
    SYSTEMTIME t; GetLocalTime(&t);
    WCHAR line[600];
    int n = swprintf(line, 600, L"%04d-%02d-%02d %02d:%02d:%02d  %ls\r\n", t.wYear, t.wMonth, t.wDay, t.wHour, t.wMinute, t.wSecond, msg);
    char u[1800]; int len = WideCharToMultiByte(CP_UTF8, 0, line, n, u, sizeof u, NULL, NULL);
    HANDLE f = CreateFileW(g_log, FILE_APPEND_DATA, FILE_SHARE_READ | FILE_SHARE_WRITE, NULL, OPEN_ALWAYS, 0, NULL);
    if (f == INVALID_HANDLE_VALUE) return;
    DWORD w; WriteFile(f, u, len, &w, NULL); CloseHandle(f);
}
static LONG WINAPI crash_filter(EXCEPTION_POINTERS *e) {
    log_line(L"АВАРІЯ: код 0x%08lX за адресою %p", (unsigned long)e->ExceptionRecord->ExceptionCode, e->ExceptionRecord->ExceptionAddress);
    return EXCEPTION_CONTINUE_SEARCH;
}

static WCHAR g_menuApp[64];      /* the program the tray menu offers to switch off/on */
static int g_fgExcluded;         /* UI thread: is the active program excluded */

/* hook-thread state */
static Key g_cur[MAXK]; static int g_curN;
static Record g_last; static int g_lastValid;
static Record g_hist[HIST]; static int g_histN;   /* words typed just before g_last, oldest first */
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

static void reset_all(void) { g_curN = 0; g_lastValid = 0; g_histN = 0; }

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
static const WCHAR *rec_shown(const Record *r) {
    return r->fixed ? r->fixStr : r->converted ? r->altStr : r->curStr;
}

static void toggle_record(Record *r, HWND fg) {
    Work w; ZeroMemory(&w, sizeof w);
    if (r->fixed) {                       /* undo an autocorrection: back to exactly what was typed */
        w.backspaces = (int)wcslen(r->fixStr) + (r->hasTerm ? 1 : 0);
        wcscpy(w.text, r->curStr);
        set_term(&w, r, 0);
        w.switchTo = r->hklCur; w.fg = fg;
        if (r->autoConv || (r->fixWord && !r->fixUser)) wcscpy(w.exception, r->curStr);
        r->fixed = r->fixWord = r->fixUser = r->converted = r->autoConv = 0;
        post_work(&w);
        return;
    }
    int toAlt = !r->converted;
    const WCHAR *onScreen = r->converted ? r->altStr : r->curStr;
    w.backspaces = (int)wcslen(onScreen) + (r->hasTerm ? 1 : 0);
    wcscpy(w.text, toAlt ? r->altStr : r->curStr);
    set_term(&w, r, toAlt);
    w.switchTo = toAlt ? r->hklAlt : r->hklCur;
    w.fg = fg;
    if (!toAlt && r->autoConv) {          /* a wrong automatic fix: never touch this word again */
        wcscpy(w.exception, r->curStr);    /* the UI thread adds it to the list */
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
    r->hasTerm = 0; r->converted = 0; r->autoConv = 0; r->fixed = 0; r->fixWord = 0; r->fixUser = 0;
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

/* hook thread: cached per foreground window and list version */
static int fg_excluded(HWND fg) {
    static HWND cachedFg; static LONG cachedVer = -1; static int cached;
    LONG ver = apps_version();
    if (fg != cachedFg || cachedVer != ver) {
        WCHAR exe[64]; exe_of_window(fg, exe, 64);
        cached = app_excluded(exe); cachedFg = fg; cachedVer = ver;
    }
    return cached;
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
        if (g_curN > 0) g_curN--; else { g_lastValid = 0; g_histN = 0; }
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
    /* what the previous word looks like on screen: does it end a sentence? */
    WCHAR prevShown[FIXCAP] = L"";
    if (g_lastValid && g_last.hasTerm && g_last.termVk == VK_SPACE) wcscpy(prevShown, rec_shown(&g_last));
    /* the previous word, left as typed and followed by a space, joins the history */
    if (g_lastValid && !g_last.converted && g_last.hasTerm && g_last.termVk == VK_SPACE) {
        if (g_histN == HIST) { memmove(g_hist, g_hist + 1, sizeof(Record) * (HIST - 1)); g_histN--; }
        g_hist[g_histN++] = g_last;
    } else g_histN = 0;
    Record *r = &g_last;
    if (!fill_record(r, fg)) { reset_all(); return CallNextHookEx(NULL, code, wp, lp); }
    g_curN = 0; g_lastValid = 1;
    r->hasTerm = 1; r->termVk = vk; r->termCur = cCur; r->termAlt = cAlt;

    int hasDigit = 0;
    for (int i = 0; r->curStr[i]; i++) if (iswdigit(r->curStr[i])) hasDigit = 1;
    int flags = (int)g_fix, capsOff = 0, fixWord = 0, fixUser = 0;
    WCHAR fixed[FIXCAP], t[FIXCAP];
    /* the user's own replacement or a brand, typed as is: "актоп", "ikea", "Bosch" (2 = already right) */
    int repl = core_replace(r->curStr, flags, t, FIXCAP);
    /* ...or typed in the wrong layout: "frnjg" = "актоп", "lfqcjy" = "dyson" */
    int sw = 0;
    if (!repl && !hasDigit && (repl = core_replace(r->altStr, flags & ~FIX_BRANDS_CYR, t, FIXCAP)) != 0) sw = 1;
    else if (!repl && !hasDigit) sw = core_should_switch(lang_of(r->hklCur), r->curStr, lang_of(r->hklAlt), r->altStr);

    Work w; ZeroMemory(&w, sizeof w);
    if (sw) {
        /* short words just before it, typed in the same wrong layout, are fixed too */
        int from = g_histN;
        while (from > 0) {
            const Record *h = &g_hist[from - 1];
            if (h->hklCur != r->hklCur || h->hklAlt != r->hklAlt ||
                !core_context_switch(lang_of(h->hklCur), h->curStr, lang_of(h->hklAlt), h->altStr)) break;
            from--;
        }
        for (int i = from; i < g_histN; i++) {
            w.backspaces += (int)wcslen(g_hist[i].curStr) + 1;
            wcscat(w.text, g_hist[i].altStr); wcscat(w.text, L" ");
        }
        if (from < g_histN) wcscpy(prevShown, g_hist[g_histN - 1].altStr);
        g_histN = 0;
    }

    /* autocorrect the word as it will stand */
    const WCHAR *base = sw ? r->altStr : r->curStr;
    wcscpy(fixed, base);
    if (repl == 2) wcscpy(t, base);                                   /* already right: just switch */
    if (repl == 1) { wcscpy(fixed, t); fixWord = 1; fixUser = core_replace(base, 0, t, FIXCAP) != 0; }
    else if (!repl && flags && !hasDigit &&
             core_fix_word(lang_of(sw ? r->hklAlt : r->hklCur), base, flags, t, FIXCAP, &capsOff) && wcslen(t) <= MAXK + 4) {
        wcscpy(fixed, t); fixWord = 1;
    }
    /* a capital letter after ". ", "! ", "? " (not after "т.д.", "напр.", "1.") */
    if ((flags & FIX_BASIC) && prevShown[0] && core_sentence_end(prevShown) && IsCharLowerW(fixed[0])) {
        int plain = 1;
        for (int i = 0; fixed[i] && !fixUser; i++) {
            WCHAR c = fixed[i];
            if (IsCharUpperW(c) || wcschr(L"@/\\:_=<>#$%^&*+|~", c) || (c == L'.' && fixed[i + 1])) plain = 0;
        }
        if (plain && !hasDigit) fixed[0] = core_upper(fixed[0]);
    }
    int changed = wcscmp(fixed, base) != 0;
    if (!sw && !changed) return CallNextHookEx(NULL, code, wp, lp);

    w.backspaces += (int)wcslen(r->curStr);             /* the terminator was swallowed */
    wcscat(w.text, fixed);
    set_term(&w, r, sw);
    w.fg = fg;
    if (sw) { w.switchTo = r->hklAlt; r->converted = 1; r->autoConv = 1; }
    if (changed) { r->fixed = 1; r->fixWord = fixWord; r->fixUser = fixUser; wcscpy(r->fixStr, fixed); }
    if (capsOff && r->n && r->keys[r->n - 1].caps) w.capsOff = 1;
    post_work(&w);
    return 1;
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
    if (!kb) log_line(L"не вдалося перехопити клавіатуру (помилка %lu)", GetLastError());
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

static void do_work(Work *w) {
    if (w->switchTo && w->fg) {
        GUITHREADINFO gti; ZeroMemory(&gti, sizeof gti); gti.cbSize = sizeof gti;
        HWND target = w->fg;
        if (GetGUIThreadInfo(GetWindowThreadProcessId(w->fg, NULL), &gti) && gti.hwndFocus) target = gti.hwndFocus;
        PostMessageW(target, WM_INPUTLANGCHANGEREQUEST, 0, (LPARAM)w->switchTo);
        if (target != w->fg) PostMessageW(w->fg, WM_INPUTLANGCHANGEREQUEST, 0, (LPARAM)w->switchTo);
    }
    INPUT in[2 * (WTEXT * 2 + 6)]; int n = 0;
    for (int i = 0; i < w->backspaces && i < WTEXT; i++) add_key(in, &n, VK_BACK, 0, 0);
    for (int i = 0; w->text[i]; i++) add_key(in, &n, 0, w->text[i], 1);
    if (w->termKind == 1) add_key(in, &n, (WORD)w->termVk, 0, 0);
    else if (w->termKind == 2) add_key(in, &n, 0, w->termCh, 1);
    if (w->capsOff) add_key(in, &n, VK_CAPITAL, 0, 0);
    SendInput(n, in, sizeof(INPUT));
    if (w->exception[0] && words_add(w->exception)) ui_lists_changed();
}

/* ------------------------------------------------------------------ settings & tray */

static void save_settings(void) {
    WritePrivateProfileStringW(L"main", L"Enabled", g_enabled ? L"1" : L"0", g_ini);
    WritePrivateProfileStringW(L"main", L"DoubleShift", g_doubleShift ? L"1" : L"0", g_ini);
    WritePrivateProfileStringW(L"main", L"FixBasic", (g_fix & FIX_BASIC) ? L"1" : L"0", g_ini);
    WritePrivateProfileStringW(L"main", L"FixTypos", (g_fix & FIX_TYPOS) ? L"1" : L"0", g_ini);
    WritePrivateProfileStringW(L"main", L"FixSpaces", (g_fix & FIX_SPACES) ? L"1" : L"0", g_ini);
    WritePrivateProfileStringW(L"main", L"FixBrands", (g_fix & FIX_BRANDS) ? L"1" : L"0", g_ini);
    WritePrivateProfileStringW(L"main", L"FixBrandsCyr", (g_fix & FIX_BRANDS_CYR) ? L"1" : L"0", g_ini);
}

/* ---- start with Windows ----
   Two ways, so that it works even where one is blocked by a company policy:
   1) HKCU\...\Run value; 2) a shortcut in the user's Startup folder.
   Windows also keeps an on/off switch for each entry (Task Manager > Startup apps,
   "StartupApproved"); when the user turns autostart on here, that switch is set to "on". */
static const WCHAR *RUN_KEY = L"Software\\Microsoft\\Windows\\CurrentVersion\\Run";
static const WCHAR *APPROVED_RUN = L"Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\StartupApproved\\Run";
static const WCHAR *APPROVED_DIR = L"Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\StartupApproved\\StartupFolder";
#define RUN_NAME L"NeTaMova"
#define LNK_NAME L"NeTaMova.lnk"
#define OLD_RUN_NAME L"LayoutSwitcher"       /* version 1.0 */
#define OLD_LNK_NAME L"LayoutSwitcher.lnk"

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
    HKEY k; WCHAR v[MAX_PATH * 2], want[MAX_PATH + 20], old[MAX_PATH + 4], path[MAX_PATH]; DWORD sz = sizeof v - sizeof(WCHAR), type;
    if (RegOpenKeyExW(HKEY_CURRENT_USER, RUN_KEY, 0, KEY_READ, &k)) return 0;
    LONG r = RegQueryValueExW(k, RUN_NAME, NULL, &type, (BYTE *)v, &sz);
    RegCloseKey(k);
    if (r != ERROR_SUCCESS) return 0;
    v[sz / sizeof(WCHAR)] = 0;
    exe_path(path); swprintf(want, MAX_PATH + 20, L"\"%ls\" " AUTO_ARG, path);
    swprintf(old, MAX_PATH + 4, L"\"%ls\"", path);   /* written by versions before 1.2 */
    return (!lstrcmpiW(v, want) || !lstrcmpiW(v, old)) && approved(APPROVED_RUN, RUN_NAME);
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
    IShellLinkW_SetArguments(sl, AUTO_ARG);
    IShellLinkW_SetWorkingDirectory(sl, dir);
    IShellLinkW_SetDescription(sl, APP_NAME);
    hr = IShellLinkW_QueryInterface(sl, &IID_IPersistFile, (void **)&pf);
    if (SUCCEEDED(hr)) { hr = IPersistFile_Save(pf, lnk, TRUE); IPersistFile_Release(pf); }
    IShellLinkW_Release(sl);
    return hr;
}

static void autostart_set_ex(int on, int quiet) {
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
        WCHAR v[MAX_PATH + 20]; swprintf(v, MAX_PATH + 20, L"\"%ls\" " AUTO_ARG, path);
        err = RegSetValueExW(k, RUN_NAME, 0, REG_SZ, (BYTE *)v, (DWORD)((wcslen(v) + 1) * sizeof(WCHAR)));
        RegCloseKey(k);
    }
    set_approved(APPROVED_RUN, RUN_NAME);
    /* 2) Startup folder shortcut (also replaces a shortcut to an old location of the exe) */
    HRESULT hr = haveLnk ? make_lnk(lnk, path) : E_FAIL;
    set_approved(APPROVED_DIR, LNK_NAME);

    if (autostart_get()) {
        if (quiet) return;
        WCHAR dl[MAX_PATH]; GetEnvironmentVariableW(L"USERPROFILE", dl, MAX_PATH); wcscat(dl, L"\\Downloads\\");
        if (!_wcsnicmp(path, dl, wcslen(dl)))
            MessageBoxW(g_wnd, L"Автозапуск увімкнено.\n\nПорада: програма лежить у папці «Завантаження». "
                L"Якщо її звідти перемістити або видалити, автозапуск перестане працювати — "
                L"краще покладіть exe в постійну папку (наприклад, Документи\\НеТаМова) "
                L"і ввімкніть автозапуск ще раз уже звідти.", APP_NAME, MB_ICONINFORMATION);
        return;
    }
    WCHAR msg[700];
    swprintf(msg, 700, L"Не вдалося ввімкнути автозапуск.\n\n"
        L"Реєстр (HKCU\\…\\Run): помилка %ld\nЯрлик у папці «Автозавантаження»: помилка 0x%08lX\n\n"
        L"Схоже, на цьому комп'ютері автозапуск програм заборонений політикою компанії. "
        L"Програму можна запускати вручну після входу в Windows.", err, (unsigned long)hr);
    if (!quiet) MessageBoxW(g_wnd, msg, APP_NAME, MB_ICONWARNING);
}
static void autostart_set(int on) { autostart_set_ex(on, 0); }

/* Version 1.0 was called LayoutSwitcher: move its autostart entries to the new name. */
static void migrate_old_autostart(void) {
    int had = 0; HKEY k;
    if (!RegOpenKeyExW(HKEY_CURRENT_USER, RUN_KEY, 0, KEY_QUERY_VALUE | KEY_SET_VALUE, &k)) {
        if (RegQueryValueExW(k, OLD_RUN_NAME, NULL, NULL, NULL, NULL) == ERROR_SUCCESS) {
            had = approved(APPROVED_RUN, OLD_RUN_NAME);
            RegDeleteValueW(k, OLD_RUN_NAME);
        }
        RegCloseKey(k);
    }
    WCHAR dir[MAX_PATH], lnk[MAX_PATH];
    if (SUCCEEDED(SHGetFolderPathW(NULL, CSIDL_STARTUP, NULL, 0, dir))) {
        swprintf(lnk, MAX_PATH, L"%ls\\%ls", dir, OLD_LNK_NAME);
        if (GetFileAttributesW(lnk) != INVALID_FILE_ATTRIBUTES) {
            had |= approved(APPROVED_DIR, OLD_LNK_NAME);
            DeleteFileW(lnk);
        }
    }
    if (had && !autostart_get()) autostart_set_ex(1, 1);
}

/* A notification from the tray icon (shown once the icon is in the tray). */
static WCHAR g_balloonTitle[64], g_balloonText[200];
static void balloon(const WCHAR *title, const WCHAR *text) {
    lstrcpynW(g_balloonTitle, title, 64); lstrcpynW(g_balloonText, text, 200);
}
static void flush_balloon(void) {
    if (!g_trayAdded || !g_balloonText[0]) return;
    NOTIFYICONDATAW n = g_nid;
    n.uFlags = NIF_INFO;
    lstrcpynW(n.szInfoTitle, g_balloonTitle, 64); lstrcpynW(n.szInfo, g_balloonText, 256);
    n.dwInfoFlags = NIIF_USER | NIIF_LARGE_ICON;
    n.hBalloonIcon = g_nid.hIcon;
    if (Shell_NotifyIconW(NIM_MODIFY, &n)) g_balloonText[0] = 0;
}

/* At logon Explorer may be slow: NIM_ADD can time out although the icon got added, or succeed
   and be lost when the tray restarts. Try both ways and say what happened in the log. */
static void tray_add(void) {
    static int fails;
    if (Shell_NotifyIconW(NIM_ADD, &g_nid) || Shell_NotifyIconW(NIM_MODIFY, &g_nid)) {
        if (!g_trayAdded) log_line(L"значок у треї додано%ls", fails ? L" (після повторних спроб)" : L"");
        g_trayAdded = 1; fails = 0;
        return;
    }
    g_trayAdded = 0;
    if (fails++ % 100 == 0) log_line(L"трей ще не готовий (спроба %d, помилка %lu) — повторюю", fails, GetLastError());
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
    if (!g_trayAdded || !Shell_NotifyIconW(NIM_MODIFY, &g_nid)) tray_add();
    flush_balloon();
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
        DWORD pid = 0; GetWindowThreadProcessId(fg, &pid);
        int shell = fg == g_wnd || pid == GetCurrentProcessId() || !wcscmp(cls, L"Shell_TrayWnd") || !wcscmp(cls, L"NotifyIconOverflowWindow") ||
                    (!lstrcmpiW(exe, L"explorer.exe") && wcscmp(cls, L"CabinetWClass"));
        if (!shell && exe[0]) {
            int l = lang_of(fg_layout(fg));
            if (l == LANG_EN) g_langIcon = ICON_EN;
            else if (l == LANG_UK) g_langIcon = ICON_UA;
            lstrcpynW(g_menuApp, exe, 64);
            g_fgExcluded = app_excluded(g_menuApp);
        }
    }
    if (lists_poll()) g_fgExcluded = app_excluded(g_menuApp);   /* a list was edited in Notepad */
    update_tray();
}

static void show_menu(HWND w) {
    UiMenu m; ZeroMemory(&m, sizeof m);
    m.enabled = g_enabled; m.dshift = g_doubleShift; m.autostart = autostart_get();
    m.fixBasic = (g_fix & FIX_BASIC) != 0; m.fixTypos = (g_fix & FIX_TYPOS) != 0; m.fixSpaces = (g_fix & FIX_SPACES) != 0;
    m.fixBrands = (g_fix & FIX_BRANDS) != 0; m.fixBrandsCyr = (g_fix & FIX_BRANDS_CYR) != 0;
    m.lang = g_langIcon == ICON_EN; m.excluded = g_fgExcluded;
    if (g_menuApp[0]) {
        const WCHAR *nm = app_friendly_name(g_menuApp);
        lstrcpynW(m.app, nm ? nm : g_menuApp, 64);
    }
    ui_show_menu(w, &m);
}

static LRESULT CALLBACK wnd_proc(HWND w, UINT msg, WPARAM wp, LPARAM lp) {
    static UINT taskbarCreated;
    switch (msg) {
    case WM_CREATE:
        taskbarCreated = RegisterWindowMessageW(L"TaskbarCreated");
        SetTimer(w, 1, 300, NULL);
        return 0;
    case WM_TIMER: {
        static int ticks;
        /* every ~10 s check the icon is still there (Explorer can drop it without TaskbarCreated) */
        if (++ticks % 33 == 0 && g_trayAdded && !Shell_NotifyIconW(NIM_MODIFY, &g_nid)) {
            log_line(L"значок зник із трею — додаю знову");
            g_trayAdded = 0; g_shownIcon = NULL;
        }
        poll_layout();
    }
        flush_balloon();
        return 0;
    case WM_SHOWME:   /* the user started the exe again: point at the icon */
        g_shownIcon = NULL; update_tray();   /* re-adds the icon if Explorer lost it */
        balloon(L"НеТаМова вже працює", L"Значок UA/EN — у треї біля годинника. Якщо його не видно, натисніть стрілку ˄ поруч.");
        flush_balloon();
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
        case ID_FIX_BASIC:  g_fix ^= FIX_BASIC;  save_settings(); break;
        case ID_FIX_TYPOS:  g_fix ^= FIX_TYPOS;  save_settings(); break;
        case ID_FIX_SPACES: g_fix ^= FIX_SPACES; save_settings(); break;
        case ID_FIX_BRANDS: g_fix ^= FIX_BRANDS; save_settings(); break;
        case ID_FIX_BRANDS_CYR: g_fix ^= FIX_BRANDS_CYR; save_settings(); break;
        case ID_REPLACEMENTS: ui_show_reps(); break;
        case ID_AUTOSTART: autostart_set(!autostart_get()); break;
        case ID_EXCEPTIONS: ui_show_words(); break;
        case ID_APP_TOGGLE:
            apps_set(g_menuApp, !app_excluded(g_menuApp));
            g_fgExcluded = app_excluded(g_menuApp); update_tray(); ui_lists_changed();
            break;
        case ID_APPS_EDIT: ui_show_apps(); break;
        case ID_ABOUT: ui_show_about(); break;
        case ID_EXIT: DestroyWindow(w); break;
        }
        return 0;
    case WM_DESTROY:
        log_line(L"вихід");
        Shell_NotifyIconW(NIM_DELETE, &g_nid);
        PostQuitMessage(0);
        return 0;
    }
    if (msg == taskbarCreated && taskbarCreated) { log_line(L"Explorer перезапустився (TaskbarCreated)"); g_trayAdded = 0; update_tray(); return 0; }
    return DefWindowProcW(w, msg, wp, lp);
}

int WINAPI wWinMain(HINSTANCE inst, HINSTANCE prev, PWSTR cmd, int show) {
    (void)prev; (void)show;
    g_inst = inst;
    int autostart = cmd && wcsstr(cmd, AUTO_ARG) != NULL;
    HANDLE mutex = CreateMutexW(NULL, TRUE, L"Local\\NeTaMova_single_instance");
    if (GetLastError() == ERROR_ALREADY_EXISTS) {
        /* Windows starts it from both the registry and the Startup folder: the second one just leaves.
           Started by hand: the running copy shows where its icon is. */
        GetModuleFileNameW(NULL, g_log, MAX_PATH);
        WCHAR *sl = wcsrchr(g_log, L'\\'); if (sl) wcscpy(sl + 1, L"netamova.log");
        log_line(L"друга копія%ls — вже працює, виходжу", autostart ? L" з автозавантаження" : L"");
        g_log[0] = 0;
        if (autostart) return 0;
        HWND h = FindWindowW(APP_CLASS, NULL);
        if (h) PostMessageW(h, WM_SHOWME, 0, 0);
        else MessageBoxW(NULL, L"НеТаМова вже запущена — шукайте бірюзовий значок UA/EN у треї.", APP_NAME, MB_ICONINFORMATION);
        return 0;
    }

    GetModuleFileNameW(NULL, g_dir, MAX_PATH);
    WCHAR exe[MAX_PATH]; wcscpy(exe, g_dir);
    WCHAR *slash = wcsrchr(g_dir, L'\\'); if (slash) slash[1] = 0;
    swprintf(g_log, MAX_PATH, L"%lsnetamova.log", g_dir);
    {   /* keep the log small */
        WIN32_FILE_ATTRIBUTE_DATA fa;
        if (GetFileAttributesExW(g_log, GetFileExInfoStandard, &fa) && fa.nFileSizeLow > 64 * 1024) DeleteFileW(g_log);
    }
    SetUnhandledExceptionFilter(crash_filter);
    {
        WCHAR drv[4] = { g_dir[0], L':', L'\\', 0 };
        UINT dt = g_dir[1] == L':' ? GetDriveTypeW(drv) : DRIVE_REMOTE;
        log_line(L"старт %ls%ls, %ls (%ls)", APP_VER, autostart ? L" з автозавантаження" : L" вручну", exe,
                 dt == DRIVE_REMOTE ? L"мережевий диск!" : dt == DRIVE_REMOVABLE ? L"знімний диск!" : L"локальний диск");
    }
    swprintf(g_ini, MAX_PATH, L"%lssettings.ini", g_dir);
    g_enabled = GetPrivateProfileIntW(L"main", L"Enabled", 1, g_ini);
    g_doubleShift = GetPrivateProfileIntW(L"main", L"DoubleShift", 1, g_ini);
    g_fix = (GetPrivateProfileIntW(L"main", L"FixBasic", 1, g_ini) ? FIX_BASIC : 0) |
            (GetPrivateProfileIntW(L"main", L"FixTypos", 0, g_ini) ? FIX_TYPOS : 0) |
            (GetPrivateProfileIntW(L"main", L"FixSpaces", 0, g_ini) ? FIX_SPACES : 0) |
            (GetPrivateProfileIntW(L"main", L"FixBrands", 1, g_ini) ? FIX_BRANDS : 0) |
            (GetPrivateProfileIntW(L"main", L"FixBrandsCyr", 0, g_ini) ? FIX_BRANDS_CYR : 0);

    CoInitializeEx(NULL, COINIT_APARTMENTTHREADED);   /* for the Startup-folder shortcut */
    core_init();
    lists_init(g_dir);
    ui_init(inst);
    migrate_old_autostart();
    if (autostart_get()) autostart_set_ex(1, 1);   /* refresh both entries (path, "/autostart") */
    if (!autostart && !GetPrivateProfileIntW(L"main", L"Welcomed", 0, g_ini)) {
        WritePrivateProfileStringW(L"main", L"Welcomed", L"1", g_ini);
        balloon(L"НеТаМова працює", L"Значок UA/EN — у треї біля годинника (може ховатися під стрілкою ˄). Клацніть його правою кнопкою, щоб відкрити меню.");
    }

    WNDCLASSW wc = {0};
    wc.lpfnWndProc = wnd_proc; wc.hInstance = inst; wc.lpszClassName = APP_CLASS;
    RegisterClassW(&wc);
    g_wnd = CreateWindowExW(0, APP_CLASS, APP_NAME, 0, 0, 0, 0, 0, NULL, NULL, inst, NULL);

    for (int l = 0; l < 2; l++) for (int e = 0; e < 2; e++) g_icons[l][e] = ui_tile_icon(l, e, GetSystemMetrics(SM_CXSMICON));
    g_nid.cbSize = sizeof g_nid; g_nid.hWnd = g_wnd; g_nid.uID = 1;
    g_nid.uFlags = NIF_ICON | NIF_MESSAGE | NIF_TIP;
    g_nid.uCallbackMessage = WM_TRAY; g_nid.hIcon = g_icons[ICON_UA][1];
    wcscpy(g_nid.szTip, APP_NAME);
    tray_add();
    poll_layout();   /* the timer keeps retrying until the icon is in the tray */

    CreateThread(NULL, 0, password_watch_thread, NULL, 0, NULL);
    CreateThread(NULL, 0, hook_thread, NULL, 0, NULL);

    MSG m;
    while (GetMessageW(&m, NULL, 0, 0) > 0) { TranslateMessage(&m); DispatchMessageW(&m); }
    if (mutex) CloseHandle(mutex);
    return 0;
}
