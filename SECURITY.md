# Security Policy

## Reporting a Vulnerability

If you discover a security vulnerability in BetaMuncher, please report it responsibly.

**Do not open a public GitHub issue for security vulnerabilities.**

Instead, please email: **security@betamuncher.com**

Include the following in your report:

- Description of the vulnerability
- Steps to reproduce
- Potential impact
- Suggested fix (if any)

## Response Timeline

- **Acknowledgment**: Within 48 hours of your report
- **Assessment**: Within 7 days we will assess the severity
- **Fix**: Critical vulnerabilities will be addressed as soon as possible
- **Disclosure**: We will coordinate disclosure timing with you

## Scope

This security policy covers:

- The BetaMuncher Android app (this repository)
- The BetaMuncher website and API (betamuncher.com)
- Data handling and privacy practices
- Crash reporting data sent to Sentry (`play` builds only; opt-in, default off)
- Product analytics data sent to PostHog (`play` builds only; opt-in, default off)
- Crowdsource beta status uploads to betamuncher.com (opt-in, default off)

## Sign-In Surface

The in-app **WebView is the only credential-entry surface in the app**. This is the most
security-sensitive decision in the codebase, so the reasoning and the mitigations are stated in full.
Design rationale lives in [ADR-0011](docs/adr/0011-webview-as-sole-login-surface.md) and
[ADR-0013](docs/adr/0013-login-lands-off-the-beta-surface.md).

**Why not a Chrome Custom Tab.** A Custom Tab would be the stronger posture — the app cannot read
what the user types into it. That isolation is also why it cannot work here: a Custom Tab writes
cookies to the *browser's* cookie jar, and `PlayCookieHelper` can only read
`android.webkit.CookieManager`, the app's own WebView jar. No Android API bridges the two. A Custom
Tab login path shipped once and could never complete a sign-in; it was removed rather than left as a
dead step that trained users to authenticate twice. **Do not reintroduce it.**

**Why not OAuth or `ServiceLogin`.** Google refuses its OAuth authorization endpoint and
`ServiceLogin` inside embedded WebViews (`disallowed_useragent`, enforced from 2021-09-30 and
tightened 2023-07-24). Sign-in starts at `accounts.google.com/EmbeddedSetup`, the interactive
surface Android's own device provisioning uses, which is not an OAuth endpoint.

**The landing page must never be a Play beta page.** It was `/apps/testing/com.google.android.gms`
once. That page renders a live "become a tester" button, so a user who only wanted to sign in could
enrol Google Play Services into a beta with one tap.

Mitigations on the WebView itself:

- **Two independent origin gates.** `shouldOverrideUrlLoading` filters navigations, and
  `onPageStarted` re-checks every main-frame load. Both are required: `shouldOverrideUrlLoading` is
  documented as not firing for POST navigations, so it cannot be the only gate. A rejected origin is
  stopped, parked on `about:blank`, and surfaced as an error rather than silently rendering a
  credential prompt.
- **Allowlist is https-only and Google-owned**, matched as `host == domain || host.endsWith(".$domain")`.
  The suffix form rejects `accounts.google.com.evil.tld`; userinfo is stripped when parsing hosts, so
  `https://accounts.google.com@evil.tld` is correctly read as `evil.tld`.
- **A fixed, non-dismissible origin bar** sits above the WebView. The view is chromeless and collects
  a Google password, so the user always has somewhere to read the origin they are typing into.
- **File and content access denied** (`allowFileAccess`, `allowContentAccess`, and both
  file-URL variants). None are needed for an https login flow, and `allowFileAccess` defaults to
  **true** on API 26–29.
- **The session is proven, not assumed.** Auth-cookie names alone are not accepted: Google sets
  SID-family cookies for partial and expired sessions, and Play serves sign-in interstitials at HTTP
  200 on the requested URL. Login navigates once to a neutral Play page and requires
  `BetaHtmlParser.isSignInPage()` to be false before saving anything — the same predicate
  `BetaChecker` applies, so login cannot accept a session the app will reject moments later.
- **Cookies are harvested once, then the surface is wiped and destroyed.** WebView cookies, cache,
  history, and form data are cleared the moment the WebView hands the session over, before it is
  written anywhere, and the WebView is destroyed when it leaves the screen.
- **The session reaches disk encrypted or not at all.** Login completes only once the encrypted
  store confirms the write. Until then `LoginViewModel` holds the session in memory only — never in
  `SavedStateHandle`, which would put it on disk unencrypted — so a failed write can be retried
  without a second sign-in, while starting over or process death simply drops it. A store that
  cannot persist fails closed and says so, instead of looping the user back to sign-in.

**Accepted residual risk:** users type Google credentials into an app-hosted WebView. This is weaker
than a system browser and is accepted knowingly, because the alternative is not a working Custom Tab
— it is no sign-in at all. Every line of the flow is open source and auditable, which is the
compensating control. Reports of a bypass of any mitigation above are firmly in scope.

## Backend Certificate Pinning

The Android app pins only the `betamuncher.com` backend client. Do not pin Google Play hosts because Google rotates certificates frequently and pinning them would break login and beta checks.

When rotating backend TLS certificates, update the OkHttp `CertificatePinner` pins in `core/src/main/java/com/betamuncher/app/di/AppModule.kt` before the old certificate chain expires. Keep at least one backup pin for the active issuing chain.

To compute a leaf SPKI pin on Windows with Git for Windows OpenSSL:

```powershell
"Q" | openssl s_client -servername betamuncher.com -connect betamuncher.com:443 2>$null | openssl x509 -pubkey -noout | openssl pkey -pubin -outform DER | openssl dgst -sha256 -binary | openssl base64
```

If OpenSSL is unavailable, use Python with the `cryptography` package:

```powershell
python -c "import base64,hashlib,ssl,socket; from cryptography import x509; from cryptography.hazmat.primitives import serialization; ctx=ssl.create_default_context(); s=ctx.wrap_socket(socket.create_connection(('betamuncher.com',443)), server_hostname='betamuncher.com'); cert=x509.load_der_x509_certificate(s.getpeercert(True)); spki=cert.public_key().public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo); print('sha256/'+base64.b64encode(hashlib.sha256(spki).digest()).decode())"
```

## Secret Scanning

Pushes, pull requests, and a weekly schedule run [gitleaks](https://github.com/gitleaks/gitleaks)
over the full git history (`.github/workflows/gitleaks.yml`, rules in `.gitleaks.toml`). Findings
are reported as SARIF in the Security tab alongside CodeQL, and any finding fails the job.

The scan covers history, not just the current tree, because a credential removed in a later commit
is still readable in the history of a public repository. If a real credential is ever found, treat
it as disclosed: rotate it first, then clean up the history.

The only allowlisted match is `core/src/test/resources/sync-hmac-vector.json`, the cross-repo HMAC
golden vector. Its `signingKey` is fixed test data used to prove the client and backend compute the
same signature — real device signing keys are generated on-device and never enter the repository.

## Crowdsource Sync Signing

Crowdsource uploads use per-device HMAC signing. The Android app generates a 32-byte random signing key on first use, stores it in encrypted device storage, and signs each sync chunk with `X-Device-Id`, `X-Timestamp`, and `X-Signature` headers.

The APK does not contain a shared client signing secret. If the backend returns HTTP 401 because the device key is not registered yet, the app retries that chunk once with `X-Device-Signing-Key` so the server can register the key for that device. The signing key is not logged.

## QUERY_ALL_PACKAGES

BetaMuncher keeps `android.permission.QUERY_ALL_PACKAGES` because scanning installed apps is core app functionality: each installed package name is checked against the corresponding Google Play beta testing page, and app labels are used only for local display and sorting.

The app does not upload the full installed-app inventory. Crowdsource sync uploads only records that carry an actual beta program — status `OPEN`, `ENROLLED`, or `FULL` — and only when the user has completed the privacy consent flow and opted in to crowdsourcing (default off).

Specifically, the upload path is `BetaSyncWorker` → `BetaDao.getVisibleWithBetas()` → `BackendSyncService`, where `getVisibleWithBetas()` is:

```sql
SELECT * FROM beta_status WHERE status IN ('OPEN', 'ENROLLED', 'FULL') AND isHidden = 0
```

Consequently the following never leave the device:

- Apps with no beta program (status `NONE`) — the bulk of a typical install list
- Apps whose beta status could not be determined (status `UNKNOWN`)
- Apps the user has hidden (`isHidden = 1`)
- Anything produced by the debug-only developer demo mode, which is skipped outright

`BetaDao.getAllVisible()` returns the wider set (every non-hidden record, including `NONE`/`UNKNOWN`) and must never be wired into the upload path. Play Store releases must keep the QUERY_ALL_PACKAGES policy declaration aligned with this behavior and explain that the permission is required for installed-app beta program detection.

## Developer Demo Mode

Debug builds expose a demo mode (five taps on the lock icon on the login screen) that serves a fabricated app list and beta statuses so the UI can be exercised without a Google account.

It is confined to debug builds by construction: the real implementation lives in `core/src/debug/java/com/betamuncher/app/util/DemoMode.kt`, and the `release` source set ships an inert stub whose `IS_SUPPORTED` is a compile-time `const false`. A release APK therefore contains neither the demo logic nor the fabricated data.

Demo mode is also in-memory only — it never writes a session value into the encrypted cookie store — and `BetaSyncWorker` skips the crowdsource upload entirely while it is active, so simulated statuses can never reach the public dataset.

## What We Consider In-Scope

- Authentication bypass or session hijacking
- Data leakage (cookie exposure, device ID exposure)
- Improper handling of Google Play session cookies (`CookieStore`, `PlayCookieHelper`, WebView login flow)
- Any bypass of the sign-in surface mitigations above — origin-allowlist escape, rendering a
  credential prompt on a non-Google origin, or reading the WebView session after login completes
- SQL injection or other injection attacks
- Cross-site scripting (XSS) on the website
- Unauthorized access to user data
- Privacy violations in data collection or transmission

## What We Consider Out-of-Scope

- Vulnerabilities in third-party dependencies (report upstream)
- Social engineering attacks
- Denial of service attacks
- Issues in Google Play Store infrastructure

## Recognition

We appreciate responsible disclosure and will credit reporters (with permission) in our release notes.
