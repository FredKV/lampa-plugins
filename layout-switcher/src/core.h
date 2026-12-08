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
/* Diagnostics for tests. */
int  core_rank(Lang lang, const wchar_t *word);   /* 0 = not in dictionary */
int  core_score(Lang lang, const wchar_t *word);  /* average cost per symbol, lower = more plausible */
#endif
