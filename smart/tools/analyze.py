#!/usr/bin/env python3
"""Summarise dump.jsonl: per case kind, how often autocorrect fixed / broke / missed. Baseline vs smart."""
import json
import sys
from collections import defaultdict


def norm(s):
    return None if s is None else s.lower().replace("’", "'")


def classify(row, auto):
    typed, intended, kind = row["typed"], row["intended"], row["kind"]
    a = norm(auto)
    if typed == intended:  # control: should be left alone
        return "harmed" if a is not None and a != norm(typed) else "ok"
    if a is None or a == norm(typed):
        return "missed"
    return "fixed" if a == norm(intended) else "wrong"


def main(path):
    rows = [json.loads(l) for l in open(path)]
    groups = defaultdict(list)
    for r in rows:
        k = r["kind"]
        groups["typo" if k.startswith("typo") else k].append(r)
    groups["ALL typos"] = [r for r in rows if r["typed"] != r["intended"]]
    groups["ALL controls"] = [r for r in rows if r["typed"] == r["intended"]]
    print(f"{'group':<14}{'n':>5} | {'--- original HeliBoard ---':<34}| --- smart layer ---")
    for g, rs in groups.items():
        line = f"{g:<14}{len(rs):>5} | "
        for mode in ("base_auto", "smart_auto"):
            c = defaultdict(int)
            for r in rs:
                c[classify(r, r[mode])] += 1
            n = max(len(rs), 1)
            if g in ("clean", "realclean", "ALL controls"):
                line += f"harmed {100*c['harmed']/n:5.1f}%".ljust(34) + "| "
            else:
                line += f"fixed {100*c['fixed']/n:5.1f}% wrong {100*c['wrong']/n:4.1f}% missed {100*c['missed']/n:5.1f}%".ljust(34) + "| "
        print(line.rstrip("| "))
    # top-1 suggestion (strip order) quality for typos, ignoring autocorrect decision
    ty = groups["ALL typos"]
    for mode in ("base_top", "smart_top"):
        ok = sum(1 for r in ty if norm(r[mode]) == norm(r["intended"]))
        print(f"top suggestion == intended ({mode}): {100*ok/len(ty):.1f}%")


if __name__ == "__main__":
    main(sys.argv[1])
