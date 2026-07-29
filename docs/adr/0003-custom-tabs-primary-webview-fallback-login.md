# ADR-0003: Custom Tabs as primary login, WebView as fallback

**Status:** Superseded by [ADR-0011](0011-webview-as-sole-login-surface.md)

> The Custom Tab path described here could never complete a login: a Custom Tab writes cookies to
> the browser's jar, which `PlayCookieHelper` cannot read. The flow is retained below as the record
> of what was decided and why it was wrong. **[ADR-0011](0011-webview-as-sole-login-surface.md) is
> current.**

## Context

The app needs a Google Play web session ([ADR-0002](0002-play-html-scraping-with-user-session.md)),
which means driving the user through a Google sign-in in a browser surface. Two surfaces exist:

- **`WebView`** — the app owns the cookie jar, so `CookieManager` yields the session directly.
  But Google actively discourages sign-in in embedded WebViews, and the flow can be blocked
  outright ("this browser or app may not be secure"), especially with 2FA or passkeys.
- **Chrome Custom Tabs** — a real browser with the user's existing Google session, passkey
  support, and a visible URL bar. It is also the surface users can reasonably trust with a
  password, because the app cannot read what is typed into it.

Neither surface works everywhere: Custom Tabs require a provider to be installed, and some devices
(stripped OEM images, work profiles) have none.

## Decision

Attempt Custom Tabs first; keep WebView as an explicit, user-triggered fallback.

- `LoginViewModel.startLogin()` probes `CustomTabsClient.getPackageName(context, null)`. A provider
  puts the flow in `LoginMode.CUSTOM_TAB`; its absence goes straight to `LoginMode.WEB_VIEW`.
- While `awaitingCustomTabReturn`, returning to the app re-checks for a usable session via
  `PlayCookieHelper.collectPlayCookies()` + `hasAuthCookies()`. Login completes only when a
  recognized auth cookie (`SID`, `HSID`, `SSID`, `APISID`, `SAPISID`) is present — not merely
  because the browser closed.
- The Custom Tab screen offers an explicit "use in-app browser instead" action so a stuck user is
  never trapped, rather than silently timing out into WebView.
- The WebView path clears its own cookies and local state before the view is destroyed, and stays
  in composition on error rather than being torn down and rebuilt.
- Demo mode entry (five taps on the lock icon) lives on this screen but never writes a session —
  see [SECURITY.md](../../SECURITY.md#developer-demo-mode).

Cookies are merged across `play.google.com`, `google.com`, and `accounts.google.com`, first
occurrence winning, because the session is split across those hosts.

## Consequences

- The common path keeps credentials out of app-controlled UI, which is the correct posture for an
  app asking for a Google session.
- **Known limitation:** `PlayCookieHelper` reads the *WebView* cookie jar
  (`android.webkit.CookieManager`). A Custom Tab provider that does not share its jar with the
  app's WebView will leave `checkCustomTabLogin()` finding nothing, and the user must take the
  WebView fallback. The explicit fallback button exists precisely so this degrades into an extra
  tap instead of a dead end. Any future work on login success rate should start here.
- Two login code paths must be kept behaviorally equivalent; both must end in
  `SessionRepository.saveSession()` with a cookie header that passes `hasAuthCookies()`.
- The auth-cookie name set is a hardcoded allowlist. If Google renames or retires these cookies,
  login silently stops completing.

## Enforced by

- [core/.../ui/screen/login/LoginViewModel.kt](../../core/src/main/java/com/betamuncher/app/ui/screen/login/LoginViewModel.kt)
- [core/.../ui/screen/login/LoginScreen.kt](../../core/src/main/java/com/betamuncher/app/ui/screen/login/LoginScreen.kt)
- [core/.../data/remote/PlayCookieHelper.kt](../../core/src/main/java/com/betamuncher/app/data/remote/PlayCookieHelper.kt)
