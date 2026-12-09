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

/* ================================================================== autocorrect */

wchar_t core_upper(wchar_t c) {
    if (c >= L'a' && c <= L'z') return c - 32;
    if (c >= 0x430 && c <= 0x44F) return c - 0x20;
    if (c >= 0x450 && c <= 0x45F) return c - 0x50;
    if (c == 0x491) return 0x490;
    return c;
}

/* symbols -> lowercase text */
static void syms_to_w(const Model *m, const unsigned char *s, int len, wchar_t *out) {
    for (int i = 0; i < len; i++) out[i] = m->alpha[s[i] - 1];
    out[len] = 0;
}

/* Missing apostrophe: "пять" -> "п'ять", "дзвязок"... ; English "dont" -> "don't". */
static int fix_apostrophe(const Model *m, Lang l, const unsigned char *s, int len, unsigned char *out, int *outLen) {
    int ap = sym(m, L'\''), best = 0;
    if (!ap || len < 2 || len >= MAXW - 2) return 0;
    unsigned char t[MAXW];
    for (int i = 1; i < len; i++) {
        wchar_t next = m->alpha[s[i] - 1];
        if (l == LANG_UK) { if (!wcschr(L"яюєї", next)) continue; }
        else {
            int rest = len - i;
            if (!(rest == 1 && wcschr(L"tsmd", next)) && !(rest == 2 && (next == L'r' || next == L'v' || next == L'l'))) continue;
        }
        memcpy(t, s, i); t[i] = (unsigned char)ap; memcpy(t + i + 1, s + i, len - i);
        int r = rank_syms(m, t, len + 1);
        if (r && (!best || r < best)) { best = r; memcpy(out, t, len + 1); *outLen = len + 1; }
    }
    return best;
}

static int one_letter_word(Lang l, const Model *m, unsigned char s) {
    wchar_t c = m->alpha[s - 1];
    return l == LANG_UK ? wcschr(L"вузіаяєйож", c) != 0 : (c == L'a' || c == L'i');
}

/* Two words typed together: "якщоти" -> "якщо ти". Only common words, and never a split
   after a prefix ("прибою" is not "при бою", "доданих" is not "до даних").
   Returns the rarer part's rank, 0 = none. */
static int prefix_like(const Model *m, Lang l, const unsigned char *s, int len, int tail) {
    static const wchar_t *uk[] = { L"при", L"до", L"на", L"за", L"від", L"під", L"над", L"без", L"про", L"пере",
        L"о", L"об", L"не", L"ви", L"по", L"з", L"с", L"у", L"в", L"роз", L"між", L"само", L"авто", L"радіо",
        L"інтер", L"що", L"ні", L"як", L"фото", L"медіа", L"мета", L"пів", L"багато", L"мало", L"перед",
        L"сто", L"нова", L"теле", L"відео", L"супер", L"анти", L"мікро", L"макро", L"моно", L"полі", 0 };
    /* endings that also happen to be words: "доступ|ній", "любов|ним", "удар|или" */
    static const wchar_t *ukEnd[] = { L"ній", L"ним", L"ними", L"нею", L"них", L"или", L"ий", L"цій", L"ці",
        L"ну", L"на", L"но", L"го", L"му", L"ми", L"зі", L"да", L"ті", L"ода", 0 };
    if (tail) { if (l != LANG_UK) return 0;
        wchar_t t2[MAXW]; syms_to_w(m, s, len, t2);
        for (const wchar_t **p = ukEnd; *p; p++) if (!wcscmp(t2, *p)) return 1;
        return 0; }
    static const wchar_t *en[] = { L"re", L"un", L"in", L"dis", L"over", L"under", L"out", L"up", L"a", L"be", L"on", 0 };
    wchar_t t[MAXW]; syms_to_w(m, s, len, t);
    for (const wchar_t **p = l == LANG_UK ? uk : en; *p; p++) if (!wcscmp(t, *p)) return 1;
    return 0;
}
static int fix_split(const Model *m, Lang l, const unsigned char *s, int len, int *at) {
    int best = 0;
    if (len < 3) return 0;
    for (int i = 1; i < len; i++) {
        int n1 = i, n2 = len - i;
        if (prefix_like(m, l, s, n1, 0) || prefix_like(m, l, s + i, n2, 1)) continue;
        int r1 = n1 == 1 ? (one_letter_word(l, m, s[0]) ? rank_syms(m, s, 1) : 0) : rank_syms(m, s, n1);
        int r2 = n2 == 1 ? (one_letter_word(l, m, s[i]) ? rank_syms(m, s + i, 1) : 0) : rank_syms(m, s + i, n2);
        int lim = (n1 <= 2 || n2 <= 2) ? 500 : 3000;
        if (!r1 || !r2 || r1 > lim || r2 > lim) continue;
        int worst = r1 > r2 ? r1 : r2;
        if (!best || worst < best) { best = worst; *at = i; }
    }
    return best;
}

/* One wrong, missing, extra or swapped letter: "привит" -> "привіт". The most frequent
   candidate wins, and only clearly: a close second means the word is ambiguous. */
static int fix_typo(const Model *m, const unsigned char *s, int len, int swapsOnly, unsigned char *out, int *outLen) {
    if (len < (swapsOnly ? 3 : 4) || len >= MAXW - 2) return 0;
    int best = 0, second = 0; unsigned char t[MAXW], bestS[MAXW]; int bestLen = 0;
#define TRY(L_) do { int r_ = rank_syms(m, t, (L_)); \
        if (r_ && r_ <= 5000 && !(bestLen == (L_) && !memcmp(bestS, t, (L_)))) { \
            if (!best || r_ < best) { second = best; best = r_; memcpy(bestS, t, (L_)); bestLen = (L_); } \
            else if (!second || r_ < second) second = r_; } } while (0)
    for (int i = 0; i < len && !swapsOnly; i++) {       /* deletion */
        memcpy(t, s, i); memcpy(t + i, s + i + 1, len - i - 1); TRY(len - 1);
    }
    for (int i = 0; i + 1 < len; i++) {                  /* transposition */
        if (s[i] == s[i + 1]) continue;
        memcpy(t, s, len); t[i] = s[i + 1]; t[i + 1] = s[i]; TRY(len);
    }
    for (int i = 0; i < len && !swapsOnly; i++)         /* substitution */
        for (int c = 1; c <= m->n; c++) {
            if (c == s[i]) continue;
            memcpy(t, s, len); t[i] = (unsigned char)c; TRY(len);
        }
    for (int i = 0; i <= len && !swapsOnly; i++)        /* insertion */
        for (int c = 1; c <= m->n; c++) {
            memcpy(t, s, i); t[i] = (unsigned char)c; memcpy(t + i + 1, s + i, len - i); TRY(len + 1);
        }
#undef TRY
    if (!best || (second && (long)second < (long)best * 4)) return 0;
    memcpy(out, bestS, bestLen); *outLen = bestLen;
    return best;
}

int core_fix_word(Lang l, const wchar_t *w, int flags, wchar_t *out, int cap, int *capsOff) {
    Model *m = model(l);
    *capsOff = 0;
    if (!m || !flags || core_is_exception(w)) return 0;
    int n = (int)wcslen(w);
    if (n < 1 || n >= MAXW - 4) return 0;
    /* split off punctuation at the edges; the core must be letters only */
    int b = 0, e = n;
    while (b < e && !sym(m, lower(w[b])) && !iswalpha(w[b])) b++;
    while (e > b && !sym(m, lower(w[e - 1])) && !iswalpha(w[e - 1])) e--;
    while (b < e && lower(w[b]) == L'\'') b++;
    while (e > b && lower(w[e - 1]) == L'\'') e--;
    int len = e - b;
    if (len < 1) return 0;
    unsigned char s[MAXW]; int ups = 0;
    for (int i = 0; i < len; i++) {
        wchar_t c = w[b + i];
        int v = sym(m, lower(c));
        if (!v) return 0;                                 /* "e-mail", "file.txt", "a@b" */
        s[i] = (unsigned char)v;
        if (is_upper(c)) ups++;
    }
    int firstUp = is_upper(w[b]);
    wchar_t core[MAXW + 4]; int clen = 0; int capFirst = 0;

    if (flags & FIX_BASIC) {
        /* "ПРивіт" -> "Привіт" (Shift held a moment too long) */
        if (len >= 3 && firstUp && is_upper(w[b + 1]) && ups == 2 && rank_syms(m, s, len)) {
            syms_to_w(m, s, len, core); clen = len; capFirst = 1; goto done;
        }
        /* "пРИВІТ" -> "Привіт" (CapsLock left on) */
        if (len >= 3 && !firstUp && ups == len - 1 && rank_syms(m, s, len)) {
            syms_to_w(m, s, len, core); clen = len; capFirst = 1; *capsOff = 1; goto done;
        }
    }
    if (ups > 1 || (ups == 1 && !firstUp)) return 0;     /* NATO, iPhone, McDonald: leave alone */
    capFirst = firstUp;
    /* The dictionary comes from real texts, so it also holds common misspellings ("пять",
       "dont", "recieve"). A known word is fixed only when the fix is far more frequent. */
    int rk = rank_syms(m, s, len);
    if (rk && (flags & FIX_BASIC) && l == LANG_EN && !firstUp && w[b] == L'i' && (len == 1 || s[1] == sym(m, L'\''))) {
        syms_to_w(m, s, len, core); clen = len; capFirst = 1; goto done;      /* "i", "i'm" -> "I", "I'm" */
    }
    {
        unsigned char t[MAXW]; int tl = 0, at = 0, r;
        if ((flags & FIX_BASIC) && (r = fix_apostrophe(m, l, s, len, t, &tl)) && (!rk || (long)r * 10 < rk)) {
            syms_to_w(m, t, tl, core); clen = tl; goto done_i;
        }
        if (rk && rk <= 25000) return 0;                 /* a real, reasonably common word */
        int rs = (flags & FIX_SPACES) ? fix_split(m, l, s, len, &at) : 0;
        if (rk) rs = 0;                                   /* "проза" is not "про за" */
        int rt = ((flags & FIX_TYPOS) && !firstUp) ? fix_typo(m, s, len, rk != 0, t, &tl) : 0;
        if (rk && (long)rt * 20 >= rk) rt = 0;
        if (rs && (rs <= 3000 || !rt)) {
            syms_to_w(m, s, at, core); core[at] = L' '; syms_to_w(m, s + at, len - at, core + at + 1); clen = len + 1;
            goto done_i;
        }
        if (rt) { syms_to_w(m, t, tl, core); clen = tl; goto done_i; }
        return 0;
    }
done_i:
    if (l == LANG_EN && core[0] == L'i' && (clen == 1 || core[1] == L'\'' || core[1] == L' ')) capFirst = 1;
done:
    if (capFirst) core[0] = core_upper(core[0]);
    if (b + clen + (n - e) + 1 > cap) return 0;
    int o = 0;
    for (int i = 0; i < b; i++) out[o++] = w[i];
    for (int i = 0; i < clen; i++) out[o++] = core[i];
    for (int i = e; i < n; i++) out[o++] = w[i];
    out[o] = 0;
    return wcscmp(out, w) != 0;
}

/* Does this word end a sentence ("кінець.", "що?", "так!") — but not "т.д.", "напр.", "Т.", "1." */
int core_sentence_end(const wchar_t *w) {
    int n = (int)wcslen(w);
    while (n && wcschr(L")\"»”'’", w[n - 1])) n--;
    if (!n) return 0;
    wchar_t last = w[n - 1];
    if (last == L'!' || last == L'?') return 1;
    if (last != L'.' || (n >= 2 && w[n - 2] == L'.')) return 0;        /* "..." is not an end */
    wchar_t lw[MAXW]; int k = 0;
    for (int i = 0; i < n - 1 && k < MAXW - 1; i++) {
        if (w[i] == L'.' || iswdigit(w[i]) || w[i] == L'@' || w[i] == L'/') return 0;
        if (wcschr(L"(\"«“'", w[i]) && k == 0) continue;
        lw[k++] = lower(w[i]);
    }
    lw[k] = 0;
    if (k <= 1) return 0;                                              /* initials: "Т. Шевченко" */
    static const wchar_t *abbr[] = { L"ст", L"ін", L"тис", L"млн", L"млрд", L"грн", L"коп", L"напр", L"див",
        L"вул", L"обл", L"рр", L"ім", L"проф", L"акад", L"доц", L"пп", L"пл", L"просп", L"км", L"см", L"мм",
        L"кг", L"хв", L"год", L"сек", L"тел", L"буд", L"кв", L"зав", L"гр", L"тт",
        L"mr", L"mrs", L"ms", L"dr", L"vs", L"etc", L"st", L"jr", L"sr", L"inc", L"ltd", L"co", L"approx",
        L"fig", L"pp", L"no", L"vol", L"dept", L"ave", L"min", L"max", 0 };
    for (int i = 0; abbr[i]; i++) if (!wcscmp(lw, abbr[i])) return 0;
    return 1;
}

/* ================================================================== brands & user replacements */
#include "brands_data.h"

static const wchar_t *pair_find(const wchar_t *const (*t)[2], int n, const wchar_t *key) {
    int lo = 0, hi = n - 1;
    while (lo <= hi) {
        int mid = (lo + hi) / 2, c = wcscmp(key, t[mid][0]);
        if (!c) return t[mid][1];
        if (c < 0) hi = mid - 1; else lo = mid + 1;
    }
    return 0;
}

/* User replacements: copy-on-write like the exceptions (one writer, any reader). */
typedef struct { wchar_t **from, **to; unsigned size; } ReplTable;
static ReplTable *volatile g_rep;
static ReplTable *g_repOld;
static void rep_free(ReplTable *t) {
    if (!t) return;
    for (unsigned i = 0; i < t->size; i++) { free(t->from[i]); free(t->to[i]); }
    free(t->from); free(t->to); free(t);
}
void core_set_replacements(const wchar_t *const *from, const wchar_t *const *to, int n) {
    ReplTable *t = calloc(1, sizeof *t);
    t->size = 64; while (t->size < (unsigned)n * 2 + 2) t->size <<= 1;
    t->from = calloc(t->size, sizeof(wchar_t *)); t->to = calloc(t->size, sizeof(wchar_t *));
    for (int i = 0; i < n; i++) {
        if (!from[i][0] || !to[i][0]) continue;
        wchar_t *k = dup_lower(from[i]);
        unsigned h = hash_w(k) & (t->size - 1);
        while (t->from[h] && wcscmp(t->from[h], k)) h = (h + 1) & (t->size - 1);
        if (t->from[h]) { free(k); continue; }            /* the first one wins */
        size_t m = wcslen(to[i]);
        t->from[h] = k; t->to[h] = malloc((m + 1) * sizeof(wchar_t)); memcpy(t->to[h], to[i], (m + 1) * sizeof(wchar_t));
    }
    ReplTable *prev = g_rep;
    g_rep = t;
    rep_free(g_repOld);
    g_repOld = prev;
}
static const wchar_t *rep_find(const wchar_t *key) {
    const ReplTable *t = g_rep;
    if (!t) return 0;
    unsigned h = hash_w(key) & (t->size - 1);
    while (t->from[h]) { if (!wcscmp(t->from[h], key)) return t->to[h]; h = (h + 1) & (t->size - 1); }
    return 0;
}

int core_replace(const wchar_t *w, int flags, wchar_t *out, int cap) {
    int n = (int)wcslen(w);
    if (n < 1 || n >= MAXW || core_is_exception(w)) return 0;
    int b = 0, e = n;
    while (b < e && !iswalnum(w[b])) b++;
    while (e > b && !iswalnum(w[e - 1])) e--;
    if (e - b < 2) return 0;
    wchar_t key[MAXW]; int ups = 0, cyr = 0;
    for (int i = b; i < e; i++) {
        key[i - b] = lower(w[i]);
        if (is_upper(w[i])) ups++;
        if (w[i] >= 0x400 && w[i] < 0x500) cyr = 1;
    }
    key[e - b] = 0;
    int firstUp = is_upper(w[b]);
    const wchar_t *to = rep_find(key);
    int user = to != 0;
    /* brands: typed in lower case, or with just a capital first letter ("ikea", "Ikea") */
    if (!to && (ups == 0 || (ups == 1 && firstUp))) {
        if (!cyr && (flags & FIX_BRANDS)) to = pair_find(BRAND_LAT, BRAND_LAT_N, key);
        if (cyr && (flags & FIX_BRANDS_CYR)) to = pair_find(BRAND_CYR, BRAND_CYR_N, key);
    }
    if (!to) return 0;
    int tl = (int)wcslen(to);
    if (b + tl + (n - e) + 1 > cap) return 0;
    int o = 0;
    for (int i = 0; i < b; i++) out[o++] = w[i];
    for (int i = 0; i < tl; i++) out[o++] = to[i];
    if (user && firstUp) out[b] = core_upper(out[b]);   /* "Звпр" -> "З повагою…" */
    o = b + tl;
    for (int i = e; i < n; i++) out[o++] = w[i];
    out[o] = 0;
    return wcscmp(out, w) ? 1 : 2;                     /* 2: matched, nothing to change */
}
