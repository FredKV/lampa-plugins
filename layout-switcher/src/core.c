#include "core.h"
#include <stdlib.h>
#include <string.h>
#include <wctype.h>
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
    /* Keys that are punctuation here but letters there, at the edge of the word:
       ",ed" = "був", ";t" = "же", "w." = "цю", "vs;" = "між". A word never starts with , . ; ]
       so that is treated like punctuation inside; at the end it decides when the bare word is
       rare or a single letter ("it." = "шею" stays). */
    if (la > lc && !gc && lc > 0) {
        wchar_t f = lower(curStr[0]);
        int lead = sym(mc, f) == 0 && f != L'\'' && f != L'(' && f != L'"' && sym(ma, lower(altStr[0])) != 0;
        if (lead) gc = 1;
        else if (ra) {
            int rc0 = rank_syms(mc, sc, lc);
            if (lc == 1) {                   /* "w." = "цю", but not "d." = "вю": a common word only */
                if (ra > 1000) goto rest;
                if (!(cur == LANG_EN && wcschr(L"aiAI", curStr[0]))) rc0 = 0;
            }
            if (!rc0 || (rc0 >= 1000 && (long)ra * 5 <= rc0)) return 1;
        }
    }
rest:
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

/* ---- exceptions ----
   One writer (the UI thread) and readers on other threads: the set is copy-on-write and
   published by swapping one pointer, so a reader always sees a complete table. A replaced
   table is freed one generation later, long after any reader has finished with it. */
typedef struct { wchar_t **slots; unsigned size, count; } ExcTable;
static ExcTable *volatile g_tab;
static ExcTable *g_old;

static unsigned hash_w(const wchar_t *s) {
    unsigned h = 2166136261u;
    for (; *s; s++) { h ^= (unsigned)lower(*s); h *= 16777619u; }
    return h;
}
static int eq_ci(const wchar_t *a, const wchar_t *b) {
    for (; *a && *b; a++, b++) if (lower(*a) != lower(*b)) return 0;
    return *a == *b;
}
static int tab_has(const ExcTable *t, const wchar_t *w) {
    if (!t || !t->size) return 0;
    unsigned h = hash_w(w) & (t->size - 1);
    while (t->slots[h]) { if (eq_ci(t->slots[h], w)) return 1; h = (h + 1) & (t->size - 1); }
    return 0;
}
static void tab_put(ExcTable *t, wchar_t *w) {
    unsigned h = hash_w(w) & (t->size - 1);
    while (t->slots[h]) h = (h + 1) & (t->size - 1);
    t->slots[h] = w; t->count++;
}
static ExcTable *tab_new(unsigned want) {
    ExcTable *t = calloc(1, sizeof *t);
    t->size = 64; while (t->size < want * 2 + 2) t->size <<= 1;
    t->slots = calloc(t->size, sizeof(wchar_t *));
    return t;
}
static wchar_t *dup_lower(const wchar_t *w) {
    size_t n = wcslen(w);
    wchar_t *c = malloc((n + 1) * sizeof(wchar_t));
    for (size_t i = 0; i <= n; i++) c[i] = lower(w[i]);
    return c;
}
static void tab_free(ExcTable *t) {
    if (!t) return;
    for (unsigned i = 0; i < t->size; i++) free(t->slots[i]);
    free(t->slots); free(t);
}
static void publish(ExcTable *t) {
    ExcTable *prev = g_tab;
    g_tab = t;
    tab_free(g_old);
    g_old = prev;
}

int core_is_exception(const wchar_t *w) { return tab_has(g_tab, w); }

void core_add_exception(const wchar_t *w) {
    if (!w[0] || core_is_exception(w)) return;
    ExcTable *cur = g_tab;
    ExcTable *t = tab_new((cur ? cur->count : 0) + 1);
    if (cur) for (unsigned i = 0; i < cur->size; i++) if (cur->slots[i]) tab_put(t, dup_lower(cur->slots[i]));
    tab_put(t, dup_lower(w));
    publish(t);
}

void core_set_exceptions(const wchar_t *const *words, int n) {
    ExcTable *t = tab_new((unsigned)n);
    for (int i = 0; i < n; i++) if (words[i][0] && !tab_has(t, words[i])) tab_put(t, dup_lower(words[i]));
    publish(t);
}

/* The word right before a converted one, typed in the same layout without a break: here
   the context already says which language is meant, so short words count too
   ("z yt pyf." -> "я не знаю": "z" alone could be anything). Needs the other-layout word
   to be a known word, and single letters must be real one-letter words. */
int core_context_switch(Lang cur, const wchar_t *curStr, Lang alt, const wchar_t *altStr) {
    Model *mc = model(cur), *ma = model(alt);
    if (!mc || !ma || cur == alt) return 0;
    if (core_is_exception(curStr)) return 0;
    for (int i = 0; curStr[i]; i++) if (iswdigit(curStr[i])) return 0;
    unsigned char sc[MAXW], sa[MAXW]; int gc, ga, rawc, rawa;
    int lc = extract(mc, curStr, sc, &gc, &rawc);
    int la = extract(ma, altStr, sa, &ga, &rawa);
    if (ga || la < 1 || la < rawa - 1) return 0;
    if (la == 1) {
        wchar_t c = 0;
        for (int i = 0; altStr[i]; i++) if (sym(ma, lower(altStr[i]))) { c = lower(altStr[i]); break; }
        const wchar_t *ok = alt == LANG_UK ? L"вузіаяєйож" : L"ai";
        if (!c || !wcschr(ok, c)) return 0;
    } else {
        int caps = 1; for (int i = 0; curStr[i]; i++) if (!is_upper(curStr[i]) && curStr[i] != L'\'') caps = 0;
        if (caps && la <= 3) return 0;
    }
    int ra = rank_syms(ma, sa, la);
    if (!ra) return 0;
    int rc = (lc && !gc) ? rank_syms(mc, sc, lc) : 0;
    return !rc || (long)ra * 3 <= rc;
}
