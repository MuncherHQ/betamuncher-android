package com.betamuncher.app.data.remote

/**
 * Loads page fixtures from `core/src/test/resources/html/`.
 *
 * Fixtures live on disk rather than inline in tests so that a real captured Play page can be
 * dropped in to replace a synthetic one without editing a single assertion. See the README in
 * that directory for provenance — **everything there is currently synthetic**.
 */
internal object HtmlFixtures {

    fun load(name: String): String {
        val path = "html/$name"
        val stream = HtmlFixtures::class.java.classLoader?.getResourceAsStream(path)
            ?: error("Fixture '$path' not found on the test classpath")
        return stream.bufferedReader().use { it.readText() }
    }

    const val OPEN_BETA = "play-testing-open-beta.html"
    const val ENROLLED = "play-testing-enrolled.html"
    const val FULL = "play-testing-full.html"
    const val INELIGIBLE = "play-testing-ineligible.html"
    const val NO_PROGRAM = "play-testing-none.html"
    const val SIGN_IN_CONTINUE_TO_TESTING = "google-signin-continue-apps-testing.html"
}
