"""Shared model-building code: alphabets, layout mapping, trigram tables, dictionaries."""
import math, wordfreq

EN_ALPHA = "abcdefghijklmnopqrstuvwxyz'"
UK_ALPHA = "абвгґдеєжзиіїйклмнопрстуфхцчшщьюя'"
# Standard Windows US <-> Ukrainian (Enhanced) key positions, used only for tests/collisions.
EN_KEYS = "qwertyuiop[]asdfghjkl;'zxcvbnm,.`\\"
UK_KEYS = "йцукенгшщзхїфівапролджєячсмитьбю'ґ"
EN2UK = dict(zip(EN_KEYS, UK_KEYS))
UK2EN = dict(zip(UK_KEYS, EN_KEYS))

def norm(w):
    return w.lower().replace('’', "'").replace('ʼ', "'")

def words(lang, n):
    alpha = EN_ALPHA if lang == 'en' else UK_ALPHA
    out = []
    for w in wordfreq.top_n_list(lang, n * 2):
        w = norm(w)
        if w and all(c in alpha for c in w) and w[0] != "'" and w[-1] != "'":
            out.append(w)
        if len(out) >= n:
            break
    return out

def trigram_table(lang, train_words):
    alpha = EN_ALPHA if lang == 'en' else UK_ALPHA
    A = len(alpha) + 1  # index 0 = word boundary
    idx = {c: i + 1 for i, c in enumerate(alpha)}
    cnt = [0.0] * (A ** 3)
    for w in train_words:
        f = wordfreq.word_frequency(w, lang)
        wt = f ** 0.25
        s = [0, 0] + [idx[c] for c in w] + [0]
        for i in range(2, len(s)):
            cnt[(s[i-2] * A + s[i-1]) * A + s[i]] += wt
    tab = []
    for ctx in range(A * A):
        row = cnt[ctx * A:(ctx + 1) * A]
        tot = sum(row)
        for c in range(A):
            p = (row[c] + 0.002 * (tot + 1e-9) / A + 1e-9) / (tot + 0.002 * (tot + 1e-9) + A * 1e-9)
            lp = max(-25.0, math.log2(p))
            tab.append(int(round(-lp * 10)))  # 0..250, store as uint8 in tenths of a bit
    return alpha, tab

def score(word, alpha, tab):
    """Average cost (bits*10) per symbol; lower = more plausible."""
    A = len(alpha) + 1
    idx = {c: i + 1 for i, c in enumerate(alpha)}
    s = [0, 0] + [idx[c] for c in word] + [0]
    tot = 0
    for i in range(2, len(s)):
        tot += tab[(s[i-2] * A + s[i-1]) * A + s[i]]
    return tot / (len(s) - 2)
