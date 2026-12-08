import sys; sys.path.insert(0, 'tools')
from model import *
en_all = words('en', 150000); uk_all = words('uk', 200000)
EN_N, UK_N = 60000, 100000
en_dict = {w: r + 1 for r, w in enumerate(en_all[:EN_N])}
uk_dict = {w: r + 1 for r, w in enumerate(uk_all[:UK_N])}
_, en_tab = trigram_table('en', en_all[:100000])
_, uk_tab = trigram_table('uk', uk_all[:150000])
def conv(w, m): return ''.join(m.get(c, '?') for c in w)
# collisions: UK word typed in EN layout gives an EN dictionary word
col = [(u, conv(u, UK2EN), r, en_dict[conv(u, UK2EN)]) for u, r in uk_dict.items() if conv(u, UK2EN) in en_dict]
#print('UK->EN collisions', len(col), sorted(col, key=lambda x: x[2])[:40])
col2 = [(e, conv(e, EN2UK), r, uk_dict[conv(e, EN2UK)]) for e, r in en_dict.items() if '?' not in conv(e, EN2UK) and conv(e, EN2UK) in uk_dict]
#print('EN->UK collisions', len(col2), sorted(col2, key=lambda x: x[2])[:40])
# score distributions for unknown words (outside dict) — genuine vs wrong-layout
import statistics
en_unk = en_all[EN_N:EN_N+5000]; uk_unk = uk_all[UK_N:UK_N+5000]
def sc_en(w): return score(w, EN_ALPHA, en_tab)
def sc_uk(w): return score(w, UK_ALPHA, uk_tab)
for T in [0, 10, 20, 30, 40, 50, 60]:
    # false positive: genuine EN word (cur=en), alt = uk conversion, switch if sc_en(cur)-sc_uk(alt) > T
    fp_en = sum(1 for w in en_unk if len(w) >= 4 and '?' not in conv(w, EN2UK) and sc_en(w) - sc_uk(conv(w, EN2UK)) > T)
    fp_uk = sum(1 for w in uk_unk if len(w) >= 4 and all(c in EN_ALPHA for c in conv(w,UK2EN)) and sc_uk(w) - sc_en(conv(w, UK2EN)) > T)
    tp_en = sum(1 for w in uk_unk if len(w) >= 4 and all(c in EN_ALPHA for c in conv(w,UK2EN)) and sc_en(conv(w, UK2EN)) - sc_uk(w) > T)   # uk typed in en layout
    tp_uk = sum(1 for w in en_unk if len(w) >= 4 and '?' not in conv(w, EN2UK) and sc_uk(conv(w, EN2UK)) - sc_en(w) > T)
    print(T, 'FP en', fp_en, 'FP uk', fp_uk, 'TP(uk-in-en)', tp_en, 'TP(en-in-uk)', tp_uk, '/ 5000')

n=sum(1 for w in uk_unk if len(w)>=4 and all(c in EN_ALPHA for c in conv(w,UK2EN))); print('uk unk w/o bjzx-letters', n)
n=sum(1 for w in en_unk if len(w)>=4 and '?' not in conv(w,EN2UK)); print('en unk', n)
