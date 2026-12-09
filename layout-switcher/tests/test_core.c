/* Linux test: simulates typing with US/Ukrainian (Enhanced) key mapping. */
#include "../src/core.h"
#include <stdio.h>
#include <locale.h>
static const wchar_t *EN = L"qwertyuiop[]asdfghjkl;'zxcvbnm,.`QWERTYUIOP{}ASDFGHJKL:\"ZXCVBNM<>~&?/";
static const wchar_t *UK = L"йцукенгшщзхїфівапролджєячсмитьбю'ЙЦУКЕНГШЩЗХЇФІВАПРОЛДЖЄЯЧСМИТЬБЮ₴?,.";
static void conv(const wchar_t *s, wchar_t *o, const wchar_t *from, const wchar_t *to) {
    for (; *s; s++) { const wchar_t *p = wcschr(from, *s); *o++ = p ? to[p - from] : *s; } *o = 0;
}
static int fails;
static void t(const wchar_t *typed, Lang cur, int expect) {
    wchar_t alt[64]; Lang a = cur == LANG_EN ? LANG_UK : LANG_EN;
    conv(typed, alt, cur == LANG_EN ? EN : UK, cur == LANG_EN ? UK : EN);
    int r = core_should_switch(cur, typed, a, alt);
    if (r != expect) fails++;
    printf("%s %-14ls -> %-14ls switch=%d (rank %d/%d score %d/%d)\n", r == expect ? "ok  " : "FAIL",
           typed, alt, r, core_rank(cur, typed), core_rank(a, alt), core_score(cur, typed), core_score(a, alt));
}
int main(void) {
    setlocale(LC_ALL, "C.UTF-8");
    core_init();
    /* Ukrainian typed on the English layout -> switch */
    t(L"ghbdsn", LANG_EN, 1); t(L"pfd;lb", LANG_EN, 1); t(L"yt", LANG_EN, 1); t(L"nf", LANG_EN, 1);
    t(L"lzre.", LANG_EN, 1); t(L"Rb]d", LANG_EN, 1); t(L"gjujlf", LANG_EN, 1); t(L"ghjuhfvf", LANG_EN, 1);
    t(L"dsl", LANG_EN, 1); t(L"vj;tim", LANG_EN, 1); t(L"GHBDSN", LANG_EN, 1); t(L"ckfdf", LANG_EN, 1);
    t(L"Erhf]yf", LANG_EN, 1); t(L"pfdnhf", LANG_EN, 1); t(L"hj,jnf", LANG_EN, 1); t(L"ghbdsn&", LANG_EN, 1); t(L"ghbdsn?", LANG_EN, 1); t(L"e-mail", LANG_EN, 0); t(L"gmail.com", LANG_EN, 0); t(L"(ghbdsn)", LANG_EN, 1);
    /* English typed on the Ukrainian layout -> switch */
    t(L"руддщ", LANG_UK, 1); t(L"цщкдв", LANG_UK, 1); t(L"еру", LANG_UK, 1); t(L"ершіс", LANG_UK, 0); t(L"ерші", LANG_UK, 1);
    t(L"зкщпкфь", LANG_UK, 1); t(L"Ьшскщіщае", LANG_UK, 1); t(L"рщц", LANG_UK, 1); t(L"фтв", LANG_UK, 1);
    /* correct words -> leave alone */
    t(L"hello", LANG_EN, 0); t(L"the", LANG_EN, 0); t(L"her", LANG_EN, 0); t(L"Kyiv", LANG_EN, 0);
    t(L"word.", LANG_EN, 0); t(L"don't", LANG_EN, 0); t(L"NATO", LANG_EN, 0); t(L"OK", LANG_EN, 0);
    t(L"git", LANG_EN, 0); t(L"localhost", LANG_EN, 0); t(L"Fedir", LANG_EN, 0); t(L"tv", LANG_EN, 0);
    t(L"привіт", LANG_UK, 0); t(L"завжди", LANG_UK, 0); t(L"п'ять", LANG_UK, 0); t(L"рук", LANG_UK, 0);
    t(L"Київ", LANG_UK, 0); t(L"ЗСУ", LANG_UK, 0); t(L"кіт", LANG_UK, 0); t(L"Франківськ", LANG_UK, 0);
    /* punctuation keys that are letters in Ukrainian, at the edge of a word */
    t(L",ed", LANG_EN, 1); t(L";t", LANG_EN, 1); t(L"vs;", LANG_EN, 1); t(L"w.", LANG_EN, 1); t(L",j", LANG_EN, 1);
    t(L"it.", LANG_EN, 0); t(L"d.", LANG_EN, 0); t(L"is,", LANG_EN, 0); t(L"vs.", LANG_EN, 0);
    /* a short word right before a converted one */
    { int ok = core_context_switch(LANG_EN, L"z", LANG_UK, L"я") && core_context_switch(LANG_EN, L"d", LANG_UK, L"в") &&
               core_context_switch(LANG_UK, L"рук", LANG_EN, L"her") && core_context_switch(LANG_UK, L"ф", LANG_EN, L"a") &&
               !core_context_switch(LANG_EN, L"I", LANG_UK, L"Ш") && !core_context_switch(LANG_EN, L"think", LANG_UK, L"ершті") &&
               !core_context_switch(LANG_EN, L"r", LANG_UK, L"к");
      printf("%s context rule\n", ok ? "ok  " : "FAIL"); if (!ok) fails++; }
    /* autocorrect */
    { static const struct { const wchar_t *in, *out; int flags; } F[] = {
        { L"пять", L"п'ять", 1 }, { L"мяч,", L"м'яч,", 1 }, { L"Компютер", L"Комп'ютер", 1 }, { L"ПРивіт", L"Привіт", 1 },
        { L"пРИВІТ", L"Привіт", 1 }, { L"dont", L"don't", 1 }, { L"im", L"I'm", 1 }, { L"i", L"I", 1 },
        { L"its", 0, 1 }, { L"NATO", 0, 1 }, { L"iPhone", 0, 1 }, { L"привіт", 0, 7 }, { L"привит", 0, 1 },
        { L"привит", L"привіт", 2 }, { L"thnaks", L"thanks", 2 }, { L"якщоти", L"якщо ти", 4 }, { L"яне", L"я не", 4 },
        { L"проза", 0, 7 }, { L"прибою", 0, 4 }, { L"e-mail", 0, 7 }, { L"Kyiv", 0, 7 } };
      for (unsigned i = 0; i < sizeof F / sizeof F[0]; i++) {
          wchar_t o[64]; int caps; Lang l = F[i].in[0] >= 0x400 || F[i].in[1] >= 0x400 ? LANG_UK : LANG_EN;
          int r = core_fix_word(l, F[i].in, F[i].flags, o, 64, &caps);
          int ok = F[i].out ? (r && !wcscmp(o, F[i].out)) : !r;
          if (!ok) fails++;
          printf("%s fix %ls -> %ls\n", ok ? "ok  " : "FAIL", F[i].in, r ? o : L"(none)");
      }
      int ok = core_sentence_end(L"кінець.") && core_sentence_end(L"так?") && !core_sentence_end(L"т.д.") &&
               !core_sentence_end(L"напр.") && !core_sentence_end(L"Т.") && !core_sentence_end(L"1.") && !core_sentence_end(L"...");
      printf("%s sentence ends\n", ok ? "ok  " : "FAIL"); if (!ok) fails++; }
    /* brands and user replacements */
    { const wchar_t *f[] = { L"актоп", L"звпр" }, *to[] = { L"ACTOP", L"з повагою, Федір" };
      core_set_replacements(f, to, 2);
      static const struct { const wchar_t *in, *out; int flags; } R[] = {
        { L"ikea", L"IKEA", FIX_BRANDS }, { L"Ikea,", L"IKEA,", FIX_BRANDS }, { L"iphone", L"iPhone", FIX_BRANDS },
        { L"(dewalt)", L"(DeWalt)", FIX_BRANDS }, { L"skoda", L"Škoda", FIX_BRANDS }, { L"apple", 0, FIX_BRANDS },
        { L"shell", 0, FIX_BRANDS }, { L"docker", 0, FIX_BRANDS }, { L"IKEA", 0, FIX_BRANDS },
        { L"Хюндай", 0, FIX_BRANDS }, { L"Хюндай", L"Hyundai", FIX_BRANDS_CYR }, { L"ікея", L"IKEA", FIX_BRANDS_CYR },
        { L"Хюндаю", 0, FIX_BRANDS_CYR }, { L"шкода", 0, FIX_BRANDS_CYR }, { L"актоп", L"ACTOP", 0 },
        { L"Звпр.", L"З повагою, Федір.", 0 } };
      for (unsigned i = 0; i < sizeof R / sizeof R[0]; i++) {
          wchar_t o[160]; int r = core_replace(R[i].in, R[i].flags, o, 160);
          int ok = R[i].out ? (r == 1 && !wcscmp(o, R[i].out)) : r != 1;
          if (!ok) fails++;
          printf("%s replace %ls -> %ls\n", ok ? "ok  " : "FAIL", R[i].in, r == 1 ? o : L"(none)");
      }
      core_set_replacements(NULL, NULL, 0); }
    core_add_exception(L"ghbdsn"); t(L"ghbdsn", LANG_EN, 0);
    printf("%d failures\n", fails);
    return fails != 0;
}
