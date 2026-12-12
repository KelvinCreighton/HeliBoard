#!/usr/bin/env python3
"""End-to-end checks of the smart autocorrect on an emulator (or phone) with HeliBoard Smart as the keyboard.
Types each case by tapping the keys of the on-screen keyboard, then reads the text field back.
usage: e2e.py [cases.tsv]   (default smart/tests/e2e_cases.tsv; columns: typed <TAB> expected <TAB> note)
In "typed": '<' is backspace, '~' waits 3 s, '\\n' is Enter. Letters, space . , < ~ and Enter; a capital letter is
typed with shift (so don't write one where the keyboard turns on shift by itself: "sEE YOU" for "SEE YOU").
Key positions are for a 1080x2400 screen at density 420 (the "t" emulator); set E2E_KEYS to override as JSON.
Uses the Messages app's text box (any app with one EditText works: E2E_APP=package/activity).
"""
import json, os, re, subprocess, sys, time

ADB = os.path.join(os.environ.get("ANDROID_HOME", "/root/android-sdk"), "platform-tools", "adb")
POS = {}
for row, y, x0 in (("qwertyuiop", 1690, 54), ("asdfghjkl", 1850, 108), ("zxcvbnm", 2012, 216)):
    for i, c in enumerate(row):
        POS[c] = (x0 + i * 108, y)
POS.update({" ": (594, 2175), "<": (998, 2012), ".": (862, 2175), ",": (216, 2175), "\n": (1010, 2175), "^": (54, 2012)})
# seconds between key taps; a slow emulator (no AVX2 on the host) needs more for the language model to keep up
KEY_DELAY = float(os.environ.get("E2E_KEY_DELAY", "0.15"))
if os.environ.get("E2E_KEYS"):
    POS.update({k: tuple(v) for k, v in json.loads(os.environ["E2E_KEYS"]).items()})


def sh(*a):
    return subprocess.run([ADB, "shell", *a], capture_output=True, text=True).stdout


def field():
    sh("uiautomator", "dump", "/sdcard/u.xml")
    x = sh("cat", "/sdcard/u.xml")
    for n in re.finditer(r"<node [^>]*>", x):
        if "EditText" in n.group(0):
            t = re.search(r'text="([^"]*)"', n.group(0)).group(1)
            return (t.replace("&quot;", '"').replace("&apos;", "'").replace("&amp;", "&")
                    .replace("&#10;", "\n").replace("&lt;", "<").replace("&gt;", ">"))
    return None


def clear():
    # select all + delete through key events (the keyboard is not involved)
    sh("input", "keycombination", "113", "29")  # ctrl+a
    sh("input", "keyevent", "67")
    time.sleep(0.5)


def open_app():
    sh("am", "force-stop", "com.google.android.apps.messaging")
    sh("am", "start", "-a", "android.intent.action.SENDTO", "-d", "sms:5554")
    time.sleep(8)
    sh("input", "tap", "500", "2188")
    time.sleep(4)


def type_text(s):
    for c in s:
        if c == "~":
            time.sleep(3)
            continue
        if c.isupper():
            sh("input", "tap", *map(str, POS["^"]))
            time.sleep(0.15)
            c = c.lower()
        x, y = POS[c]
        sh("input", "tap", str(x), str(y))
        time.sleep(KEY_DELAY)
        if c in " .,\n":
            time.sleep(1.5)  # the language model on an emulator takes a moment
    time.sleep(3)


def main():
    path = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(__file__), "..", "tests", "e2e_cases.tsv")
    cases = [l.rstrip("\n").split("\t") for l in open(path) if l.strip() and not l.startswith("#")]
    open_app()
    bad = 0
    for c in cases:
        typed, want = c[0].replace("\\n", "\n"), c[1].replace("\\n", "\n")
        clear()
        type_text(typed)
        got = field()
        ok = got is not None and got.rstrip(" ") == want.rstrip(" ")
        bad += not ok
        print(("ok   " if ok else "BAD  ") + repr(typed) + ("" if ok else f"\n     want {want!r}\n     got  {got!r}"), flush=True)
    print(f"{len(cases) - bad} of {len(cases)} as expected")


if __name__ == "__main__":
    main()
