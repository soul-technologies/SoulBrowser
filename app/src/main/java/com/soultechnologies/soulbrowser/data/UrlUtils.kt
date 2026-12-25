package com.soultechnologies.soulbrowser.data

import java.net.URLEncoder

/**
 * Turns what he types in the address bar into a URL or a search.
 *
 * Plain Kotlin on purpose: the tests run it on a desktop JVM.
 */
object UrlUtils {

    const val GOOGLE = "https://www.google.com/search?q="
    const val DUCKDUCKGO = "https://duckduckgo.com/?q="
    const val BING = "https://www.bing.com/search?q="

    const val SEARCH_HOME = "soulbrowser://home"

    private val schemePattern = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")
    private val hostPattern = Regex("^[a-zA-Z0-9]([a-zA-Z0-9-]*[a-zA-Z0-9])?(\\.[a-zA-Z0-9]([a-zA-Z0-9-]*[a-zA-Z0-9])?)+(:\\d+)?$")
    private val ipPattern = Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?$")

    fun isAddress(input: String): Boolean {
        val text = input.trim()
        if (text.isEmpty() || text.contains(' ')) return false
        if (schemePattern.containsMatchIn(text)) return true
        val hostPart = text.substringBefore('/').substringBefore('?')
        return hostPattern.matches(hostPart) || ipPattern.matches(hostPart)
    }

    fun toUrl(input: String, searchBase: String = GOOGLE): String {
        val text = input.trim()
        if (text.isEmpty()) return SEARCH_HOME
        if (text.startsWith("soulbrowser://")) return text
        if (schemePattern.containsMatchIn(text)) {
            return if (text.startsWith("http://", true) || text.startsWith("https://", true) ||
                text.startsWith("file://", true) || text.startsWith("about:", true)
            ) text else "https://" + text.substringAfter(':')
        }
        if (isAddress(text)) {
            return "https://" + text
        }
        return searchBase + URLEncoder.encode(text, "UTF-8")
    }

    /** The address to show in the bar. */
    fun display(url: String?): String {
        if (url.isNullOrEmpty()) return ""
        if (url == SEARCH_HOME) return ""
        return url
    }
}
