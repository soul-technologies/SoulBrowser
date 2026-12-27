package com.soultechnologies.soulbrowser.media

/**
 * The media a page asks for, caught as it is requested.
 *
 * A page's own player keeps its stream to itself: it is inside the page's JavaScript, so nothing
 * outside can hand it to a player. But the stream itself still has to be requested over the
 * network, and every request passes through the app first. This keeps the ones that look like
 * media, per page, so the browser can offer "play this in our player" for any site - not just
 * YouTube.
 *
 * What it can never see: a stream that only exists inside the page (blob/MSE), because there is
 * no request to catch.
 */
object MediaCatcher {

    data class Candidate(
        val url: String,
        val kind: String,
        val pageUrl: String,
        val title: String,
        val at: Long
    )

    private const val MAX_PER_PAGE = 30
    /** Pages are forgotten oldest-first: a long session must not keep every page it ever opened. */
    private const val MAX_PAGES = 8
    private val byPage = object : LinkedHashMap<String, MutableList<Candidate>>(16, 0.75f, true) {}

    /** Extensions worth offering, in the order that is most likely to play as one file. */
    private val KINDS = listOf(
        ".m3u8" to "hls",
        ".mpd" to "dash",
        ".mp4" to "video",
        ".webm" to "video",
        ".mkv" to "video",
        ".mov" to "video",
        ".mp3" to "audio",
        ".m4a" to "audio",
        ".aac" to "audio",
        ".ogg" to "audio",
        ".wav" to "audio",
        ".flac" to "audio"
    )

    fun observe(url: String, pageUrl: String?, title: String?) {
        if (pageUrl == null || !pageUrl.startsWith("http")) return
        if (!url.startsWith("http")) return
        val kind = kindOf(url) ?: return
        // A playlist segment is not a stream he can play on its own.
        val path = url.substringBefore('?').lowercase()
        if (path.endsWith(".ts") || path.endsWith(".m4s") || path.endsWith(".aac")) {
            if (path.endsWith(".aac")) return
        }
        synchronized(byPage) {
            val list = byPage.getOrPut(pageUrl) { ArrayList() }
            if (list.any { it.url == url }) return
            list.add(Candidate(url, kind, pageUrl, title ?: "", System.currentTimeMillis()))
            while (list.size > MAX_PER_PAGE) list.removeAt(0)
            val keys = byPage.keys.toList()
            if (keys.size > MAX_PAGES) {
                for (i in 0 until keys.size - MAX_PAGES) byPage.remove(keys[i])
            }
        }
    }

    fun forPage(pageUrl: String?): List<Candidate> {
        if (pageUrl == null) return emptyList()
        synchronized(byPage) { return byPage[pageUrl]?.toList() ?: emptyList() }
    }

    /** The one most likely to play: a playlist first, then a video file, then audio. */
    fun best(pageUrl: String?): Candidate? {
        val all = forPage(pageUrl)
        if (all.isEmpty()) return null
        return all.lastOrNull { it.kind == "hls" || it.kind == "dash" }
            ?: all.lastOrNull { it.kind == "video" }
            ?: all.lastOrNull()
    }

    fun clear() {
        synchronized(byPage) { byPage.clear() }
    }

    private fun kindOf(url: String): String? {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        for ((ext, kind) in KINDS) {
            if (path.endsWith(ext)) return kind
        }
        return null
    }
}
