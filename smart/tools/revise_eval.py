#!/usr/bin/env python3
"""Offline evaluation of context revision (re-judging a committed word once 1..5 following words are known).

Stage 1 (queries): builds LM queries for every case and every right-context length; run them with lm_eval.
Stage 2 (eval):    simulates typing: the word is first committed as the current-word autocorrect decided (dump),
                   then re-judged after each following word (up to N), and locked once changed.
Cases: typo/clean/realword/slang rows from benchmark dumps (real decoder candidates), plus 'conf' cases: every
occurrence of a confusable word in held-out text, typed correctly (must stay) or swapped (should be fixed).
usage: revise_eval.py queries <dump> <corpus-kind big|sms> <corpus> <out.json> [conf-sample]
       revise_eval.py eval <cases.json> <lm-out.tsv> [grid]
"""
UNK_OFFSET = 0.0
import os
import json, math, random, re, sys
sys.path.insert(0, __file__.rsplit("/", 1)[0])
import tune
from gen_cases import CONFUSABLE
# benchmark data: smart/out, or wherever SMART_OUT points
OUT = os.environ.get("SMART_OUT") or os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "out")

GROUPS = [["its", "it's"], ["your", "you're"], ["were", "we're", "where"], ["their", "there", "they're"],
          ["lets", "let's"], ["then", "than"], ["to", "too"], ["ill", "i'll"], ["well", "we'll"], ["cant", "can't"],
          ["wont", "won't"], ["whose", "who's"], ["loose", "lose"], ["id", "i'd"], ["form", "from"],
          ["quiet", "quite"], ["hear", "here"], ["affect", "effect"], ["accept", "except"], ["weather", "whether"],
          ["whole", "hole"], ["peace", "piece"], ["threw", "through"], ["passed", "past"], ["hes", "he's"],
          ["shes", "she's"], ["thats", "that's"], ["whats", "what's"], ["wed", "we'd"], ["shell", "she'll"],
          ["hell", "he'll"], ["of", "off"], ["witch", "which"], ["breath", "breathe"], ["advice", "advise"], ["know", "now"],
          ["write", "right"], ["new", "knew"], ["lead", "led"], ["principal", "principle"]]
ALT = {}
for g in GROUPS:
    for w in g: ALT[w] = [x for x in g if x != w]
K = 10; NMAX = 3; LMC = 4

def sentences(kind, path):
    if kind == "big":
        text = open(path, encoding="utf-8", errors="ignore").read().lower()
        ss = [s for s in re.split(r"(?<=[.!?])\s+|\n\s*\n", text) if len(s) > 20]
    else:
        ss = [l.split("\t", 1)[1].strip().lower() for l in open(path, encoding="utf-8", errors="ignore") if l.startswith("ham\t")]
    toks = [re.findall(r"[a-z]+(?:'[a-z]+)?", s) for s in ss]
    return [t for t in toks if len(t) >= 4]

def wide(t, i): return " ".join((["<s>"] if i < 12 else []) + t[max(0, i - 12):i])

def queries(dump, kind, corpus, out, conf_n=0, max_rows=10**9):
    toks = sentences(kind, corpus)
    index = {}
    for t in toks:
        for i in range(len(t)):
            index.setdefault(wide(t, i) + "|" + t[i], t[i + 1:i + 1 + NMAX])
    cases = []
    for l in open(dump):
        r = json.loads(l)
        if "raw" not in r: continue
        rest = index.get(r["wide"] + "|" + r["intended"])
        if not rest: continue
        typed = r["typed"]; cands = r["raw"]["cands"]
        best_native = max([c[1] for c in cands] + [1])
        pool = [[typed, best_native, 0]]
        for c in cands:
            if c[0].lower() != typed.lower() and all(c[0].lower() != p[0].lower() for p in pool): pool.append([c[0], c[1], c[2] if len(c) > 2 else 0])
        pool = pool[:K]
        committed = (r.get("smart_auto") or typed)
        if all(committed.lower() != p[0].lower() for p in pool): pool.append([committed, best_native, 0])
        cases.append(dict(id=r["id"], kind=r["kind"].split("_")[0], left=r["wide"].replace("<s>", "").strip(), typed=typed,
                          intended=r["intended"], committed=committed, known=r["raw"]["known"] or any(c[0].lower() == typed.lower() for c in cands),
                          pool=pool, rest=rest))
    # confusable words in running text (not in the dump): correct ones must stay, swapped ones should be fixed
    rnd = random.Random(7); conf = []
    half = 1 if "test" in out else 0   # disjoint sentences for tuning and held-out evaluation
    for si, t in enumerate(toks):
        if si % 2 != half: continue
        for i, w in enumerate(t):
            if w in ALT and len(t) > i + 1: conf.append((t, i))
    rnd.shuffle(conf)
    for t, i in conf[:conf_n]:
        w = t[i]
        for typed, kind2 in ((w, "confclean"), (rnd.choice(ALT[w]), "confwrong")):
            pool = [[typed, 1, 0]] + [[a, 1, 0] for a in ALT[typed]]
            cases.append(dict(id=f"c{len(cases)}", kind=kind2, left=wide(t, i).replace("<s>", "").strip(), typed=typed, intended=w,
                              committed=typed, known=True, pool=pool, rest=t[i + 1:i + 1 + NMAX], conf=True))
    for c in cases:  # confusable alternatives are always candidates
        for w in (c["typed"], c["committed"]):
            for a in ALT.get(w.lower(), []):
                if all(a != p[0].lower() for p in c["pool"]): c["pool"].append([a, c["pool"][0][1], 0, 1])
    rnd2 = random.Random(3)
    big_ = [c for c in cases if c["kind"] in ("typo", "clean", "realword", "slang", "apostrophe", "realclean")]
    rest_ = [c for c in cases if c not in big_]
    rnd2.shuffle(big_); cases = big_[:max_rows] + rest_
    for c in cases:
        b = base(c); keep = {0}
        keep |= {i for i, p in enumerate(c["pool"]) if p[0].lower() == c["committed"].lower() or len(p) > 3}
        others = sorted((i for i in range(len(b)) if i not in keep), key=lambda i: -b[i])[:LMC]
        c["pool"] = [p for i, p in enumerate(c["pool"]) if i in keep or i in others]
    json.dump(cases, open(out, "w"))
    with open(out + ".q", "w") as f:
        for c in cases:
            for r in range(1, len(c["rest"]) + 1):
                rest = " ".join(c["rest"][:r])
                f.write(c["left"] + "\t" + "\t".join(p[0].lower() + " " + rest for p in c["pool"]) + "\n")
    print(len(cases), "cases", sum(len(c["rest"]) for c in cases), "queries")

CASUAL = set("lol lmao lmfao rofl omg omw idk idc tbh btw brb imo imho ikr tho thx thnx pls plz ur ya yea yeah yep yup nah nope gonna wanna gotta kinda sorta dunno aight smh fr ngl rn ty np wyd hbu wbu lmk ttyl bc cuz coz ok okay kk hmm hmmm haha hahaha hehe xd xoxo jk fyi asap irl bff dm dms pm gf bf bday gn gm gg af tmr tmrw tmw nvm obv ofc srsly sry bout ain't y'all yall mins hrs info pic pics vid vids app apps convo fave fav abt wtf wth omfg istg icymi tldr iirc afaik ily ilysm bruh bro sis fam lil ppl msg txt u r k babe bae boo hun hon wat wats mayb fren hee heh amp nite luv cya".split())

def commit_decisions(dump, lmjson):
    """what the current-word autocorrect commits today (current weights, texting words kept)"""
    import tune2
    W2 = json.load(open(os.path.join(OUT, "best_weights.json")))
    d = tune2.build(dump, lmjson); best, corr, T = tune2.decide(d, W2)
    out = {}
    for ci, r in enumerate(d.rows):
        w = d.words[ci][best[ci]] if corr[ci] and r["typed"].lower() not in CASUAL else r["typed"]
        out[r["id"]] = w
    return out

def load(cases_path, lm_path, commits=None):
    cases = json.load(open(cases_path)); lines = open(lm_path).read().split("\n")
    if commits:
        moved = missing = 0
        for c in cases:
            w = commits.get(c["id"])
            if w is None or c.get("conf"): continue
            if any(p[0].lower() == w.lower() for p in c["pool"]):
                moved += w.lower() != c["committed"].lower(); c["committed"] = w
            else: missing += 1
        print(cases_path, "commit decisions updated", moved, "not scorable", missing)
    k = 0
    for c in cases:
        if c.get("conf"):  # no decoder scores for these: same as the app, which uses a neutral score
            for p in c["pool"]: p[1] = 300000
        alts = {a.lower() for w in (c["typed"], c["committed"]) for a in ALT.get(w.lower(), [])}
        for p in c["pool"]:  # confusable alternatives are flagged, as in the app
            if p[0].lower() in alts and len(p) == 3: p.append(1)
        c["lm"] = []
        for r in range(len(c["rest"])):
            c["lm"].append([float(x) for x in lines[k].split("\t")]); k += 1
    return cases

W = {"native": 0.4, "edit": 1.8, "wl": 6.0, "wa": 0.5, "wap": 3.0}
def base(c):
    typed = c["typed"]; bn = c["pool"][0][1]; out = []
    for i, p in enumerate(c["pool"]):
        w, s = p[0], p[1]; confusable = len(p) > 3
        if i == 0: t = 0.0 if c["known"] else -4.0 * W["native"]
        else:
            rel = max(-8.0, min(0.0, math.log(max(s, 1) / bn)))
            e = tune.edit_cost(typed, w)
            if confusable: e = min(e, 0.3)
            t = W["native"] * rel - W["edit"] * e + W["wa"] * max(-2.0, min(2.0, math.log(max(s, 1) / 3e5)))
            if not c["known"] and "'" in w and w.replace("'", "").lower() == typed.lower(): t += W["wap"]
            if p[2]: t += W["wl"]
        out.append(t)
    return out

def simulate(cases, wlm, margin, n, revert_extra=0.0):
    res = {}
    for c in cases:
        if c["typed"].lower() in CASUAL or c["committed"].lower() in CASUAL:
            k = c["kind"]; d = res.setdefault(k, [0, 0, 0, 0]); ok = c["committed"].lower() == c["intended"].lower()
            d[0] += 1; d[1] += ok; d[2] += ok; continue
        b = base(c); cur = next(i for i, p in enumerate(c["pool"]) if p[0].lower() == c["committed"].lower())
        start = cur
        for r in range(min(n, len(c["lm"]))):
            lm = c["lm"][r]; mx = max(lm)
            T = [b[i] + wlm * (lm[i] - mx) for i in range(len(b))]
            best = max(range(len(T)), key=lambda i: T[i])
            # same bar as the autocorrect when the word is still as typed (stricter for words not in the dictionary),
            # plus [margin]; between two corrections only [revert_extra]
            need = ((2.5 + margin) if c["known"] else (4.0 + UNK_OFFSET)) if cur == 0 else revert_extra
            if best != cur and T[best] - T[cur] >= need: cur = best; break
        norm = lambda s: s.lower()
        before_ok = norm(c["pool"][start][0]) == norm(c["intended"]); after_ok = norm(c["pool"][cur][0]) == norm(c["intended"])
        k = c["kind"]; d = res.setdefault(k, [0, 0, 0, 0])  # n, ok before, ok after, broken (ok -> not ok)
        d[0] += 1; d[1] += before_ok; d[2] += after_ok; d[3] += before_ok and not after_ok
    return res

def fmt(res):
    return " | ".join(f"{k} {v[1]*100/v[0]:.1f}->{v[2]*100/v[0]:.1f}% (broke {v[3]*100/v[0]:.2f}%)" for k, v in sorted(res.items()))

def utility(res):
    u = 0.0
    for k, (n, b, a, br) in res.items():
        gain = (a - b) * 100 / n
        u += gain - 6.0 * br * 100 / n if k in ("clean", "confclean", "slang") else gain - 2.0 * br * 100 / n
    return u

if __name__ == "__main__":
    if sys.argv[1] == "queries": queries(sys.argv[2], sys.argv[3], sys.argv[4], sys.argv[5], int(sys.argv[6]), int(sys.argv[7]))
    else:
        O = OUT + "/"
        dumps = {"train_big": ("v1_train", "lm135_train.json"), "test_big": ("v1_test", "lm135_test.json"),
                 "train_sms": ("sms0", "lm_135_sms0.json"), "test_sms": ("sms1", "lm_135_sms1.json")}
        cases = []
        for name in sys.argv[2].split(","):
            dd, lj = dumps[name]
            cases += load(O + "rev/" + name + ".json", O + "rev/" + name + ".lm.tsv", commit_decisions(O + dd + "/dump.jsonl", O + lj))
        for n in (1, 3, 5):
            print("N", n, "nothing:", fmt(simulate(cases, 0, 1e9, n)))
        best = []
        for wlm in (0.5, 0.75, 1.0, 1.5):
            for m in (-2.5, -2.0, -1.5, -1.0, -0.5, 0.0):
                for m2 in (0.5, 1.5):
                    res = simulate(cases, wlm, m, 3, m2)
                    best.append((utility(res), wlm, m, m2, fmt(res)))
        for u, wlm, m, m2, f in sorted(best, reverse=True)[:12]:
            print(f"wlm {wlm} offset {m} between {m2} u {u:.1f}  {f}")
