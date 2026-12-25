package com.soultechnologies.soulbrowser.data

import android.content.Context

/** Every choice the app remembers, in one place. */
class Settings(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("soulbrowser", Context.MODE_PRIVATE)

    var adBlock: Boolean
        get() = prefs.getBoolean("adblock", true)
        set(value) = prefs.edit().putBoolean("adblock", value).apply()

    var youtubeFix: Boolean
        get() = prefs.getBoolean("yt_fix", true)
        set(value) = prefs.edit().putBoolean("yt_fix", value).apply()

    var cosmetic: Boolean
        get() = prefs.getBoolean("cosmetic", true)
        set(value) = prefs.edit().putBoolean("cosmetic", value).apply()

    var blockThirdPartyCookies: Boolean
        get() = prefs.getBoolean("tp_cookies", true)
        set(value) = prefs.edit().putBoolean("tp_cookies", value).apply()

    var clearOnExit: Boolean
        get() = prefs.getBoolean("clear_exit", false)
        set(value) = prefs.edit().putBoolean("clear_exit", value).apply()

    var desktopMode: Boolean
        get() = prefs.getBoolean("desktop", false)
        set(value) = prefs.edit().putBoolean("desktop", value).apply()

    var searchBase: String
        get() = prefs.getString("search", UrlUtils.GOOGLE) ?: UrlUtils.GOOGLE
        set(value) = prefs.edit().putString("search", value).apply()

    var homepage: String
        get() = prefs.getString("homepage", UrlUtils.SEARCH_HOME) ?: UrlUtils.SEARCH_HOME
        set(value) = prefs.edit().putString("homepage", value).apply()

    /** Sites where he turned the blocking off, by host. */
    fun pausedHosts(): Set<String> = prefs.getStringSet("paused_hosts", emptySet())?.toSet() ?: emptySet()

    fun isPaused(host: String?): Boolean = host != null && pausedHosts().contains(host)

    fun setPaused(host: String, paused: Boolean) {
        val set = pausedHosts().toMutableSet()
        if (paused) set.add(host) else set.remove(host)
        prefs.edit().putStringSet("paused_hosts", set).apply()
    }

    var filterUrl: String
        get() = prefs.getString("filter_url", DEFAULT_FILTER_URL) ?: DEFAULT_FILTER_URL
        set(value) = prefs.edit().putString("filter_url", value).apply()

    var filterLastUpdate: Long
        get() = prefs.getLong("filter_update", 0L)
        set(value) = prefs.edit().putLong("filter_update", value).apply()

    var filterRuleCount: Int
        get() = prefs.getInt("filter_rules", 0)
        set(value) = prefs.edit().putInt("filter_rules", value).apply()

    companion object {
        const val DEFAULT_FILTER_URL =
            "https://raw.githubusercontent.com/soul-technologies/SoulBrowser/main/app/src/main/assets/filters/soulbrowser-filters.txt"

        const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 10; Redmi Note 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/126.0.0.0 Mobile Safari/537.36"

        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/126.0.0.0 Safari/537.36"
    }
}
