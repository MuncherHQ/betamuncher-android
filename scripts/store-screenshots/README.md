# Store screenshots

Reproduces `fastlane/metadata/android/en-US/images/phoneScreenshots/` from a debug build in
**demo mode** (`core/src/debug/.../DemoMode.kt`), on an emulator. Nothing here touches a Google
account or the BetaMuncher backend: demo mode serves fixed statuses and never uploads.

Windows, JDK 21, Android SDK, Python 3 with Pillow, and Microsoft Edge (for rendering).

1. **Emulator.** Use `system-images;android-35;google_apis;x86_64` on a Pixel 8 profile. The
   API 36.1 image aborts SurfaceFlinger on any screen readback (`hasReadColorBufferDma`), so
   `screencap` crashes it.
2. **Icons and stub apps.** `python fetch_icons.py work/icons`, then
   `python make_stubs.py work/stubs`. Install every stub except the wishlist ones (Snapchat,
   Pinterest), which must stay uninstalled.
3. **App.** `./gradlew assemblePlayDebug`, install, `pm clear`, grant `POST_NOTIFICATIONS`. Put
   the status bar in demo mode (12:00, full battery and signal, no notifications) with
   `settings put global sysui_demo_allowed 1` and the `com.android.systemui.demo` broadcasts.
4. **Capture** with `ui.py` (`dump`, `tap <text>`, `shot <file>`) into `work/raw/`:
   - `privacy`: the first-run setup page, untouched
   - Tap **Continue with Google**, force-stop and reopen the app (setup goes straight to
     Google the first time), then tap the lock five times to enter demo mode
   - `settings`: turn on auto-enroll and leave "Join and leave in browser" off
   - `home`, then `grid` (the grid toggle in the top bar), before anything is enrolled
   - **Enroll all**, then `history` (Settings → Enrollment history)
   - `wishlist`: add `com.pinterest` and `com.snapchat.android`
5. **Compose.** `python compose.py work/raw work/final` and copy `work/final/*.png` into
   `phoneScreenshots/`.

The demo uses real third-party app names and icons, and attributes demo beta statuses to them.
Store review can treat third-party marks in listing assets as an intellectual-property issue. If
a store objects, replace the `DemoMode` app list and `make_stubs.py` with fictional apps and rerun
this pipeline; nothing else changes.
