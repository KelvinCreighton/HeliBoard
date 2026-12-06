#!/usr/bin/env python3
"""Score every dumped case's candidate pool with a GGUF model via the C++ scorer (lm_eval).

usage: lm_dump.py dump.jsonl model.gguf out.json [threads]
The pool mirrors SmartCorrector.evaluate: typed word first, then native candidates (deduped), max 10.
"""
import json
import os
import subprocess
import sys
import time


def pool(row):
    raw = row.get("raw")
    if not raw:
        return None
    typed = row["typed"]
    words = [typed]
    for c in raw["cands"]:
        w = c[0]
        if w.lower() != typed.lower() and w not in words:
            words.append(w)
    return words[:10]


def main(dump, model, out, threads="4"):
    rows = [json.loads(l) for l in open(dump)]
    lines, ids = [], []
    for r in rows:
        p = pool(r)
        if p is None:
            continue
        prefix = r.get("wide", "").replace("<s>", "").strip()
        lines.append("\t".join([prefix] + p))
        ids.append(r["id"])
    t0 = time.time()
    res = subprocess.run([os.environ.get("LM_EVAL", os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "build-host", "lm_eval")), model, threads], input="\n".join(lines) + "\n", capture_output=True, text=True)
    print(res.stderr.strip(), f"wall={time.time()-t0:.1f}s", file=sys.stderr)
    scores = {}
    for i, l in zip(ids, res.stdout.split("\n")):
        scores[i] = [float(x) for x in l.split("\t")] if l else []
    json.dump(scores, open(out, "w"))


if __name__ == "__main__":
    main(*sys.argv[1:])
