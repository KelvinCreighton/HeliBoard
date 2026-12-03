#!/usr/bin/env python3
"""Offline replica of SmartCorrector.evaluate (kept in sync by hand), used to grid-search the weights on
dumped native candidates + LM scores. Final numbers are re-verified on the emulator with the real code."""
import itertools
import json
import math
import sys
from collections import defaultdict

ROWS = ["qwertyuiop", "asdfghjkl", "zxcvbnm"]
POS = {c: (i + off, r) for r, (row, off) in enumerate(zip(ROWS, (0, .25, .75))) for i, c in enumerate(row)}
VOW = "aeiou"


def kd(a, b):
    if a not in POS or b not in POS:
        return 10.0
    return math.hypot(POS[a][0] - POS[b][0], POS[a][1] - POS[b][1])


def sub(t, i):
    t, i = t.lower(), i.lower()
    if t == i:
        return 0.0
    if kd(t, i) < 1.6:
        return 0.45
    if t in VOW and i in VOW:
        return 0.75
    return 1.0


def insdel(c, nb):
    if c in "'’":
        return 0.25
    if nb is not None and nb.lower() == c.lower():
        return 0.45
    return 1.0


_cache = {}


def edit_cost(a, b):
    k = (a, b)
    if k in _cache:
        return _cache[k]
    n, m = len(a), len(b)
    d = [[0.0] * (m + 1) for _ in range(n + 1)]
    for i in range(1, n + 1):
        d[i][0] = d[i - 1][0] + insdel(a[i - 1], a[i - 2] if i > 1 else None)
    for j in range(1, m + 1):
        d[0][j] = d[0][j - 1] + insdel(b[j - 1], b[j - 2] if j > 1 else None)
    for i in range(1, n + 1):
        for j in range(1, m + 1):
            best = d[i - 1][j - 1] + sub(a[i - 1], b[j - 1])
            best = min(best, d[i - 1][j] + insdel(a[i - 1], a[i - 2] if i > 1 else None))
            best = min(best, d[i][j - 1] + insdel(b[j - 1], b[j - 2] if j > 1 else None))
            if i > 1 and j > 1 and a[i - 1].lower() == b[j - 2].lower() and a[i - 2].lower() == b[j - 1].lower():
                best = min(best, d[i - 2][j - 2] + 0.5)
            d[i][j] = best
    _cache[k] = d[n][m]
    return d[n][m]


def evaluate(row, lm, w, aggr=0.5):
    raw = row["raw"]; typed = row["typed"]; known = raw["known"]
    cands = [(c, s) for c, s in raw["cands"]]
    best_native = max([s for _, s in cands] + [1])
    pool = [(typed, best_native)]
    for c, s in cands:
        if c.lower() != typed.lower() and all(c != p[0] for p in pool):
            pool.append((c, s))
    pool = pool[:10]
    lms = lm if lm and len(lm) == len(pool) else None
    lmax = max(lms) if lms else None
    tot = []
    for i, (c, s) in enumerate(pool):
        is_t = i == 0
        t = 0.0
        rel = max(-8.0, min(0.0, math.log(max(s, 1) / best_native)))
        t += w["native"] * ((0.0 if known else -4.0) if is_t else rel)
        if not is_t:
            t -= w["edit"] * edit_cost(typed, c)
        if lms:
            t += w["neural"] * (lms[i] - lmax)
        tot.append(t)
    order = sorted(range(len(pool)), key=lambda i: -tot[i])
    best = order[0]
    margin = tot[best] - tot[0]
    needed = (w["mk"] if known else w["mu"]) + (0.5 - aggr) * 2.0
    verdict = best != 0 and margin >= needed and len(typed) > 1
    return [pool[i][0] for i in order], pool[best][0], verdict


def norm(s):
    return None if s is None else s.lower().replace("’", "'")


def score(rows, lmscores, w, detail=False):
    c = defaultdict(lambda: defaultdict(int))
    for r in rows:
        if "raw" not in r:
            continue
        ranked, best, verdict = evaluate(r, lmscores.get(r["id"]), w)
        auto = best if verdict else None
        typed, intended = r["typed"], r["intended"]
        kind = "typo" if r["kind"].startswith("typo") else r["kind"]
        a = norm(auto)
        if typed == intended:
            res = "harmed" if a is not None and a != norm(typed) else "ok"
        elif a is None or a == norm(typed):
            res = "missed"
        else:
            res = "fixed" if a == norm(intended) else "wrong"
        c[kind][res] += 1
        c[kind]["n"] += 1
        if typed != intended:
            c["ALLTYPO"][res] += 1; c["ALLTYPO"]["n"] += 1
            c["ALLTYPO"]["top1"] += norm(ranked[0]) == norm(intended)
        else:
            c["CTRL"][res] += 1; c["CTRL"]["n"] += 1
    return c


def utility(c):
    """single number to maximise: fixes are good, wrong/harm are costly (user-visible annoyance)"""
    t, k = c["ALLTYPO"], c["CTRL"]
    return (t["fixed"] - 2.0 * t["wrong"]) / max(t["n"], 1) - 6.0 * k["harmed"] / max(k["n"], 1) * 0.5


def report(c, label):
    t, k = c["ALLTYPO"], c["CTRL"]
    n = max(t["n"], 1)
    print(f"{label:<26} typos fixed {100*t['fixed']/n:5.1f}% wrong {100*t['wrong']/n:4.1f}% missed {100*t['missed']/n:5.1f}% | "
          f"clean harmed {100*k['harmed']/max(k['n'],1):4.2f}% | realword fixed {100*c['realword']['fixed']/max(c['realword']['n'],1):5.1f}% "
          f"realclean harmed {100*c['realclean']['harmed']/max(c['realclean']['n'],1):4.1f}% | apos fixed {100*c['apostrophe']['fixed']/max(c['apostrophe']['n'],1):5.1f}% | top1 {100*t['top1']/n:5.1f}%")


def load(dump, lmpath):
    rows = [json.loads(l) for l in open(dump)]
    lm = json.load(open(lmpath)) if lmpath else {}
    return rows, lm


if __name__ == "__main__":
    train_dump, train_lm, test_dump, test_lm = sys.argv[1:5]
    tr, trlm = load(train_dump, train_lm)
    te, telm = load(test_dump, test_lm)
    base = dict(native=0.55, edit=1.6, neural=0.85, mk=5.0, mu=1.0)
    report(score(tr, trlm, base), "train default")
    grid = dict(native=[0.3, 0.6, 1.0], edit=[0.8, 1.6, 2.4], neural=[0.0, 0.5, 1.0, 1.5],
                mk=[2.0, 3.5, 5.0, 7.0], mu=[0.0, 0.5, 1.0, 2.0])
    best, bw = -9, None
    for vals in itertools.product(*grid.values()):
        w = dict(zip(grid, vals))
        u = utility(score(tr, trlm, w))
        if u > best:
            best, bw = u, w
    print("best on train:", bw, "utility", round(best, 4))
    report(score(tr, trlm, bw), "train tuned")
    report(score(te, telm, bw), "TEST tuned")
