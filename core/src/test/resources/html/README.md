# HTML fixtures for `BetaHtmlParserTest` / `BetaCheckerTest`

Load these with `HtmlFixtures.load("<file>.html")` (see
`core/src/test/java/com/betamuncher/app/data/remote/HtmlFixtures.kt`). Do not paste page HTML
inline in a test — put it here so a real captured page can replace a synthetic one without
touching the test.

## Provenance — read this before trusting a green test

**Every file in this directory today is SYNTHETIC. None of it was captured from
play.google.com.** They were generated to have the *shape* of a real Play testing page — a few
tens of KB of minified script, an `AF_initDataCallback(...)` payload whose visible strings are
partially `\uXXXX`-escaped, opaque class names, and only a thin slice of readable markup — but
the wording, ordering and payload structure are guesses, not observations.

What that means in practice:

- A parser change that these fixtures accept may still fail on the real thing.
- These fixtures are **much** smaller than a real page (~27 KB vs ~1 MB) and their filler is
  regular rather than genuinely minified app code.
- **Real captured pages are still needed** for OPEN / ENROLLED / FULL / ineligible / no-programme
  and, most importantly, for a genuine `accounts.google.com` interstitial.

## Adding a real capture

1. Sign in on a device, `curl` (or save from devtools) the page for a known package.
2. **Scrub it**: remove `SID`/`SAPISID`/`SSID`/`HSID`/`APISID` values, `X-Goog-*` headers, the
   account e-mail, profile photo URLs, `oauth`/`gaia` ids, and any `at=`/`csrf` token.
3. Drop it in here with a `real-` prefix (e.g. `real-play-testing-open-beta.html`) and note the
   capture date plus the package it came from at the top of the test that consumes it.
4. Delete the synthetic equivalent once the real one covers the same case.

## Files

| File | Case | Source |
| --- | --- | --- |
| `play-testing-open-beta.html` | OPEN — "Become a tester", plus rendered `Version` + "What's new" | synthetic |
| `play-testing-enrolled.html` | ENROLLED — "You're a tester" / "Leave the program", with an `accounts.google.com` sign-out link that must **not** read as a sign-in page | synthetic |
| `play-testing-full.html` | FULL — "beta program is full" / "not accepting testers" | synthetic |
| `play-testing-ineligible.html` | FULL — "App not available" wins over a "Become a tester" string on the same page | synthetic |
| `play-testing-none.html` | NONE — "doesn't have an open testing program" | synthetic |
| `google-signin-continue-apps-testing.html` | A genuine-shaped Google sign-in interstitial whose `continue=` points back at `play.google.com/apps/testing/<pkg>` | synthetic |
