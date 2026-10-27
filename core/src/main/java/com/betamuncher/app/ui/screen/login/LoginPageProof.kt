package com.betamuncher.app.ui.screen.login

import com.betamuncher.app.data.remote.BetaHtmlParser

/**
 * Where sign-in starts.
 *
 * This is **not** an OAuth endpoint and **not** `ServiceLogin`. Google blocks its OAuth
 * authorization endpoint in embedded WebViews (`disallowed_useragent`, enforced since 2021 and
 * tightened in 2023), so any `accounts.google.com/o/oauth2/...` or `ServiceLogin?service=...`
 * landing would be refused outright. `EmbeddedSetup` is the interactive sign-in surface Android's
 * own device provisioning uses; it is the one flow that still completes inside a WebView, and it is
 * what microG and Aurora Store depend on for exactly this reason.
 *
 * It also must not be a `play.google.com/apps/testing/<pkg>` page. That was the previous landing
 * and it collided with beta detection two ways: the page renders the very "become a tester" /
 * "testing program" copy [BetaHtmlParser] exists to interpret, and it put a live enroll button for
 * Google Play Services in front of a user who was only trying to sign in.
 * See `docs/adr/0013-login-lands-off-the-beta-surface.md`.
 */
internal const val LOGIN_START_URL = "https://accounts.google.com/EmbeddedSetup"

/**
 * Neutral Play page used to *prove* the harvested session actually authenticates against
 * play.google.com before login is declared complete. Deliberately not a beta page — it carries no
 * enroll button and none of the copy the parser keys on.
 *
 * `hl=en` asks for the English page because [BetaHtmlParser.isSignInPage]'s prose markers are
 * English. Without it a non-English account is served a localized interstitial that only the
 * structural markers can catch. The query is invisible to the host checks: [PAGE_HTML_JS] reads
 * `location.hostname`, and [loginUrlHost] stops at the path.
 */
internal const val PLAY_VERIFY_URL = "https://play.google.com/store/account?hl=en"

/** Host that [PLAY_VERIFY_URL] must land on before a session is trusted. */
internal const val PLAY_HOST = "play.google.com"

/**
 * Hands the rendered document to [BetaHtmlParser] — but only once the WebView is actually showing a
 * finished document served by [PLAY_HOST]. Anything else yields the empty string, which the caller
 * treats as "no proof yet".
 *
 * Reading the DOM rather than re-requesting the URL matters: a second HTTP request would not carry
 * the WebView's in-flight session state, so it could disagree with what the user is looking at.
 *
 * Both guards are evaluated *in the page* rather than against Kotlin state, and that is
 * load-bearing. `currentUrl` is written from `onPageStarted`, which fires before the new document
 * commits, so a poll landing in that window would otherwise serialize the *previous* page —
 * typically the signed-in accounts.google.com step, which is genuinely not a sign-in page and would
 * therefore be accepted as proof the session works against Play. That false success is the very
 * thing this two-phase check exists to eliminate.
 */
internal const val PAGE_HTML_JS =
    "(document.readyState === 'complete' && location.hostname === '$PLAY_HOST')" +
        " ? document.documentElement.outerHTML : ''"

/**
 * Decodes the JSON string literal `evaluateJavascript` hands back, or null when the script returned
 * nothing usable.
 *
 * Needed because the raw callback value is a *quoted, escaped* literal. [BetaHtmlParser] already
 * decodes `\uXXXX` and the common HTML entities itself, so this handles the JSON-specific escapes
 * it does not — `\"`, `\\`, `\n`, `\t` — and strips the surrounding quotes. The goal is that the
 * parser classifies the same text the user is looking at, rather than a lightly mangled copy.
 */
internal fun decodeJsStringLiteral(raw: String?): String? {
    if (raw == null || raw == "null") return null
    if (raw.length < 2 || !raw.startsWith('"') || !raw.endsWith('"')) return null
    val body = raw.substring(1, raw.length - 1)
    val out = StringBuilder(body.length)
    var index = 0
    while (index < body.length) {
        val char = body[index]
        if (char != '\\' || index == body.length - 1) {
            out.append(char)
            index++
            continue
        }
        when (val escape = body[index + 1]) {
            'n' -> {
                out.append('\n')
                index += 2
            }

            'r' -> {
                out.append('\r')
                index += 2
            }

            't' -> {
                out.append('\t')
                index += 2
            }

            'b' -> {
                out.append('\b')
                index += 2
            }

            'f' -> {
                out.append('\u000C')
                index += 2
            }

            'u' -> {
                val code = if (index + 6 <= body.length) {
                    body.substring(index + 2, index + 6).toIntOrNull(16)
                } else {
                    null
                }
                if (code != null) {
                    out.append(code.toChar())
                    index += 6
                } else {
                    out.append(char)
                    index++
                }
            }

            // Covers `\"`, `\\`, `\/` and anything else: the escaped char stands for itself.
            else -> {
                out.append(escape)
                index += 2
            }
        }
    }
    return out.toString()
}
