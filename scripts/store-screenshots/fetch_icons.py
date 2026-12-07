"""Download each demo app's icon from its public Play listing: fetch_icons.py <icons-dir>.

Anonymous GETs only; no account or cookie is involved. Keep PACKAGES in step with make_stubs.py.
"""
import io, os, re, sys, urllib.request
from PIL import Image

PACKAGES = [
    "com.spotify.music", "com.whatsapp", "com.instagram.android", "org.mozilla.firefox", "com.Slack",
    "com.netflix.mediaclient", "org.telegram.messenger", "com.duolingo", "com.reddit.frontpage",
    "com.snapchat.android", "com.pinterest",
]
HEADERS = {"User-Agent": "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) "
           "Chrome/140.0.0.0 Safari/537.36", "Accept-Language": "en"}


def get(url):
    return urllib.request.urlopen(urllib.request.Request(url, headers=HEADERS), timeout=20).read()


out = sys.argv[1]
os.makedirs(out, exist_ok=True)
for pkg in PACKAGES:
    html = get(f"https://play.google.com/store/apps/details?id={pkg}&hl=en").decode("utf-8", "replace")
    icon = re.search(r'<meta property="og:image" content="([^"]+)"', html).group(1)
    data = get(re.sub(r"=[^/]*$", "", icon) + "=s432")
    Image.open(io.BytesIO(data)).convert("RGBA").save(os.path.join(out, pkg + ".png"))
    print("ok", pkg)
