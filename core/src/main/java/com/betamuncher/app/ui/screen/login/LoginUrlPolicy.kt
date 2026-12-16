package com.betamuncher.app.ui.screen.login

/** Neutral page the WebView is parked on when a navigation is rejected. */
internal const val BLANK_PAGE_URL = "about:blank"

/**
 * Google's country domains, copied from https://www.google.com/supported_domains on 2026-12-16.
 *
 * Google finishes a web sign-in by setting cookies on the account's country domain too, through a
 * main-frame redirect such as `accounts.google.com.tr/accounts/SetSID`. A missing entry therefore
 * stops sign-in for a whole country. Listed one by one on purpose: a `google.*` pattern would also
 * accept registrable names Google does not own.
 */
private val GOOGLE_COUNTRY_DOMAINS = setOf(
    "google.ad",
    "google.ae",
    "google.al",
    "google.am",
    "google.as",
    "google.at",
    "google.az",
    "google.ba",
    "google.be",
    "google.bf",
    "google.bg",
    "google.bi",
    "google.bj",
    "google.bs",
    "google.bt",
    "google.by",
    "google.ca",
    "google.cat",
    "google.cd",
    "google.cf",
    "google.cg",
    "google.ch",
    "google.ci",
    "google.cl",
    "google.cm",
    "google.cn",
    "google.co.ao",
    "google.co.bw",
    "google.co.ck",
    "google.co.cr",
    "google.co.id",
    "google.co.il",
    "google.co.in",
    "google.co.jp",
    "google.co.ke",
    "google.co.kr",
    "google.co.ls",
    "google.co.ma",
    "google.co.mz",
    "google.co.nz",
    "google.co.th",
    "google.co.tz",
    "google.co.ug",
    "google.co.uk",
    "google.co.uz",
    "google.co.ve",
    "google.co.vi",
    "google.co.za",
    "google.co.zm",
    "google.co.zw",
    "google.com.af",
    "google.com.ag",
    "google.com.ar",
    "google.com.au",
    "google.com.bd",
    "google.com.bh",
    "google.com.bn",
    "google.com.bo",
    "google.com.br",
    "google.com.bz",
    "google.com.co",
    "google.com.cu",
    "google.com.cy",
    "google.com.do",
    "google.com.ec",
    "google.com.eg",
    "google.com.et",
    "google.com.fj",
    "google.com.gh",
    "google.com.gi",
    "google.com.gt",
    "google.com.hk",
    "google.com.jm",
    "google.com.kh",
    "google.com.kw",
    "google.com.lb",
    "google.com.ly",
    "google.com.mm",
    "google.com.mt",
    "google.com.mx",
    "google.com.my",
    "google.com.na",
    "google.com.ng",
    "google.com.ni",
    "google.com.np",
    "google.com.om",
    "google.com.pa",
    "google.com.pe",
    "google.com.pg",
    "google.com.ph",
    "google.com.pk",
    "google.com.pr",
    "google.com.py",
    "google.com.qa",
    "google.com.sa",
    "google.com.sb",
    "google.com.sg",
    "google.com.sl",
    "google.com.sv",
    "google.com.tj",
    "google.com.tr",
    "google.com.tw",
    "google.com.ua",
    "google.com.uy",
    "google.com.vc",
    "google.com.vn",
    "google.cv",
    "google.cz",
    "google.de",
    "google.dj",
    "google.dk",
    "google.dm",
    "google.dz",
    "google.ee",
    "google.es",
    "google.fi",
    "google.fm",
    "google.fr",
    "google.ga",
    "google.ge",
    "google.gg",
    "google.gl",
    "google.gm",
    "google.gr",
    "google.gy",
    "google.hn",
    "google.hr",
    "google.ht",
    "google.hu",
    "google.ie",
    "google.im",
    "google.iq",
    "google.is",
    "google.it",
    "google.je",
    "google.jo",
    "google.kg",
    "google.ki",
    "google.kz",
    "google.la",
    "google.li",
    "google.lk",
    "google.lt",
    "google.lu",
    "google.lv",
    "google.md",
    "google.me",
    "google.mg",
    "google.mk",
    "google.ml",
    "google.mn",
    "google.mu",
    "google.mv",
    "google.mw",
    "google.ne",
    "google.nl",
    "google.no",
    "google.nr",
    "google.nu",
    "google.pl",
    "google.pn",
    "google.ps",
    "google.pt",
    "google.ro",
    "google.rs",
    "google.ru",
    "google.rw",
    "google.sc",
    "google.se",
    "google.sh",
    "google.si",
    "google.sk",
    "google.sm",
    "google.sn",
    "google.so",
    "google.sr",
    "google.st",
    "google.td",
    "google.tg",
    "google.tl",
    "google.tm",
    "google.tn",
    "google.to",
    "google.tt",
    "google.vu",
    "google.ws",
)

/**
 * Google-owned registrable domains the sign-in WebView is allowed to reach.
 *
 * Stored **without** a leading dot and matched as `host == domain || host.endsWith(".$domain")`.
 * The suffix form is what rejects `accounts.google.com.evil.tld`; the equality form is what makes
 * the apex itself (`google.com`, `youtube.com`) reachable — a bare `endsWith(".google.com")`
 * check blocks the apex, which sign-in and consent flows do hit.
 */
internal val LOGIN_ALLOWED_DOMAINS = setOf(
    "google.com",
    "googleapis.com",
    "gstatic.com",
    "youtube.com",
) + GOOGLE_COUNTRY_DOMAINS

/** Whether [host] is on [LOGIN_ALLOWED_DOMAINS]. Case- and trailing-dot-insensitive. */
internal fun isAllowedLoginHost(host: String?): Boolean {
    val normalized = host?.lowercase()?.trimEnd('.')?.takeIf { it.isNotEmpty() } ?: return false
    return LOGIN_ALLOWED_DOMAINS.any { normalized == it || normalized.endsWith(".$it") }
}

/** Lowercased scheme of [url], or null when it has none. */
internal fun loginUrlScheme(url: String?): String? {
    val schemeEnd = url?.indexOf("://") ?: return null
    if (schemeEnd <= 0) return null
    return url.substring(0, schemeEnd).lowercase()
}

/**
 * Host of [url], parsed leniently on purpose: this runs against whatever string the WebView
 * reports, and a strict [java.net.URI] parse throws on URLs containing characters Google's auth
 * redirects do not always escape. Userinfo is stripped (`https://accounts.google.com@evil.tld`
 * has host `evil.tld`), as are port and IPv6 brackets.
 */
internal fun loginUrlHost(url: String?): String? {
    val schemeEnd = url?.indexOf("://") ?: return null
    if (schemeEnd <= 0) return null
    val authority = url.substring(schemeEnd + 3)
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
    val hostPort = authority.substringAfterLast('@')
    val host = if (hostPort.startsWith("[")) {
        hostPort.substringAfter('[').substringBefore(']')
    } else {
        hostPort.substringBefore(':')
    }
    return host.lowercase().trimEnd('.').takeIf { it.isNotEmpty() }
}

/**
 * Whether the WebView may display [url]. Requires https on an allowlisted Google domain;
 * [BLANK_PAGE_URL] is permitted because it is where a rejected navigation is parked.
 */
internal fun isAllowedLoginUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    if (url == BLANK_PAGE_URL) return true
    if (loginUrlScheme(url) != "https") return false
    return isAllowedLoginHost(loginUrlHost(url))
}
