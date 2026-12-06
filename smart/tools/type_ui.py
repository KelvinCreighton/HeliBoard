#!/usr/bin/env python3
"""Type text on the emulator's real on-screen QWERTY keyboard by tapping keys. usage: type_ui.py "text"  (lowercase letters, space, backspace as '<')"""
import os, subprocess, sys, time
ADB = os.path.join(os.environ.get("ANDROID_HOME", ""), "platform-tools", "adb") if os.environ.get("ANDROID_HOME") else "adb"
S = 1.2  # screenshot (900 wide) -> device pixels
rows = [("qwertyuiop", 45, 1410), ("asdfghjkl", 90, 1545), ("zxcvbnm", 180, 1678)]
POS = {}
for letters, x0, y in rows:
    for i, c in enumerate(letters):
        POS[c] = (int((x0 + 90 * i) * S), int(y * S))
POS[" "] = (int(450 * S), int(1810 * S)); POS["<"] = (int(832 * S), int(1678 * S)); POS["."] = (int(720 * S), int(1810 * S)); POS[","] = (int(180 * S), int(1810 * S))
def tap(c):
    x, y = POS[c]
    subprocess.run([ADB, "shell", f"input tap {x} {y}"], check=True)
if __name__ == "__main__":
    for c in sys.argv[1]:
        tap(c); time.sleep(0.12 if c != " " else 0.5)
