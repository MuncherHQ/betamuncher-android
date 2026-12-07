"""Build icon-only stub APKs for the demo apps, so the emulator has their real icons.

Usage: make_stubs.py <out-dir>   (needs JAVA_HOME, the Android SDK build-tools 36.0.0 and
platforms;android-37.0, and Pillow). Keep APPS in step with core/src/debug/.../DemoMode.kt.
"""
import os, subprocess, shutil, sys
from PIL import Image

SDK = os.path.join(os.environ["LOCALAPPDATA"], "Android", "Sdk")
BT = os.path.join(SDK, "build-tools", "36.0.0")
ANDROID_JAR = os.path.join(SDK, "platforms", "android-37.0", "android.jar")
OUT = sys.argv[1]
KEYSTORE = os.path.join(os.environ["USERPROFILE"], ".android", "debug.keystore")

APPS = [
    ("com.spotify.music", "Spotify"), ("com.whatsapp", "WhatsApp"), ("com.instagram.android", "Instagram"),
    ("org.mozilla.firefox", "Firefox"), ("com.Slack", "Slack"), ("com.netflix.mediaclient", "Netflix"),
    ("org.telegram.messenger", "Telegram"), ("com.duolingo", "Duolingo"), ("com.reddit.frontpage", "Reddit"),
    ("com.snapchat.android", "Snapchat"), ("com.pinterest", "Pinterest"),
]
# Icons fetched by fetch_icons.py into <OUT>/../icons/<package>.png
ICONS = os.path.join(os.path.dirname(os.path.abspath(OUT)), "icons")

def make_icon(path, pkg):
    Image.open(os.path.join(ICONS, pkg + ".png")).convert("RGBA").save(path)


def run(*args):
    subprocess.run(list(args), check=True)


def ensure_keystore():
    if os.path.exists(KEYSTORE):
        return
    os.makedirs(os.path.dirname(KEYSTORE), exist_ok=True)
    keytool = os.path.join(os.environ["JAVA_HOME"], "bin", "keytool.exe")
    run(keytool, "-genkeypair", "-keystore", KEYSTORE, "-storepass", "android", "-keypass", "android",
        "-alias", "androiddebugkey", "-keyalg", "RSA", "-validity", "10000", "-dname", "CN=Android Debug,O=Android,C=US")


ensure_keystore()
for pkg, label in APPS:
    work = os.path.join(OUT, pkg)
    shutil.rmtree(work, ignore_errors=True)
    res = os.path.join(work, "res", "mipmap-xxxhdpi")
    os.makedirs(res)
    make_icon(os.path.join(res, "ic_launcher.png"), pkg)
    os.makedirs(os.path.join(work, "res", "values"))
    with open(os.path.join(work, "res", "values", "strings.xml"), "w", encoding="utf-8") as f:
        f.write(f'<resources><string name="app_name">{label}</string></resources>')
    with open(os.path.join(work, "AndroidManifest.xml"), "w", encoding="utf-8") as f:
        f.write(f'''<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{pkg}"
    android:versionCode="1" android:versionName="1.0">
  <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="36"/>
  <application android:label="@string/app_name" android:icon="@mipmap/ic_launcher" android:hasCode="false"/>
</manifest>''')
    flat = os.path.join(work, "flat.zip")
    run(os.path.join(BT, "aapt2.exe"), "compile", "--dir", os.path.join(work, "res"), "-o", flat)
    unsigned = os.path.join(work, "unsigned.apk")
    run(os.path.join(BT, "aapt2.exe"), "link", "-o", unsigned, "-I", ANDROID_JAR,
        "--manifest", os.path.join(work, "AndroidManifest.xml"), flat)
    aligned = os.path.join(work, "aligned.apk")
    run(os.path.join(BT, "zipalign.exe"), "-f", "4", unsigned, aligned)
    run(os.path.join(BT, "apksigner.bat"), "sign", "--ks", KEYSTORE, "--ks-pass", "pass:android",
        "--out", os.path.join(OUT, pkg + ".apk"), aligned)
    print("built", pkg)
