#!/usr/bin/env python3
"""Replays recorded human swipes on the real keyboard (emulator) and reads the text back.
usage: swipe_e2e.py swipes.jsonl [sentences]   (a file of https://huggingface.co/datasets/futo-org/swipe.futo.org, MIT)
Only sentences with every word recorded are used. Same screen and app as e2e.py.
"""
import collections, json, os, re, socket, sys, time
from e2e import sh, field, clear, open_app

GAP = float(os.environ.get("SWIPE_GAP", "0.4"))  # seconds between two swipes
TOP, BOTTOM = 1690 - 80.5, 2012 + 80.5  # of the letter rows


def sentences(path):
    groups = collections.OrderedDict()
    for l in open(path, errors="ignore"):
        try:
            d = json.loads(l)
        except ValueError:
            continue
        groups.setdefault((d["session"], d["sentence"]), {})[d["word_idx"]] = d
    for (_, s), words in groups.items():
        w = s.split()
        if 4 <= len(w) <= 9 and all(i in words for i in range(len(w))) and re.fullmatch(r"[A-Za-z' ]+[.]?", s):
            yield s.rstrip("."), [words[i] for i in range(len(w))]


class Console:
    """the emulator's console: touches arrive at the speed they are sent, unlike with `input motionevent`"""
    def __init__(self, port=5554):
        self.s = socket.create_connection(("localhost", port), 5)
        self.f = self.s.makefile("rw")
        self.ok()
        self.send("auth " + open(os.path.expanduser("~/.emulator_console_auth_token")).read().strip())

    def ok(self):
        for l in self.f:
            if l.startswith("OK"):
                return
            if l.startswith("KO"):
                raise RuntimeError(l)

    def send(self, c):
        self.f.write(c + "\n")
        self.f.flush()
        self.ok()


console = None


def swipe(d):
    global console
    console = console or Console()
    pts = d["data"]
    start = time.time()
    for p in pts + [None]:
        q = p or pts[-1]
        wait = (q["t"] - pts[0]["t"]) / 1000 - (time.time() - start)
        if wait > 0:
            time.sleep(wait)
        console.send("event mouse %d %d 0 %d" % (round(q["x"] * 1080), round(TOP + q["y"] * (BOTTOM - TOP)), 1 if p else 0))


def main():
    limit = int(sys.argv[2]) if len(sys.argv) > 2 else 5
    norm = lambda t: re.sub(r"[^a-z' ]", "", (t or "").lower()).split()
    good = total = 0
    open_app()
    for n, (s, words) in enumerate(sentences(sys.argv[1])):
        if n >= limit:
            break
        clear()
        for d in words:
            swipe(d)
            time.sleep(GAP)
        time.sleep(1.5)
        got, want = norm(field()), norm(s)
        good += sum(a == b for a, b in zip(got, want))
        total += len(want)
        print(f"{'ok  ' if got == want else 'BAD '} {s!r} -> {field()!r}", flush=True)
    print(f"{good} of {total} words right")


if __name__ == "__main__":
    main()
