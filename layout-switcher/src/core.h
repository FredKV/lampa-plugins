/* Layout-guessing core: portable C, no Windows dependencies. */
#ifndef LS_CORE_H
#define LS_CORE_H
#include <wchar.h>

typedef enum { LANG_NONE = 0, LANG_EN = 1, LANG_UK = 2 } Lang;

void core_init(void);
/* curStr: the word as it was typed in the current layout; altStr: same keys in the other layout.
   Returns 1 if the word should be retyped in the other layout. */
int  core_should_switch(Lang cur, const wchar_t *curStr, Lang alt, const wchar_t *altStr);
/* The word just before a converted one (same layout, only a space between): convert it too? */
int  core_context_switch(Lang cur, const wchar_t *curStr, Lang alt, const wchar_t *altStr);
/* User exceptions: words (as typed) that must never be converted.
   Change them from one thread only; any thread may call core_is_exception. */
void core_add_exception(const wchar_t *word);
int  core_is_exception(const wchar_t *word);
void core_set_exceptions(const wchar_t *const *words, int n);   /* replaces the whole set */
/* Autocorrect. flags: FIX_BASIC (apostrophes, "ПРивіт", "пРИВІТ", English "i"),
   FIX_TYPOS (one wrong letter), FIX_SPACES (two words typed together).
   Returns 1 with the corrected word in out; *capsOff = CapsLock was left on by mistake. */
enum { FIX_BASIC = 1, FIX_TYPOS = 2, FIX_SPACES = 4, FIX_BRANDS = 8, FIX_BRANDS_CYR = 16 };
/* User replacements ("актоп" -> "ACTOP") and brands ("ikea" -> "IKEA"; with FIX_BRANDS_CYR also
   "Хюндай" -> "Hyundai"). Returns 1 with the new text in out, 2 if the word already is right. */
int  core_replace(const wchar_t *word, int flags, wchar_t *out, int cap);
void core_set_replacements(const wchar_t *const *from, const wchar_t *const *to, int n);
int  core_fix_word(Lang lang, const wchar_t *word, int flags, wchar_t *out, int cap, int *capsOff);
int  core_sentence_end(const wchar_t *word);   /* the word ends a sentence: capitalize the next one */
wchar_t core_upper(wchar_t c);
/* Diagnostics for tests. */
int  core_rank(Lang lang, const wchar_t *word);   /* 0 = not in dictionary */
int  core_score(Lang lang, const wchar_t *word);  /* average cost per symbol, lower = more plausible */
#endif
