#!/usr/bin/env python3
"""Casual-text test set from the UCI SMS corpus (ham messages).
kinds: typo_* (typos injected into standard English words), clean (standard words), slang (non-standard words that
must NOT be changed: u, ur, lol, dun, ...), realword (their/there style swaps).
usage: gen_sms.py SMSSpamCollection big.txt out.tsv seed half(0|1)
"""
import random
import re
import sys
from collections import Counter

sys.path.insert(0, __file__.rsplit("/", 1)[0])
import gen_cases as g

sms, big, out, seed, half = sys.argv[1], sys.argv[2], sys.argv[3], int(sys.argv[4]), int(sys.argv[5])
rnd = random.Random(seed)
std = Counter(re.findall(r"[a-z]+", open(big, encoding="utf-8", errors="ignore").read().lower()))
msgs = [l.split("\t", 1)[1].strip().lower() for l in open(sms, encoding="utf-8", errors="ignore") if l.startswith("ham\t")]
msgs = [m for i, m in enumerate(msgs) if i % 2 == half]   # disjoint halves: 0 = tuning, 1 = held-out
toks = [re.findall(r"[a-z]+(?:'[a-z]+)?", m) for m in msgs]
toks = [t for t in toks if len(t) >= 4]
freq = Counter(w for t in toks for w in t)


def wide(t, i):
    return " ".join((["<s>"] if i < 12 else []) + t[max(0, i - 12):i])


def ctx(t, i):
    prev = t[max(0, i - 2):i]
    if i < 2:
        prev = ["<s>"] + prev
    return " ".join(prev)


cases = {"typo": [], "clean": [], "slang": [], "real": []}
pos = [(si, i) for si, t in enumerate(toks) for i in range(len(t))]
rnd.shuffle(pos)
for si, i in pos:
    t = toks[si]; w = t[i]
    is_std = std[w] >= 50 and "'" not in w
    if is_std and len(w) >= 3 and len(cases["typo"]) < 1100:
        r = g.typo(w, rnd)
        if r:
            cases["typo"].append((ctx(t, i), r[0], w, "typo_" + r[1], wide(t, i)))
            continue
    if is_std and len(cases["clean"]) < 500:
        cases["clean"].append((ctx(t, i), w, w, "clean", wide(t, i)))
    elif not is_std and freq[w] >= 3 and "'" not in w and len(cases["slang"]) < 600:
        cases["slang"].append((ctx(t, i), w, w, "slang", wide(t, i)))
    if w in g.CONF and "'" not in w and len(cases["real"]) < 200:
        wrong = rnd.choice(g.CONF[w]).replace("'", "")
        if wrong.isalpha():
            cases["real"].append((ctx(t, i), wrong, w, "realword", wide(t, i)))
n = 0
with open(out, "w") as f:
    for kind, cs in cases.items():
        for prev, typed, intended, k, wd in cs:
            f.write(f"{n}\t{prev}\t{typed}\t{intended}\t{k}\t{wd}\n"); n += 1
print({k: len(v) for k, v in cases.items()}, "total", n)
