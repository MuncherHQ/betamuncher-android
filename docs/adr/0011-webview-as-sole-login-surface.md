# ADR-0011: WebView is the only login surface

**Status:** Accepted — supersedes [ADR-0003](0003-custom-tabs-primary-webview-fallback-login.md)

> **Amended 2026-10-26:** The WebView wipes its cookies the moment it hands the session over, and
> `LoginViewModel` holds the session in memory until the encrypted write is confirmed. The
> version catalog no longer declares `androidx.browser`. The decision is unchanged.

## Context

[ADR-0003](0003-custom-tabs-primary-webview-fallback-login.md) chose Chrome Custom Tabs as the
primary sign-in surface with an in-app WebView as fallback. The reasoning was sound on its face:
a Custom Tab is a real browser, supports passkeys and 2FA, shows a URL bar, and — unlike a WebView
the app controls — cannot be read by the app. It is the surface a user should prefer for typing a
Google password.

Writing that ADR exposed the flaw. The app obtains its session by reading
`android.webkit.CookieManager`, which is the **WebView's** cookie jar, private to this process. A
Custom Tab runs inside the browser's own process and writes to the browser's jar. **No Android API
bridges the two**, by design — that isolation is precisely what makes a Custom Tab safe.

So `checkCustomTabLogin()` polled a jar the Custom Tab never wrote to. It could not succeed. The
observable behavior was:

1. User taps "Continue" and is sent to Chrome.
2. User signs in to Google — real credentials, real 2FA.
3. User returns; the resume check finds nothing and the screen sits there.
4. User eventually taps "Use in-app browser instead" and **signs in a second time**.

Step 2 was pure waste, and worse than waste: it trained users to expect a working flow, then
dead-ended them. The "fallback" was the only path that ever produced a session.

Options considered:

- **Keep Custom Tabs, auto-advance to WebView on a failed resume check.** Rejected — it still makes
  the user complete a full Google sign-in for nothing before showing the real one.
- **Extract cookies from the Custom Tab.** Not possible. There is no API, and adding one would
  defeat the isolation that makes Custom Tabs worth using.
- **Move authentication server-side.** Would require BetaMuncher to hold Google credentials or
  tokens for every user — a categorically worse privacy posture than an on-device session, and it
  cannot produce the user's personalized view of a Play beta page
  ([ADR-0002](0002-play-html-scraping-with-user-session.md)).

## Decision

Delete the Custom Tab path. The in-app WebView is the sole sign-in surface.

- `LoginMode` drops `CUSTOM_TAB`; `LoginState` drops `awaitingCustomTabReturn`.
- `startLogin()` no longer probes for a Custom Tabs provider and no longer needs a `Context`.
- `checkCustomTabLogin()` and `useWebViewFallback()` are removed.
- The `androidx.browser` dependency and the four `login_custom_tab_*` string resources are removed,
  and the version catalog no longer declares the library, so reintroducing Custom Tabs takes a
  deliberate catalog change a reviewer can hold against this record.
- The WebView keeps every mitigation it already had: `PlayHttpConstants.USER_AGENT` matching
  OkHttp, file and content access denied, navigation restricted to Google-owned domains, and its
  cookies plus local state cleared the moment it hands the session over, before the view is
  destroyed. Until the encrypted write is confirmed, `LoginViewModel` holds that session in memory
  only — never in `SavedStateHandle`, which would put it on disk unencrypted — so a failed write can
  be retried without a second Google sign-in, and starting over or process death drops it.

## Consequences

- Sign-in is one step instead of two, and it works. This is a straight UX improvement despite
  being a feature deletion.
- The app is back to asking users to type Google credentials into an app-hosted WebView. That is a
  genuinely weaker posture than a Custom Tab and is **accepted knowingly**, because the alternative
  was not a Custom Tab that works — it was a Custom Tab that does nothing. The mitigations above,
  and the fact that all of this code is open source and auditable
  ([ADR-0001](0001-open-core-module-split.md)), are what make it defensible.
- Google may block WebView sign-in ("this browser or app may not be secure") for some accounts or
  flows. There is now no second surface to fall back to. If that becomes common, the fix is a real
  alternative — not a reinstated Custom Tab, which cannot help.
- Passkey-only accounts may be unable to sign in via WebView.

## Lesson

The Custom Tab path shipped and looked reasonable in review because each piece was individually
correct — the provider probe, the lifecycle observer, the cookie helper. The defect was in the
*seam* between two components, and it only became visible when someone had to write down, in prose,
why the mechanism worked. It didn't. Treat "I can't state why this works end to end" as a finding,
not a documentation gap.

## Enforced by

- [core/.../ui/screen/login/LoginViewModel.kt](../../core/src/main/java/com/betamuncher/app/ui/screen/login/LoginViewModel.kt)
- [core/.../ui/screen/login/LoginScreen.kt](../../core/src/main/java/com/betamuncher/app/ui/screen/login/LoginScreen.kt) — the WebView, its wipe and teardown
- [core/.../ui/screen/login/LoginUrlPolicy.kt](../../core/src/main/java/com/betamuncher/app/ui/screen/login/LoginUrlPolicy.kt) — the Google-owned origin allowlist
- [core/build.gradle.kts](../../core/build.gradle.kts), [gradle/libs.versions.toml](../../gradle/libs.versions.toml) — no `androidx.browser`
- `core/src/test/.../LoginViewModelTest.kt`, `LoginOriginAllowlistTest.kt`
