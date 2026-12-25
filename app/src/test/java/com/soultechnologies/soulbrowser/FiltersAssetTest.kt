package com.soultechnologies.soulbrowser

import com.soultechnologies.soulbrowser.filter.FilterEngine
import com.soultechnologies.soulbrowser.filter.FilterParser
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Parses the list that actually ships in the APK, so a broken or empty asset fails the build
 * instead of quietly shipping a browser with no blocking.
 */
class FiltersAssetTest {

    @Test
    fun bundledListLoadsAndBlocksRealAds() {
        val file = File("src/main/assets/filters/soulbrowser-filters.txt")
        assertTrue("filter asset is missing: ${file.absolutePath}", file.exists())
        val rules = file.bufferedReader().useLines { FilterParser.parse(it) }
        assertTrue("host list is too small: ${rules.hosts.size}", rules.hosts.size > 20000)
        assertTrue("cosmetic list is empty", rules.cosmetic.size > 100)
        val engine = FilterEngine(rules)
        assertTrue(engine.shouldBlock("https://securepubads.g.doubleclick.net/tag/js/gpt.js", "https://www.example.com/"))
        assertTrue(engine.shouldBlock("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js", "https://www.example.com/"))
        assertTrue(engine.shouldBlock("https://www.google-analytics.com/analytics.js", "https://www.example.com/"))
        assertTrue(!engine.shouldBlock("https://www.example.com/index.html", "https://www.example.com/"))
    }
}
