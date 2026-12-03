#!/usr/bin/env python3
"""Generate typing test cases (typo / clean / real-word / apostrophe) from a plain-text corpus.

Output TSV columns: id, prev words (space separated, "<s>" = start of sentence), typed, intended, kind
"""
import random
import re
import sys
from collections import Counter

ROWS = ["qwertyuiop", "asdfghjkl", "zxcvbnm"]
POS = {c: (i + off, r) for r, (row, off) in enumerate(zip(ROWS, (0, .25, .75))) for i, c in enumerate(row)}


def neighbours(c):
    px, py = POS[c]
    return [o for o, (x, y) in POS.items() if o != c and ((x - px) ** 2 + (y - py) ** 2) ** .5 < 1.6]


CONFUSABLE = [("their", "there"), ("your", "you're"), ("its", "it's"), ("then", "than"), ("to", "too"),
              ("form", "from"), ("were", "where"), ("loose", "lose"), ("affect", "effect"), ("quiet", "quite"),
              ("whether", "weather"), ("of", "off"), ("hear", "here"), ("write", "right"), ("accept", "except"),
              ("principal", "principle"), ("whole", "hole"), ("knew", "new"), ("lead", "led")]
CONF = {}
for a, b in CONFUSABLE:
    CONF.setdefault(a, []).append(b)
    CONF.setdefault(b, []).append(a)
APOS = {"im": "i'm", "dont": "don't", "cant": "can't", "ive": "i've", "youre": "you're", "wont": "won't",
        "didnt": "didn't", "isnt": "isn't", "thats": "that's", "doesnt": "doesn't", "couldnt": "couldn't",
        "wasnt": "wasn't", "theyre": "they're", "ill": "i'll", "hes": "he's", "shes": "she's"}
APOS_INV = {v: k for k, v in APOS.items()}


def typo(w, rnd):
    """returns (typo, kind) or None"""
    kinds = ["adj"] * 30 + ["omit"] * 20 + ["swap"] * 15 + ["dup"] * 10 + ["ins"] * 10 + ["vowel"] * 10 + ["far"] * 5
    for _ in range(10):
        k = rnd.choice(kinds)
        i = rnd.randrange(len(w))
        if k == "adj" and w[i] in POS:
            t = w[:i] + rnd.choice(neighbours(w[i])) + w[i + 1:]
        elif k == "omit" and len(w) > 3:
            t = w[:i] + w[i + 1:]
        elif k == "swap" and i < len(w) - 1 and w[i] != w[i + 1]:
            t = w[:i] + w[i + 1] + w[i] + w[i + 2:]
        elif k == "dup":
            t = w[:i] + w[i] + w[i:]
        elif k == "ins" and w[i] in POS:
            t = w[:i] + rnd.choice(neighbours(w[i])) + w[i:]
        elif k == "vowel" and w[i] in "aeiou":
            t = w[:i] + rnd.choice([v for v in "aeiou" if v != w[i]]) + w[i + 1:]
        elif k == "far" and w[i] in POS:
            t = w[:i] + rnd.choice([c for c in POS if c != w[i]]) + w[i + 1:]
        else:
            continue
        if t != w and t.isalpha():
            return t, k
    return None


def main(corpus, out, seed, n_typo, n_clean, n_real, n_apos, skip_chars, take_chars):
    rnd = random.Random(seed)
    text = open(corpus, encoding="utf-8", errors="ignore").read()[skip_chars:skip_chars + take_chars].lower()
    sentences = [s for s in re.split(r"(?<=[.!?])\s+|\n\s*\n", text) if len(s) > 20]
    toks = [re.findall(r"[a-z]+(?:'[a-z]+)?", s) for s in sentences]
    toks = [t for t in toks if len(t) >= 4]
    freq = Counter(w for t in toks for w in t)
    common = {w for w, c in freq.items() if c >= 5 and len(w) >= 3 and "'" not in w}

    def wide(t, i):
        return " ".join((["<s>"] if i < 12 else []) + t[max(0, i - 12):i])

    def ctx(t, i):
        prev = t[max(0, i - 2):i]
        if i < 2:
            prev = ["<s>"] + prev
        return " ".join(prev)

    cases = {"typo": [], "clean": [], "real": [], "apos": [], "realclean": []}
    positions = [(si, i) for si, t in enumerate(toks) for i in range(len(t))]
    rnd.shuffle(positions)
    for si, i in positions:
        t = toks[si]; w = t[i]
        if w in common and len(cases["typo"]) < n_typo:
            r = typo(w, rnd)
            if r: cases["typo"].append((ctx(t, i), r[0], w, "typo_" + r[1], wide(t, i)))
        elif w in common and len(cases["clean"]) < n_clean:
            cases["clean"].append((ctx(t, i), w, w, "clean", wide(t, i)))
        if w in CONF and len(cases["real"]) < n_real:
            wrong = rnd.choice(CONF[w]).replace("'", "")
            if "'" not in w and wrong.isalpha():
                cases["real"].append((ctx(t, i), wrong, w, "realword", wide(t, i)))
        elif w in CONF and "'" not in w and len(cases["realclean"]) < n_real:
            cases["realclean"].append((ctx(t, i), w, w, "realclean", wide(t, i)))
        if w in APOS_INV and len(cases["apos"]) < n_apos:
            cases["apos"].append((ctx(t, i), APOS_INV[w], w, "apostrophe", wide(t, i)))
    n = 0
    with open(out, "w") as f:
        for kind, cs in cases.items():
            for prev, typed, intended, k, wd in cs:
                f.write(f"{n}\t{prev}\t{typed}\t{intended}\t{k}\t{wd}\n"); n += 1
    print({k: len(v) for k, v in cases.items()}, "total", n)


if __name__ == "__main__":
    # train: first part of the corpus, test: a disjoint later part
    corpus, out, seed = sys.argv[1], sys.argv[2], int(sys.argv[3])
    skip, take = int(sys.argv[4]), int(sys.argv[5])
    main(corpus, out, seed, 2400, 1200, 500, 300, skip, take)
