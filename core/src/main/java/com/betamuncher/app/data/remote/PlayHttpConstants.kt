package com.betamuncher.app.data.remote

import android.content.Context
import android.content.SharedPreferences
import android.webkit.WebSettings

object PlayHttpConstants {

    /**
     * The User-Agent every request to Google Play presents. The login WebView and the OkHttp
     * checks must send the same one (ADR-0002), so all of them read it here and none builds its
     * own.
     *
     * The shape is Chrome's own **reduced** mobile User-Agent — platform frozen at `Android 10; K`,
     * minor versions zeroed — which is what current Chrome sends on every Android phone. It names
     * no device, so it cannot go stale the way the old hardcoded `Android 14; Pixel 8` string did.
     * It is deliberately not the WebView's own string: `; wv` and `Version/4.0` are the markers of
     * an embedded WebView, the surface Google is most reluctant to sign in (ADR-0013).
     *
     * Only the Chrome major version comes from the device, and only on the login path: the login
     * WebView derives it from itself ([deriveFromLoginWebView]) and persists the result. Everything
     * else — the background checks included — reads that persisted value, so the checks present
     * exactly the User-Agent the session was created under, and no process start ever has to load
     * the WebView provider to find out. Until a login has persisted one, this is
     * [FALLBACK_USER_AGENT].
     *
     * The first read after [init] touches disk once, so it belongs off the main thread; the login
     * WebView reads it on main, but only right after deriving it, when it is already in memory.
     *
     * **Login-sensitive.** Google decides whether to complete an embedded sign-in partly from this
     * string. Verify any change with a real sign-in on a device; unit tests cannot see Google's
     * response to it.
     */
    val USER_AGENT: String
        get() = current ?: loadPersisted()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var current: String? = null

    /**
     * Startup wiring: remembers the application context and nothing else — no disk read, no
     * WebView. Idempotent and safe on any thread; the persisted value is read lazily by the first
     * [USER_AGENT] access.
     */
    fun init(context: Context) {
        if (appContext == null) appContext = context.applicationContext
    }

    /**
     * Derives [USER_AGENT] from the device's WebView and persists it. Call **only** where a WebView
     * already exists — the login screen — because there the provider is loaded and the call is
     * cheap; anywhere else it would load the WebView provider into a process that has no other
     * use for it. A derivation that fails keeps whatever was there before.
     */
    fun deriveFromLoginWebView(context: Context) {
        deriveFrom(context) { WebSettings.getDefaultUserAgent(context) }
    }

    /** [deriveFromLoginWebView] with the WebView User-Agent source injectable, so tests need no WebView. */
    internal fun deriveFrom(context: Context, webViewUserAgent: () -> String?) {
        init(context)
        val source = try {
            webViewUserAgent()
        } catch (_: Exception) {
            // No usable WebView provider (disabled, mid-update): keep the current value rather than
            // fail sign-in over a header.
            null
        }
        val derived = chromeMajorVersion(source)?.let { reducedChromeUserAgent(it) } ?: return
        // Under the same lock as loadPersisted(), so a check thread finishing a first read cannot
        // overwrite the value just derived with the older one it read from disk.
        synchronized(this) {
            if (current == derived) return
            current = derived
            prefs(context).edit().putString(KEY_USER_AGENT, derived).apply()
        }
    }

    /** Forgets in-memory state, as a process restart would. Persisted state is left alone. For tests only. */
    internal fun resetForTest() {
        synchronized(this) {
            appContext = null
            current = null
        }
    }

    @Synchronized
    private fun loadPersisted(): String {
        current?.let { return it }
        // Not wired yet (unit tests that never call init): answer without caching, so a later
        // init can still find the persisted value.
        val context = appContext ?: return FALLBACK_USER_AGENT
        val persisted = prefs(context).getString(KEY_USER_AGENT, null)?.takeIf { chromeMajorVersion(it) != null }
        return (persisted ?: FALLBACK_USER_AGENT).also { current = it }
    }

    // Plain prefs on purpose: a User-Agent is not a secret, and keeping it out of the encrypted
    // stores keeps a keystore failure there from changing how the app identifies itself.
    private fun prefs(context: Context): SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * The Chrome major version in a WebView User-Agent, or null when there is none worth trusting.
     *
     * The `Chrome/` token must stand alone (not `HeadlessChrome/`) and be followed by a dotted
     * version. A major below [MIN_CHROMIUM_WEBVIEW_MAJOR] cannot come from a Chromium WebView, so
     * it is treated as garbage rather than presented to Google.
     */
    internal fun chromeMajorVersion(userAgent: String?): Int? {
        val match = userAgent?.let { CHROME_TOKEN.find(it) } ?: return null
        return match.groupValues[1].toIntOrNull()?.takeIf { it >= MIN_CHROMIUM_WEBVIEW_MAJOR }
    }

    /** Chrome's reduced Android User-Agent for [chromeMajor]; see [USER_AGENT] for why this shape. */
    internal fun reducedChromeUserAgent(chromeMajor: Int): String =
        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/$chromeMajor.0.0.0 Mobile Safari/537.36"

    /**
     * Used until a login has persisted a derived value, and for good where the WebView cannot be
     * read. Same reduced shape as the derived value so the two differ only in version. It ages;
     * that is tolerable because it is only the fallback, but bump it now and then.
     */
    internal const val FALLBACK_CHROME_MAJOR = 140

    /** Android 4.4 shipped the first Chromium WebView, at Chrome 30. */
    private const val MIN_CHROMIUM_WEBVIEW_MAJOR = 30

    private const val PREFS_NAME = "play_http"
    private const val KEY_USER_AGENT = "user_agent"

    private val CHROME_TOKEN = Regex("""(?<![A-Za-z])Chrome/(\d{1,4})\.\d""")

    internal val FALLBACK_USER_AGENT = reducedChromeUserAgent(FALLBACK_CHROME_MAJOR)
}
