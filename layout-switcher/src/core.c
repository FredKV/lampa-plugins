#include "core.h"
#include <stdlib.h>
#include <string.h>
#include "lang_data.h"

#define MAXW 64

typedef struct {
    const wchar_t *alpha; int n;
    const unsigned char *tri;
    const unsigned char *dict; int dictWords;
    unsigned int *hash; unsigned int hashSize;   /* slot: byte offset+1 into dict, 0 = empty */
    unsigned int *ranks;                          /* rank per slot */
} Model;

static Model g_en = { EN_ALPHA, EN_ALPHA_N, EN_TRI, EN_DICT, EN_DICT_WORDS, 0, 0, 0 };
static Model g_uk = { UK_ALPHA, UK_ALPHA_N, UK_TRI, UK_DICT, UK_DICT_WORDS, 0, 0, 0 };

/* exceptions: simple open-addressing set of lowercase strings */
static wchar_t **g_exc; static unsigned g_excSize, g_excCount;

static Model *model(Lang l) { return l == LANG_EN ? &g_en : l == LANG_UK ? &g_uk : 0; }

static wchar_t lower(wchar_t c) {
    if (c >= L'A' && c <= L'Z') return c + 32;
    if (c >= 0x410 && c <= 0x42F) return c + 0x20;
    if (c >= 0x400 && c <= 0x40F) return c + 0x50;
    if (c == 0x490) return 0x491;
    if (c == 0x2019 || c == 0x2BC || c == 0x60 || c == 0xB4) return L'\'';
    return c;
}
static int is_upper(wchar_t c) {
    return (c >= L'A' && c <= L'Z') || (c >= 0x400 && c <= 0x42F) || c == 0x490;
}
static int sym(const Model *m, wchar_t c) {
    for (int i = 0; i < m->n; i++) if (m->alpha[i] == c) return i + 1;
    return 0;
}
static unsigned hash_syms(const unsigned char *s, int len) {
    unsigned h = 2166136261u;
    for (int i = 0; i < len; i++) { h ^= s[i]; h *= 16777619u; }
    return h;
}

static void build(Model *m) {
    m->hashSize = 1; while (m->hashSize < (unsigned)m->dictWords * 2) m->hashSize <<= 1;
    m->hash = calloc(m->hashSize, sizeof(unsigned));
    m->ranks = calloc(m->hashSize, sizeof(unsigned));
    const unsigned char *p = m->dict;
    for (int r = 1; r <= m->dictWords; r++) {
        int len = (int)strlen((const char *)p);
        unsigned h = hash_syms(p, len) & (m->hashSize - 1);
        while (m->hash[h]) h = (h + 1) & (m->hashSize - 1);
        m->hash[h] = (unsigned)(p - m->dict) + 1; m->ranks[h] = r;
        p += len + 1;
    }
}

void core_init(void) { build(&g_en); build(&g_uk); }

static int rank_syms(const Model *m, const unsigned char *s, int len) {
    unsigned h = hash_syms(s, len) & (m->hashSize - 1);
    while (m->hash[h]) {
        const unsigned char *w = m->dict + m->hash[h] - 1;
        if ((int)strlen((const char *)w) == len && memcmp(w, s, len) == 0) return (int)m->ranks[h];
        h = (h + 1) & (m->hashSize - 1);
    }
    return 0;
}

static int score_syms(const Model *m, const unsigned char *s, int len) {
    int A = m->n + 1, a = 0, b = 0, tot = 0;
    for (int i = 0; i <= len; i++) {
        int c = i < len ? s[i] : 0;
        tot += m->tri[(a * A + b) * A + c];
        a = b; b = c;
    }
    return tot / (len + 1);
}

/* Lowercases, strips leading/trailing non-letters and converts to symbols.
   Returns core length (0 if none); *garbage = non-letters inside the word. */
static int extract(const Model *m, const wchar_t *str, unsigned char *out, int *garbage, int *rawLen) {
    wchar_t buf[MAXW]; int n = 0;
    for (; str[n] && n < MAXW - 1; n++) buf[n] = lower(str[n]);
    *rawLen = n;
    int b = 0, e = n;
    while (b < e && (sym(m, buf[b]) == 0 || buf[b] == L'\'')) b++;
    while (e > b && (sym(m, buf[e - 1]) == 0 || buf[e - 1] == L'\'')) e--;
    *garbage = 0;
    int len = 0;
    for (int i = b; i < e; i++) {
        int s = sym(m, buf[i]);
        if (!s) { *garbage = 1; continue; }
        out[len++] = (unsigned char)s;
    }
    return len;
}

int core_rank(Lang l, const wchar_t *w) {
    Model *m = model(l); unsigned char s[MAXW]; int g, raw;
    int len = extract(m, w, s, &g, &raw);
    return (len && !g) ? rank_syms(m, s, len) : 0;
}
int core_score(Lang l, const wchar_t *w) {
    Model *m = model(l); unsigned char s[MAXW]; int g, raw;
    int len = extract(m, w, s, &g, &raw);
    return len ? score_syms(m, s, len) : 999;
}

int core_should_switch(Lang cur, const wchar_t *curStr, Lang alt, const wchar_t *altStr) {
    Model *mc = model(cur), *ma = model(alt);
    if (!mc || !ma || cur == alt) return 0;
    if (core_is_exception(curStr)) return 0;
    unsigned char sc[MAXW], sa[MAXW]; int gc, ga, rawc, rawa;
    int lc = extract(mc, curStr, sc, &gc, &rawc);
    int la = extract(ma, altStr, sa, &ga, &rawa);
    if (ga || la < 2 || la < rawa - 2) return 0;   /* alternative must be a clean word */

    /* short all-caps tokens are usually abbreviations: leave them alone unless clearly a word */
    int caps = 1; for (int i = 0; curStr[i]; i++) if (!is_upper(curStr[i]) && curStr[i] != L'\'') caps = 0;

    int ra = rank_syms(ma, sa, la);
    int sAlt = score_syms(ma, sa, la);
    if (gc || lc == 0) {   /* e.g. "pf;lb": punctuation inside the word in the current layout */
        return ra || (la >= 3 && sAlt < 60);
    }
    int rc = rank_syms(mc, sc, lc);
    if (rc && ra) return rc >= 4000 && (long)ra * 30 <= rc;
    if (rc) return 0;
    if (caps && la <= 3 && !ra) return 0;
    if (ra) {
        if (la == 2) return ra <= 3000;
        if (la == 3) return ra <= 40000;
        return 1;
    }
    int diff = score_syms(mc, sc, lc) - sAlt;
    if (la >= 4) return diff > 20;
    if (la == 3) return diff > 45;
    return 0;
}

/* ---- exceptions ---- */
static unsigned hash_w(const wchar_t *s) {
    unsigned h = 2166136261u;
    for (; *s; s++) { h ^= (unsigned)lower(*s); h *= 16777619u; }
    return h;
}
static int eq_ci(const wchar_t *a, const wchar_t *b) {
    for (; *a && *b; a++, b++) if (lower(*a) != lower(*b)) return 0;
    return *a == *b;
}
int core_is_exception(const wchar_t *w) {
    if (!g_excSize) return 0;
    unsigned h = hash_w(w) & (g_excSize - 1);
    while (g_exc[h]) { if (eq_ci(g_exc[h], w)) return 1; h = (h + 1) & (g_excSize - 1); }
    return 0;
}
void core_add_exception(const wchar_t *w) {
    if (!w[0] || core_is_exception(w)) return;
    if ((g_excCount + 1) * 2 >= g_excSize) {
        unsigned ns = g_excSize ? g_excSize * 2 : 64;
        wchar_t **old = g_exc; unsigned os = g_excSize;
        g_exc = calloc(ns, sizeof(wchar_t *)); g_excSize = ns;
        for (unsigned i = 0; i < os; i++) if (old[i]) {
            unsigned h = hash_w(old[i]) & (ns - 1);
            while (g_exc[h]) h = (h + 1) & (ns - 1);
            g_exc[h] = old[i];
        }
        free(old);
    }
    size_t n = wcslen(w);
    wchar_t *c = malloc((n + 1) * sizeof(wchar_t));
    for (size_t i = 0; i <= n; i++) c[i] = lower(w[i]);
    unsigned h = hash_w(c) & (g_excSize - 1);
    while (g_exc[h]) h = (h + 1) & (g_excSize - 1);
    g_exc[h] = c; g_excCount++;
}
