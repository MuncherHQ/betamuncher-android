package com.betamuncher.app.data.remote

import okhttp3.HttpUrl

/** The form behind "Become a tester" or "Leave the program": where it posts, and its hidden fields. */
internal data class BetaActionForm(val action: HttpUrl, val fields: List<Pair<String, String>>)

/**
 * Finds the join or leave form on a Play testing page. The join form, captured on 2026-12-16:
 *
 * ```html
 * <form method="POST" action="/apps/testing/<package>/join?hl=en-US" class="joinForm">
 *   <input type="hidden" name="token" value="..."><input type="submit" class="action" value="Become a tester">
 * </form>
 * ```
 *
 * The leave form, captured the same day, differs only in its `/leave` action, class and button.
 *
 * Every hidden field is sent back as the page gave it, so nothing here needs to know what the token
 * means. The target is matched exactly, because the request carries the user's Google session: only
 * this package's own action on the host that served the page is accepted.
 */
internal object BetaActionForms {

    private val FORM = Regex("""<form\b([^>]*)>(.*?)</form>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val INPUT = Regex("""<input\b([^>]*)>""", RegexOption.IGNORE_CASE)
    private val ATTRIBUTE = Regex("""([\w-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')""")

    fun find(html: String, page: HttpUrl, enroll: Boolean): BetaActionForm? {
        val path = page.encodedPath + if (enroll) "/join" else "/leave"
        return FORM.findAll(html).firstNotNullOfOrNull { form ->
            val attributes = attributes(form.groupValues[1])
            attributes["action"]
                ?.takeIf { attributes["method"].equals("post", ignoreCase = true) }
                ?.let(page::resolve)
                ?.takeIf { isOwnAction(it, page, path) }
                ?.let { BetaActionForm(it, hiddenFields(form.groupValues[2])) }
                ?.takeIf { it.fields.isNotEmpty() }
        }
    }

    private fun isOwnAction(action: HttpUrl, page: HttpUrl, path: String): Boolean =
        action.scheme == page.scheme && action.host == page.host && action.port == page.port &&
            action.username.isEmpty() && action.password.isEmpty() && action.encodedPath == path

    private fun hiddenFields(form: String): List<Pair<String, String>> = INPUT.findAll(form)
        .map { attributes(it.groupValues[1]) }
        .filter { it["type"].equals("hidden", ignoreCase = true) }
        .mapNotNull { input -> input["name"]?.let { it to input["value"].orEmpty() } }
        .toList()

    private fun attributes(tag: String): Map<String, String> = ATTRIBUTE.findAll(tag).associate {
        it.groupValues[1].lowercase() to unescape(it.groupValues[2].ifEmpty { it.groupValues[3] })
    }

    /** `&amp;` goes last, so an escaped entity is not decoded twice. */
    private fun unescape(value: String): String = value
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&#61;", "=")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&amp;", "&")
}
