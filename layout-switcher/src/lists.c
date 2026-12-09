/* The two user lists, kept as plain UTF-8 text files next to the exe:
 *   excluded_apps.txt — programs where the switcher is off. "## Group" lines start a group,
 *                       "~name.exe" is listed but switched back on, "# ..." are comments.
 *   exceptions.txt    — words that are never converted, one per line.
 *   replacements.txt  — the user's replacements, "що пишу = на що замінити" per line.
 * The models are used on the UI thread; the active program set (app_excluded) is also read
 * by the keyboard hook thread, so it is guarded by a lock. */
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <shellapi.h>
#include <stdio.h>
#include <wchar.h>
#include "app.h"
#include "core.h"

static WCHAR g_appsFile[MAX_PATH], g_wordsFile[MAX_PATH], g_repsFile[MAX_PATH];
static Repl *g_reps; static int g_repN, g_repCap;
static FILETIME g_repsTime;
static LList g_appsL, g_wordsL;
static FILETIME g_appsTime, g_wordsTime;

#define MAXAPPS 512
static WCHAR g_active[MAXAPPS][64]; static int g_activeN;
static CRITICAL_SECTION g_lock;
static volatile LONG g_ver;

/* ------------------------------------------------------------------ list files */

static void ll_push(LList *l, const WCHAR *t, BYTE kind) {
    if (l->n == l->cap) {
        int nc = l->cap ? l->cap * 2 : 64;
        LLine *nv = l->v ? HeapReAlloc(GetProcessHeap(), 0, l->v, nc * sizeof(LLine))
                         : HeapAlloc(GetProcessHeap(), 0, nc * sizeof(LLine));
        if (!nv) return;
        l->v = nv; l->cap = nc;
    }
    lstrcpynW(l->v[l->n].text, t, 64); l->v[l->n].kind = kind; l->n++;
}
static void ll_insert(LList *l, int at, const WCHAR *t, BYTE kind) {
    ll_push(l, t, kind);
    if (at >= l->n - 1) return;
    LLine tmp = l->v[l->n - 1];
    memmove(&l->v[at + 1], &l->v[at], (l->n - 1 - at) * sizeof(LLine));
    l->v[at] = tmp;
}
static void ll_remove(LList *l, int at) {
    memmove(&l->v[at], &l->v[at + 1], (l->n - at - 1) * sizeof(LLine));
    l->n--;
}

static int file_time(const WCHAR *path, FILETIME *ft) {
    WIN32_FILE_ATTRIBUTE_DATA d;
    if (!GetFileAttributesExW(path, GetFileExInfoStandard, &d)) { ZeroMemory(ft, sizeof *ft); return 0; }
    *ft = d.ftLastWriteTime; return 1;
}

static int ll_load(LList *l, const WCHAR *path, int groups) {
    l->n = 0;
    HANDLE f = CreateFileW(path, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE, NULL, OPEN_EXISTING, 0, NULL);
    if (f == INVALID_HANDLE_VALUE) return 0;
    DWORD size = GetFileSize(f, NULL), rd = 0;
    if (size == INVALID_FILE_SIZE || size > (4u << 20)) { CloseHandle(f); return 0; }
    char *buf = HeapAlloc(GetProcessHeap(), 0, size + 1);
    if (!buf) { CloseHandle(f); return 0; }
    ReadFile(f, buf, size, &rd, NULL); buf[rd] = 0; CloseHandle(f);
    char *p = buf;
    if (rd >= 3 && (BYTE)p[0] == 0xEF && (BYTE)p[1] == 0xBB && (BYTE)p[2] == 0xBF) p += 3;
    while (*p) {
        char *e = p; while (*e && *e != '\r' && *e != '\n') e++;
        char save = *e; *e = 0;
        WCHAR w[256];
        if (!MultiByteToWideChar(CP_UTF8, 0, p, -1, w, 256)) w[0] = 0;
        WCHAR *s = w; while (*s == L' ' || *s == L'\t') s++;
        int n = (int)wcslen(s); while (n && (s[n - 1] == L' ' || s[n - 1] == L'\t')) s[--n] = 0;
        if (!*s) ll_push(l, L"", LL_BLANK);
        else if (groups && s[0] == L'#' && s[1] == L'#') { s += 2; while (*s == L' ') s++; ll_push(l, s, LL_GROUP); }
        else if (s[0] == L'#') ll_push(l, s, LL_COMMENT);
        else if (groups && s[0] == L'~') { s++; while (*s == L' ') s++; if (*s) ll_push(l, s, LL_OFF); }
        else ll_push(l, s, LL_ON);
        *e = save; p = e;
        if (*p == '\r') p++;
        if (*p == '\n') p++;
    }
    HeapFree(GetProcessHeap(), 0, buf);
    return 1;
}

static void ll_save(const LList *l, const WCHAR *path, FILETIME *stamp) {
    HANDLE f = CreateFileW(path, GENERIC_WRITE, 0, NULL, CREATE_ALWAYS, 0, NULL);
    if (f == INVALID_HANDLE_VALUE) return;
    DWORD wr; WriteFile(f, "\xEF\xBB\xBF", 3, &wr, NULL);
    for (int i = 0; i < l->n; i++) {
        WCHAR line[80];
        const LLine *x = &l->v[i];
        if (x->kind == LL_GROUP) swprintf(line, 80, L"## %ls", x->text);
        else if (x->kind == LL_OFF) swprintf(line, 80, L"~%ls", x->text);
        else lstrcpynW(line, x->text, 80);
        char u[256];
        int n = WideCharToMultiByte(CP_UTF8, 0, line, -1, u, sizeof u, NULL, NULL);
        if (n > 1) WriteFile(f, u, n - 1, &wr, NULL);
        WriteFile(f, "\r\n", 2, &wr, NULL);
    }
    CloseHandle(f);
    file_time(path, stamp);
}

/* ------------------------------------------------------------------ programs */

typedef struct { const WCHAR *exe, *name; } Known;
static const Known KNOWN[] = {
    { L"mstsc.exe", L"Віддалений робочий стіл" }, { L"msrdc.exe", L"Віддалений робочий стіл (новий)" },
    { L"RDCMan.exe", L"RDCMan" }, { L"mRemoteNG.exe", L"mRemoteNG" },
    { L"wfica32.exe", L"Citrix Workspace" }, { L"CDViewer.exe", L"Citrix Desktop Viewer" },
    { L"TeamViewer.exe", L"TeamViewer" }, { L"AnyDesk.exe", L"AnyDesk" }, { L"rustdesk.exe", L"RustDesk" },
    { L"vmware.exe", L"VMware Workstation" }, { L"vmplayer.exe", L"VMware Player" },
    { L"vmware-vmx.exe", L"VMware (вікно машини)" }, { L"VirtualBoxVM.exe", L"VirtualBox" },
    { L"vmconnect.exe", L"Hyper-V" }, { L"java.exe", L"Java" }, { L"javaw.exe", L"Java (вікна)" },
    { L"KeePass.exe", L"KeePass" }, { L"KeePassXC.exe", L"KeePassXC" },
    { L"1Password.exe", L"1Password" }, { L"Bitwarden.exe", L"Bitwarden" },
    { L"explorer.exe", L"Провідник Windows" }, { L"notepad.exe", L"Блокнот" },
    { L"WINWORD.EXE", L"Word" }, { L"EXCEL.EXE", L"Excel" }, { L"OUTLOOK.EXE", L"Outlook" },
    { L"chrome.exe", L"Google Chrome" }, { L"msedge.exe", L"Microsoft Edge" }, { L"firefox.exe", L"Firefox" },
    { L"Telegram.exe", L"Telegram" }, { L"ms-teams.exe", L"Teams" }, { L"Teams.exe", L"Teams" },
    { L"1cv8.exe", L"1С:Підприємство" }, { L"1cv8c.exe", L"1С:Підприємство" },
};
const WCHAR *app_friendly_name(const WCHAR *exe) {
    for (size_t i = 0; i < sizeof KNOWN / sizeof KNOWN[0]; i++) if (!lstrcmpiW(KNOWN[i].exe, exe)) return KNOWN[i].name;
    return NULL;
}

static const char *DEFAULT_APPS =
    "\xEF\xBB\xBF# Програми, у яких НеТаМова повністю вимкнена. Один exe-файл на рядок.\r\n"
    "# \"## Назва\" починає групу; \"~програма.exe\" — у списку, але перемикач у ній працює.\r\n"
    "\r\n"
    "## Віддалений доступ\r\n"
    "mstsc.exe\r\nmsrdc.exe\r\nRDCMan.exe\r\nmRemoteNG.exe\r\nwfica32.exe\r\nCDViewer.exe\r\n"
    "TeamViewer.exe\r\nAnyDesk.exe\r\nrustdesk.exe\r\n"
    "\r\n## Віртуальні машини\r\n"
    "vmware.exe\r\nvmplayer.exe\r\nvmware-vmx.exe\r\nVirtualBoxVM.exe\r\nvmconnect.exe\r\n"
    "\r\n## Програми на Java\r\n"
    "java.exe\r\njavaw.exe\r\n"
    "\r\n## Менеджери паролів\r\n"
    "KeePass.exe\r\nKeePassXC.exe\r\n1Password.exe\r\nBitwarden.exe\r\n";

static void rebuild_active(void) {
    EnterCriticalSection(&g_lock);
    g_activeN = 0;
    for (int i = 0; i < g_appsL.n && g_activeN < MAXAPPS; i++)
        if (g_appsL.v[i].kind == LL_ON) lstrcpynW(g_active[g_activeN++], g_appsL.v[i].text, 64);
    LeaveCriticalSection(&g_lock);
    InterlockedIncrement(&g_ver);
}

int app_excluded(const WCHAR *exe) {
    if (!exe || !exe[0]) return 0;
    int r = 0;
    EnterCriticalSection(&g_lock);
    for (int i = 0; i < g_activeN && !r; i++) if (!lstrcmpiW(g_active[i], exe)) r = 1;
    LeaveCriticalSection(&g_lock);
    return r;
}
LONG apps_version(void) { return g_ver; }

static void write_default_apps(void) {
    HANDLE f = CreateFileW(g_appsFile, GENERIC_WRITE, 0, NULL, CREATE_ALWAYS, 0, NULL);
    if (f == INVALID_HANDLE_VALUE) return;
    DWORD wr; WriteFile(f, DEFAULT_APPS, (DWORD)strlen(DEFAULT_APPS), &wr, NULL); CloseHandle(f);
}

static int find_app(const WCHAR *exe) {
    for (int i = 0; i < g_appsL.n; i++)
        if ((g_appsL.v[i].kind == LL_ON || g_appsL.v[i].kind == LL_OFF) && !lstrcmpiW(g_appsL.v[i].text, exe)) return i;
    return -1;
}

static void apps_load(void) {
    if (GetFileAttributesW(g_appsFile) == INVALID_FILE_ATTRIBUTES) write_default_apps();
    ll_load(&g_appsL, g_appsFile, 1);
    /* a list from version 1.0 has no "##" groups: rebuild it with groups, keep extra entries */
    int groups = 0;
    for (int i = 0; i < g_appsL.n; i++) if (g_appsL.v[i].kind == LL_GROUP) groups = 1;
    if (!groups && g_appsL.n) {
        LList old = g_appsL; ZeroMemory(&g_appsL, sizeof g_appsL);
        write_default_apps();
        ll_load(&g_appsL, g_appsFile, 1);
        int addedHeader = 0;
        for (int i = 0; i < old.n; i++) if (old.v[i].kind == LL_ON && find_app(old.v[i].text) < 0) {
            if (!addedHeader) { ll_push(&g_appsL, L"", LL_BLANK); ll_push(&g_appsL, L"Додано вами", LL_GROUP); addedHeader = 1; }
            ll_push(&g_appsL, old.v[i].text, LL_ON);
        }
        if (old.v) HeapFree(GetProcessHeap(), 0, old.v);
        ll_save(&g_appsL, g_appsFile, &g_appsTime);
    }
    file_time(g_appsFile, &g_appsTime);
    rebuild_active();
}

const LList *apps_model(void) { return &g_appsL; }

void apps_set(const WCHAR *exe, int excluded) {
    if (!exe || !exe[0]) return;
    int i = find_app(exe);
    if (i >= 0) g_appsL.v[i].kind = excluded ? LL_ON : LL_OFF;
    else if (excluded) {
        int g = -1;
        for (int k = 0; k < g_appsL.n; k++) if (g_appsL.v[k].kind == LL_GROUP && !lstrcmpiW(g_appsL.v[k].text, L"Додано вами")) g = k;
        if (g < 0) {
            if (g_appsL.n && g_appsL.v[g_appsL.n - 1].kind != LL_BLANK) ll_push(&g_appsL, L"", LL_BLANK);
            ll_push(&g_appsL, L"Додано вами", LL_GROUP);
            ll_push(&g_appsL, exe, LL_ON);
        } else {
            int at = g + 1;
            while (at < g_appsL.n && g_appsL.v[at].kind != LL_GROUP && g_appsL.v[at].kind != LL_BLANK) at++;
            ll_insert(&g_appsL, at, exe, LL_ON);
        }
    } else return;
    ll_save(&g_appsL, g_appsFile, &g_appsTime);
    rebuild_active();
}

void apps_delete(const WCHAR *exe) {
    int i = find_app(exe);
    if (i < 0) return;
    ll_remove(&g_appsL, i);
    ll_save(&g_appsL, g_appsFile, &g_appsTime);
    rebuild_active();
}

void apps_open_file(void) {
    ShellExecuteW(NULL, L"open", L"notepad.exe", g_appsFile, NULL, SW_SHOWNORMAL);
}

/* ------------------------------------------------------------------ words */

static void words_publish(void) {
    const WCHAR *list[4096]; int n = 0;
    for (int i = 0; i < g_wordsL.n && n < 4096; i++) if (g_wordsL.v[i].kind == LL_ON) list[n++] = g_wordsL.v[i].text;
    core_set_exceptions(list, n);
}

void words_reload(void) {
    ll_load(&g_wordsL, g_wordsFile, 0);
    if (!g_wordsL.n) {
        ll_push(&g_wordsL, L"# Слова, які НеТаМова ніколи не виправляє (по одному на рядок, як набрано)", LL_COMMENT);
        ll_save(&g_wordsL, g_wordsFile, &g_wordsTime);
    }
    file_time(g_wordsFile, &g_wordsTime);
    words_publish();
}

const LList *words_model(void) { return &g_wordsL; }

int words_add(const WCHAR *w) {
    if (!w || !w[0]) return 0;
    for (int i = 0; i < g_wordsL.n; i++) if (g_wordsL.v[i].kind == LL_ON && !lstrcmpiW(g_wordsL.v[i].text, w)) return 0;
    ll_push(&g_wordsL, w, LL_ON);
    ll_save(&g_wordsL, g_wordsFile, &g_wordsTime);
    core_add_exception(w);
    return 1;
}

void words_delete(const WCHAR *w) {
    for (int i = 0; i < g_wordsL.n; i++) if (g_wordsL.v[i].kind == LL_ON && !lstrcmpiW(g_wordsL.v[i].text, w)) {
        ll_remove(&g_wordsL, i);
        ll_save(&g_wordsL, g_wordsFile, &g_wordsTime);
        words_publish();
        return;
    }
}

/* ------------------------------------------------------------------ replacements */

static void reps_publish(void) {
    const WCHAR **f = HeapAlloc(GetProcessHeap(), 0, (g_repN + 1) * sizeof(WCHAR *));
    const WCHAR **t = HeapAlloc(GetProcessHeap(), 0, (g_repN + 1) * sizeof(WCHAR *));
    if (!f || !t) { if (f) HeapFree(GetProcessHeap(), 0, f); if (t) HeapFree(GetProcessHeap(), 0, t); return; }
    for (int i = 0; i < g_repN; i++) { f[i] = g_reps[i].from; t[i] = g_reps[i].to; }
    core_set_replacements(f, t, g_repN);
    HeapFree(GetProcessHeap(), 0, f); HeapFree(GetProcessHeap(), 0, t);
}

static void reps_push(const WCHAR *from, const WCHAR *to) {
    if (g_repN == g_repCap) {
        int nc = g_repCap ? g_repCap * 2 : 32;
        Repl *nv = g_reps ? HeapReAlloc(GetProcessHeap(), 0, g_reps, nc * sizeof(Repl)) : HeapAlloc(GetProcessHeap(), 0, nc * sizeof(Repl));
        if (!nv) return;
        g_reps = nv; g_repCap = nc;
    }
    lstrcpynW(g_reps[g_repN].from, from, 32); lstrcpynW(g_reps[g_repN].to, to, 128); g_repN++;
}

static void reps_save(void) {
    HANDLE f = CreateFileW(g_repsFile, GENERIC_WRITE, 0, NULL, CREATE_ALWAYS, 0, NULL);
    if (f == INVALID_HANDLE_VALUE) return;
    DWORD wr; WriteFile(f, "\xEF\xBB\xBF", 3, &wr, NULL);
    static const WCHAR head[] = L"# Мої заміни НеТаМови: що пишу = на що замінити\r\n";
    char hu[200]; int hn = WideCharToMultiByte(CP_UTF8, 0, head, -1, hu, sizeof hu, NULL, NULL);
    if (hn > 1) WriteFile(f, hu, hn - 1, &wr, NULL);
    for (int i = 0; i < g_repN; i++) {
        WCHAR line[200]; swprintf(line, 200, L"%ls = %ls\r\n", g_reps[i].from, g_reps[i].to);
        char u[600]; int n = WideCharToMultiByte(CP_UTF8, 0, line, -1, u, sizeof u, NULL, NULL);
        if (n > 1) WriteFile(f, u, n - 1, &wr, NULL);
    }
    CloseHandle(f);
    file_time(g_repsFile, &g_repsTime);
}

static void reps_reload(void) {
    g_repN = 0;
    if (GetFileAttributesW(g_repsFile) == INVALID_FILE_ATTRIBUTES) reps_save();
    HANDLE f = CreateFileW(g_repsFile, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE, NULL, OPEN_EXISTING, 0, NULL);
    if (f != INVALID_HANDLE_VALUE) {
        DWORD size = GetFileSize(f, NULL), rd = 0;
        char *buf = size != INVALID_FILE_SIZE && size < (1u << 20) ? HeapAlloc(GetProcessHeap(), 0, size + 1) : NULL;
        if (buf) {
            ReadFile(f, buf, size, &rd, NULL); buf[rd] = 0;
            char *p = buf;
            if (rd >= 3 && (BYTE)p[0] == 0xEF && (BYTE)p[1] == 0xBB && (BYTE)p[2] == 0xBF) p += 3;
            while (*p) {
                char *e = p; while (*e && *e != '\r' && *e != '\n') e++;
                char save = *e; *e = 0;
                WCHAR w[400];
                if (MultiByteToWideChar(CP_UTF8, 0, p, -1, w, 400) && w[0] != L'#') {
                    WCHAR *eq = wcschr(w, L'=');
                    if (eq) {
                        *eq = 0;
                        WCHAR *a = w, *b = eq + 1;
                        while (*a == L' ' || *a == L'\t') a++;
                        while (*b == L' ' || *b == L'\t') b++;
                        int na = (int)wcslen(a); while (na && (a[na - 1] == L' ' || a[na - 1] == L'\t')) a[--na] = 0;
                        int nb = (int)wcslen(b); while (nb && (b[nb - 1] == L' ' || b[nb - 1] == L'\t')) b[--nb] = 0;
                        if (*a && *b && !wcschr(a, L' ')) reps_push(a, b);
                    }
                }
                *e = save; p = e;
                if (*p == '\r') p++;
                if (*p == '\n') p++;
            }
            HeapFree(GetProcessHeap(), 0, buf);
        }
        CloseHandle(f);
    }
    file_time(g_repsFile, &g_repsTime);
    reps_publish();
}

int reps_count(void) { return g_repN; }
const Repl *reps_get(int i) { return i >= 0 && i < g_repN ? &g_reps[i] : NULL; }

int reps_add(const WCHAR *from, const WCHAR *to) {
    if (!from[0] || !to[0] || wcschr(from, L' ')) return 0;
    int i;
    for (i = 0; i < g_repN; i++) if (!lstrcmpiW(g_reps[i].from, from)) break;
    if (i < g_repN) { lstrcpynW(g_reps[i].from, from, 32); lstrcpynW(g_reps[i].to, to, 128); }
    else reps_push(from, to);
    reps_save();
    reps_publish();
    return 1;
}

void reps_delete(int i) {
    if (i < 0 || i >= g_repN) return;
    memmove(&g_reps[i], &g_reps[i + 1], (g_repN - i - 1) * sizeof(Repl));
    g_repN--;
    reps_save();
    reps_publish();
}

/* ------------------------------------------------------------------ helpers */

static HKL layout_for(int primaryLang) {
    HKL list[32]; int n = GetKeyboardLayoutList(32, list);
    for (int i = 0; i < n; i++) if (PRIMARYLANGID(LOWORD((UINT_PTR)list[i])) == primaryLang) return list[i];
    return NULL;
}

void convert_word(const WCHAR *in, WCHAR *out, int cap) {
    out[0] = 0;
    HKL en = layout_for(LANG_ENGLISH), uk = layout_for(LANG_UKRAINIAN);
    if (!en || !uk) return;
    int latin = 0;
    for (const WCHAR *s = in; *s; s++) if ((*s >= L'a' && *s <= L'z') || (*s >= L'A' && *s <= L'Z')) { latin = 1; break; }
    HKL from = latin ? en : uk, to = latin ? uk : en;
    int j = 0;
    for (const WCHAR *s = in; *s && j < cap - 1; s++) {
        SHORT vs = VkKeyScanExW(*s, from);
        if (vs == -1) { out[0] = 0; return; }
        BYTE ks[256] = {0}; WCHAR buf[4];
        if (vs & 0x100) ks[VK_SHIFT] = 0x80;
        int r = ToUnicodeEx(LOBYTE(vs), MapVirtualKeyExW(LOBYTE(vs), MAPVK_VK_TO_VSC, to), ks, buf, 4, 0x4, to);
        if (r != 1) { out[0] = 0; return; }
        out[j++] = buf[0];
    }
    out[j] = 0;
}

/* ------------------------------------------------------------------ setup & polling */

void lists_init(const WCHAR *dir) {
    InitializeCriticalSection(&g_lock);
    swprintf(g_appsFile, MAX_PATH, L"%lsexcluded_apps.txt", dir);
    swprintf(g_wordsFile, MAX_PATH, L"%lsexceptions.txt", dir);
    swprintf(g_repsFile, MAX_PATH, L"%lsreplacements.txt", dir);
    apps_load();
    words_reload();
    reps_reload();
}

/* Called every few hundred ms: picks up edits made to the files in Notepad. */
int lists_poll(void) {
    FILETIME ft; int changed = 0;
    file_time(g_appsFile, &ft);
    if (CompareFileTime(&ft, &g_appsTime)) { apps_load(); changed = 1; }
    file_time(g_wordsFile, &ft);
    if (CompareFileTime(&ft, &g_wordsTime)) { words_reload(); changed = 1; }
    file_time(g_repsFile, &ft);
    if (CompareFileTime(&ft, &g_repsTime)) { reps_reload(); changed = 1; }
    if (changed) ui_lists_changed();
    return changed;
}
