"""Compose store phone screenshots: headline, value chips and a framed device capture.

Usage: compose.py <raw-dir> <out-dir>. <raw-dir> holds 1080x2400 captures named after FRAMES
(home, grid, settings, wishlist, history, privacy). Renders 1080x1920 PNGs with headless Edge.
"""
import base64, os, subprocess, sys

RAW = os.path.abspath(sys.argv[1])
OUT = os.path.abspath(sys.argv[2])
EDGE = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"

FRAMES = [
    ("home", "Find <em>open betas</em><br>for the apps you use",
     "Scans your phone and shows which apps are testing new versions"),
    ("grid", "Join in <em>one tap</em>,<br>or enroll in all at once",
     "Open, enrolled or full: every beta's status at a glance"),
    ("settings", "Never miss<br>a <em>free slot</em>",
     "Get an alert when a full beta opens up, or auto-join"),
    ("wishlist", "Watch betas for apps<br>you <em>don't have yet</em>",
     "Add any app by package name or a pasted Play link"),
    ("history", "Every beta you join,<br><em>on the record</em>",
     "Manual and automatic enrollments, in one history"),
    ("privacy", "<em>Private</em> by default",
     "Your Google session stays encrypted on your phone. Nothing is shared unless you opt in."),
]

CHIPS = ["100% free", "No ads", "Nothing locked", "Open source"]

CSS = """
@import url('https://fonts.googleapis.com/css2?family=Inter:wght@500;700;800&display=swap');
* { margin: 0; padding: 0; box-sizing: border-box; }
html, body { width: 1080px; height: 1920px; overflow: hidden; }
body {
  font-family: 'Inter', 'Segoe UI', sans-serif;
  background: radial-gradient(120% 70% at 50% 0%, #1F4D3A 0%, #0E2A22 45%, #081A15 100%);
  color: #fff; position: relative;
}
.glow { position: absolute; width: 900px; height: 900px; left: 90px; top: 760px;
  background: radial-gradient(circle, rgba(124, 214, 137, .28), rgba(124, 214, 137, 0) 65%); }
header { position: absolute; top: 96px; left: 72px; right: 72px; text-align: center; }
h1 { font-size: 84px; line-height: 1.08; font-weight: 800; letter-spacing: -2px; }
h1 em { font-style: normal; color: #8BE39A; }
p.sub { margin-top: 26px; font-size: 36px; line-height: 1.35; font-weight: 500; color: #CFE8D6; }
.chips { margin-top: 34px; display: flex; gap: 14px; justify-content: center; flex-wrap: wrap; }
.chip { font-size: 27px; font-weight: 700; padding: 11px 24px; border-radius: 999px;
  background: rgba(139, 227, 154, .14); border: 2px solid rgba(139, 227, 154, .55); color: #E7F8EA; }
.device { position: absolute; left: 50%; transform: translateX(-50%); top: 640px;
  width: 760px; padding: 18px; border-radius: 86px; background: #0B0F0E;
  box-shadow: 0 40px 120px rgba(0,0,0,.55), 0 0 0 3px #2B3A35 inset; }
.device img { display: block; width: 724px; border-radius: 70px; }
"""


PRIVACY_CHIPS = ["Encrypted on device", "Opt-in sharing", "Open source"]


def page(raw, title, sub):
    with open(os.path.join(RAW, raw + ".png"), "rb") as f:
        img = base64.b64encode(f.read()).decode()
    chips = "".join(f'<span class="chip">{c}</span>' for c in (PRIVACY_CHIPS if raw == "privacy" else CHIPS))
    return f"""<!doctype html><html><head><meta charset="utf-8"><style>{CSS}</style></head>
<body><div class="glow"></div>
<header><h1>{title}</h1><p class="sub">{sub}</p><div class="chips">{chips}</div></header>
<div class="device"><img src="data:image/png;base64,{img}"></div>
</body></html>"""


os.makedirs(OUT, exist_ok=True)
for i, (raw, title, sub) in enumerate(FRAMES, 1):
    html = os.path.join(OUT, f"frame{i}.html")  # kept: see below
    with open(html, "w", encoding="utf-8") as f:
        f.write(page(raw, title, sub))
    png = os.path.join(OUT, f"{i}.png")
    subprocess.run([EDGE, "--headless=new", "--disable-gpu", "--hide-scrollbars",
                    "--force-device-scale-factor=1", "--window-size=1080,1920",
                    "--virtual-time-budget=4000", f"--screenshot={png}", "file:///" + html.replace("\\", "/")],
                   check=True, capture_output=True)
    # Edge can return before it has written the PNG, so the HTML is left in place for it.
    print("rendered", png)
