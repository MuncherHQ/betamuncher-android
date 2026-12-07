"""Tiny UI driver: ui.py tap <text|desc substring> [index] | ui.py dump | ui.py shot <file>."""
import os, re, subprocess, sys, time

ADB = os.path.join(os.environ["LOCALAPPDATA"], "Android", "Sdk", "platform-tools", "adb.exe")


def adb(*a, **kw):
    return subprocess.run([ADB, *a], capture_output=True, **kw)


def nodes():
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    xml = adb("exec-out", "cat", "/sdcard/ui.xml").stdout.decode("utf-8", "replace")
    out = []
    for m in re.finditer(r"<node [^>]*>", xml):
        n = m.group(0)
        g = lambda k: (re.search(k + r'="([^"]*)"', n) or [None, ""])[1]
        b = re.findall(r"\d+", g("bounds"))
        out.append((g("text"), g("content-desc"), g("resource-id"), g("clickable"), [int(x) for x in b]))
    return out


cmd = sys.argv[1]
if cmd == "dump":
    for t, d, r, c, b in nodes():
        if t or d:
            print(repr(t), repr(d), c, b)
elif cmd == "tap":
    needle, idx = sys.argv[2], int(sys.argv[3]) if len(sys.argv) > 3 else 0
    hits = [n for n in nodes() if needle.lower() in (n[0] + " " + n[1]).lower()]
    if len(hits) <= idx:
        sys.exit(f"not found: {needle}")
    b = hits[idx][4]
    adb("shell", "input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2))
    time.sleep(1.5)
    print("tapped", needle, b)
elif cmd == "shot":
    with open(sys.argv[2], "wb") as f:
        f.write(adb("exec-out", "screencap", "-p").stdout)
    print("saved", sys.argv[2])
