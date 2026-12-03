#!/usr/bin/env python3
"""Vectorised offline replica of SmartCorrector.evaluate for fast weight search.
Features per candidate: native relative score, edit cost, LM log-prob relative to best, whitelist flag.
Final numbers are always re-verified on the emulator with the real Kotlin code."""
import json
import math
import sys

import numpy as np

import tune  # for edit_cost / helpers

K = 10


def norm(s):
    return None if s is None else s.lower().replace("’", "'")


class Data:
    pass


def build(dump, lmpath):
    rows = [json.loads(l) for l in open(dump)]
    rows = [r for r in rows if "raw" in r]
    lm = json.load(open(lmpath)) if lmpath else {}
    n = len(rows)
    d = Data()
    d.rows = rows
    d.ap = np.zeros((n, K)); d.absn = np.zeros((n, K)); d.nat = np.zeros((n, K)); d.edit = np.zeros((n, K)); d.lm = np.zeros((n, K)); d.wl = np.zeros((n, K))
    d.valid = np.zeros((n, K), bool); d.known = np.zeros(n, bool); d.haslm = np.zeros(n, bool)
    d.words = []
    d.kind = []; d.typed_len = np.zeros(n, int)
    d.is_ctrl = np.zeros(n, bool); d.intended_idx = np.full(n, -1)
    for ci, r in enumerate(rows):
        raw = r["raw"]; typed = r["typed"]
        cands = raw["cands"]
        best_native = max([c[1] for c in cands] + [1])
        pool = [(typed, best_native, 0)]
        for c in cands:
            if c[0].lower() != typed.lower() and all(c[0] != p[0] for p in pool):
                pool.append((c[0], c[1], c[2] if len(c) > 2 else 0))
        pool = pool[:K]
        d.words.append([p[0] for p in pool])
        known = raw["known"] or any(c[0].lower() == typed.lower() for c in cands)   # case-only dictionary match counts as known
        d.known[ci] = known
        d.typed_len[ci] = len(typed)
        d.kind.append("typo" if r["kind"].startswith("typo") else r["kind"])
        d.is_ctrl[ci] = typed == r["intended"]
        scores = lm.get(r["id"])
        if scores and len(scores) == len(pool):
            mx = max(scores); d.haslm[ci] = True
        for i, (w, s, wl) in enumerate(pool):
            d.valid[ci, i] = True
            rel = max(-8.0, min(0.0, math.log(max(s, 1) / best_native)))
            d.nat[ci, i] = rel if i else (0.0 if known else -4.0)
            d.edit[ci, i] = tune.edit_cost(typed, w) if i else 0.0
            d.wl[ci, i] = wl
            d.ap[ci, i] = 1.0 if (i and not known and "'" in w and w.lower().replace("'", "") == typed.lower()) else 0.0
            d.absn[ci, i] = max(-2.0, min(2.0, math.log(max(s, 1) / 3e5))) if i else 0.0
            if d.haslm[ci]:
                d.lm[ci, i] = scores[i]
            if norm(w) == norm(r["intended"]) and d.intended_idx[ci] < 0:
                d.intended_idx[ci] = i
    return d


def decide(d, w, aggr=0.5):
    base = w["native"] * d.nat - w["edit"] * d.edit + w.get("wl", 3.0) * d.wl + w.get("wa", 0.0) * d.absn + w.get("wap", 0.0) * d.ap
    base = np.where(d.valid, base, -1e9)
    P = int(w.get("P", 10)); pen = w.get("pen", 1.0)
    # prune: typed word + top-P alternatives by non-LM score are scored by the LM
    alt = base.copy(); alt[:, 0] = -1e18
    rank = np.argsort(-alt, axis=1)
    kept = np.zeros_like(d.valid)
    kept[:, 0] = True
    rows = np.arange(len(base))[:, None]
    kept[rows, rank[:, :P]] = True
    kept &= d.valid
    lmk_max = np.where(kept, d.lm, -1e18).max(1, keepdims=True)
    lmk_min = np.where(kept, d.lm, 1e18).min(1, keepdims=True)
    lmrel = np.where(kept, d.lm - lmk_max, lmk_min - pen - lmk_max)
    lmrel = np.where(d.haslm[:, None], lmrel, 0.0)
    T = base + w["neural"] * lmrel
    T = np.where(d.valid, T, -1e9)
    best = T.argmax(1)
    margin = T[np.arange(len(best)), best] - T[:, 0]
    need = np.where(d.known, w["mk"], w["mu"]) + (0.5 - aggr) * 2.0
    correct = (best != 0) & (margin >= need) & (d.typed_len > 1)
    return best, correct, T


def evaluate(d, w, aggr=0.5):
    best, correct, T = decide(d, w, aggr)
    out = {}
    wordof = lambda ci, i: d.words[ci][i]
    res = []
    for ci, r in enumerate(d.rows):
        auto = wordof(ci, best[ci]) if correct[ci] else None
        typed, intended = r["typed"], r["intended"]
        a = norm(auto)
        if d.is_ctrl[ci]:
            res.append("harmed" if a is not None and a != norm(typed) else "ok")
        elif a is None or a == norm(typed):
            res.append("missed")
        else:
            res.append("fixed" if a == norm(intended) else "wrong")
    res = np.array(res)
    kinds = np.array(d.kind)
    def pct(mask, label):
        m = mask.sum()
        return 100.0 * (res[mask] == label).sum() / max(m, 1)
    typo = ~d.is_ctrl
    out["typo_fixed"] = pct(typo, "fixed"); out["typo_wrong"] = pct(typo, "wrong"); out["typo_missed"] = pct(typo, "missed")
    out["ctrl_harmed"] = pct(d.is_ctrl, "harmed")
    out["clean_harmed"] = pct(kinds == "clean", "harmed")
    out["real_fixed"] = pct(kinds == "realword", "fixed"); out["real_wrong"] = pct(kinds == "realword", "wrong")
    out["realclean_harmed"] = pct(kinds == "realclean", "harmed")
    out["apos_fixed"] = pct(kinds == "apostrophe", "fixed")
    out["slang_harmed"] = pct(kinds == "slang", "harmed"); out["has_slang"] = bool((kinds == "slang").any())
    top1 = np.array([norm(d.words[ci][best[ci]]) == norm(r["intended"]) for ci, r in enumerate(d.rows)])
    out["top1"] = 100.0 * top1[typo].mean()
    # oracle: is intended even in the pool?
    out["recall"] = 100.0 * (d.intended_idx[typo] >= 0).mean()
    return out


def concat(a, b):
    d = Data()
    d.rows = a.rows + b.rows; d.words = a.words + b.words; d.kind = a.kind + b.kind
    for f in ("ap", "absn", "nat", "edit", "lm", "wl", "valid", "known", "haslm", "typed_len", "is_ctrl", "intended_idx"):
        setattr(d, f, np.concatenate([getattr(a, f), getattr(b, f)]))
    return d


def utility(o):
    """what the user feels: fixes are good; wrong corrections and harming correct words are worse than missing."""
    return (o["typo_fixed"] - 2.0 * o["typo_wrong"] - 8.0 * o["ctrl_harmed"] - 3.0 * o["realclean_harmed"]
            - 3.0 * o["slang_harmed"] + 0.3 * o["real_fixed"] + 0.3 * o["apos_fixed"])


def fmt(o):
    return (f"typos fixed {o['typo_fixed']:5.1f}% wrong {o['typo_wrong']:4.1f}% missed {o['typo_missed']:5.1f}% | "
            f"clean harmed {o['ctrl_harmed']:4.2f}% | realword fixed {o['real_fixed']:5.1f}% (realclean harmed {o['realclean_harmed']:4.2f}%) | "
            f"apos {o['apos_fixed']:5.1f}% | " + (f"slang harmed {o['slang_harmed']:4.2f}% | " if o['has_slang'] else "") + f"top1 {o['top1']:5.1f}% | pool recall {o['recall']:5.1f}%")


def search(d, grid, aggr=0.5):
    import itertools
    best, bw = -1e9, None
    keys = list(grid)
    for vals in itertools.product(*grid.values()):
        w = dict(zip(keys, vals))
        u = utility(evaluate(d, w, aggr))
        if u > best:
            best, bw = u, w
    return bw, best


if __name__ == "__main__":
    tr = build(sys.argv[1], sys.argv[2]); te = build(sys.argv[3], sys.argv[4])
    grid = dict(native=[0.2, 0.4, 0.6, 0.9], edit=[0.6, 1.0, 1.6, 2.4], neural=[0.6, 0.9, 1.2, 1.6],
                mk=[2.0, 3.0, 4.0, 5.0, 7.0], mu=[-0.5, 0.0, 0.5, 1.0, 1.5], wl=[1.0, 3.0, 6.0])
    bw, u = search(tr, grid)
    print("best weights", bw, "train utility", round(u, 2))
    print("TRAIN", fmt(evaluate(tr, bw)))
    print("TEST ", fmt(evaluate(te, bw)))
