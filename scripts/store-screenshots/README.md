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
   - `privacy`: the first-run dialog, untouched
   - Tap **Continue**, then tap the lock five times to enter demo mode
   - `settings`: turn on in-app enrollment and auto-enroll
   - `home`, then `grid` (the grid toggle in the top bar), before anything is enrolled
   - **Enroll all**, then `history` (Settings → Enrollment history)
   - `wishlist`: add `com.pinterest` and `com.snapchat.android`
5. **Compose.** `python compose.py work/raw work/final` and copy `work/final/*.png` into
   `phoneScreenshots/`.

The demo uses real third-party app names and icons. Before uploading, read the trademark note
in [`docs/release/play-console.md`](../../docs/release/play-console.md).
