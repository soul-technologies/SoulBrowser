package com.soultechnologies.soulbrowser

import com.soultechnologies.soulbrowser.filter.FilterEngine
import com.soultechnologies.soulbrowser.filter.FilterParser
import com.soultechnologies.soulbrowser.web.YouTube
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The YouTube work has two halves that can be checked without a phone: the ad endpoints the app
 * answers itself, and the player script that prunes the player response and skips what still plays.
 */
class YouTubeTest {

    private val extra = FilterEngine(
        FilterParser.parse(File("src/main/assets/filters/soulbrowser-extra.txt").readLines().asSequence())
    )

    private val watch = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"

    @Test
    fun adEndpointsOnYouTubesOwnHostAreBlocked() {
        assertTrue(extra.shouldBlock("https://www.youtube.com/api/stats/ads?fmt=1", watch))
        assertTrue(extra.shouldBlock("https://www.youtube.com/get_midroll_info?x=1", watch))
        assertTrue(extra.shouldBlock("https://www.youtube.com/ptracking?x=1", watch))
        assertTrue(extra.shouldBlock("https://www.youtube.com/pagead/x.js", watch))
    }

    @Test
    fun playbackIsNotTouched() {
        assertFalse(extra.shouldBlock("https://www.youtube.com/api/stats/qoe?x=1", watch))
        assertFalse(extra.shouldBlock("https://www.youtube.com/api/stats/watchtime?x=1", watch))
        assertFalse(extra.shouldBlock("https://www.youtube.com/s/player/abc/base.js", watch))
        assertFalse(extra.shouldBlock("https://www.youtube.com/videoplayback?itag=22", watch))
    }

    @Test
    fun playerScriptCoversTheAdSurface() {
        val script = YouTube.SCRIPT
        for (marker in listOf(
            "adPlacements", "adSlots", "playerAds", "adBreakHeartbeatParams",
            "/youtubei/v1/player", "get_midroll_info", "ytInitialPlayerResponse",
            "ytp-ad-skip-button", "ad-showing", "XMLHttpRequest"
        )) {
            assertTrue("the player script is missing $marker", script.contains(marker))
        }
        assertFalse(script.contains("window.soulbrowser"))
        assertFalse(script.contains("data-soulbrowser"))
    }

    @Test
    fun onlyYouTubePagesGetThePlayerScript() {
        assertTrue(YouTube.isYouTube("https://www.youtube.com/watch?v=x"))
        assertTrue(YouTube.isYouTube("https://m.youtube.com/watch?v=x"))
        assertTrue(YouTube.isYouTube("https://music.youtube.com/watch?v=x"))
        assertTrue(YouTube.isYouTube("https://youtu.be/x"))
        assertFalse(YouTube.isYouTube("https://www.notyoutube.com/watch?v=x"))
        assertFalse(YouTube.isYouTube("https://www.google.com/"))
        assertFalse(YouTube.isYouTube("file:///android_asset/home.html"))
    }
}
