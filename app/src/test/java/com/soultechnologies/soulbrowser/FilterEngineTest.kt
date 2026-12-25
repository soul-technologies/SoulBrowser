package com.soultechnologies.soulbrowser

import com.soultechnologies.soulbrowser.filter.FilterEngine
import com.soultechnologies.soulbrowser.filter.FilterParser
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilterEngineTest {

    private val sample = """
        [hosts]
        doubleclick.net
        ads.example.net
        tracker.io
        [thirdparty]
        cdn.example.com
        [exceptions]
        allowed.doubleclick.net
        [paths]
        shop.example.com|/track/
        [path-exceptions]
        shop.example.com|/track/ok/
        [cosmetic]
        .ad-banner
        .sponsored
        [cosmetic-domain]
        news.example.com|#sidebar-ad
    """.trimIndent().lineSequence()

    private val engine = FilterEngine(FilterParser.parse(sample))

    @Test
    fun blocksAdHostOnAnyParty() {
        assertTrue(engine.shouldBlock("https://doubleclick.net/x.js", "https://www.example.com/"))
        assertTrue(engine.shouldBlock("https://ads.doubleclick.net/pagead/x.js", "https://www.example.com/"))
    }

    @Test
    fun neverBlocksThePageItself() {
        assertFalse(engine.shouldBlock("https://doubleclick.net/app.js", "https://doubleclick.net/"))
    }

    @Test
    fun exceptionHostWins() {
        assertFalse(engine.shouldBlock("https://allowed.doubleclick.net/x.js", "https://www.example.com/"))
    }

    @Test
    fun thirdPartyOnlyBlocksAcrossSites() {
        assertTrue(engine.shouldBlock("https://cdn.example.com/app.js", "https://www.example.org/"))
        assertFalse(engine.shouldBlock("https://cdn.example.com/app.js", "https://shop.example.com/"))
    }

    @Test
    fun pathRulesMatchPrefixes() {
        assertTrue(engine.shouldBlock("https://shop.example.com/track/pixel.gif", "https://www.example.com/"))
        assertFalse(engine.shouldBlock("https://shop.example.com/track/ok/pixel.gif", "https://www.example.com/"))
        assertFalse(engine.shouldBlock("https://shop.example.com/products/1", "https://www.example.com/"))
    }

    @Test
    fun pathRuleAppliesOnThePageOwnHost() {
        // YouTube's ad endpoints live on youtube.com itself, so a path rule must win there.
        assertTrue(engine.shouldBlock("https://shop.example.com/track/pixel.gif", "https://shop.example.com/"))
        assertFalse(engine.shouldBlock("https://shop.example.com/products/1", "https://shop.example.com/"))
    }

    @Test
    fun normalRequestsPass() {
        assertFalse(engine.shouldBlock("https://example.com/style.css", "https://example.com/"))
        assertFalse(engine.shouldBlock("https://fonts.example.org/x.woff2", "https://example.com/"))
    }

    @Test
    fun idSelectorsSurviveTheParser() {
        val rules = FilterParser.parse(
            """
            ! a comment line
            [cosmetic]
            #ad-banner
            .sponsored
            """.trimIndent().lineSequence()
        )
        assertTrue(rules.cosmetic.contains("#ad-banner"))
        assertTrue(rules.cosmetic.contains(".sponsored"))
    }

    @Test
    fun cosmeticRulesAreGenericPlusSite() {
        val generic = engine.cosmeticFor("https://example.com/")
        assertTrue(generic.contains(".ad-banner"))
        assertFalse(generic.contains("#sidebar-ad"))

        val news = engine.cosmeticFor("https://news.example.com/story")
        assertTrue(news.contains("#sidebar-ad"))
        assertTrue(news.contains(".ad-banner"))
    }

    @Test
    fun hostParsingHandlesPortsAndUserInfo() {
        assertTrue(engine.shouldBlock("https://user:pw@ads.doubleclick.net:443/x.js", "https://example.com/"))
        assertTrue(engine.shouldBlock("http://doubleclick.net/x.js", "https://example.com/"))
    }

    @Test
    fun siteKeyGroupsSubdomains() {
        assertTrue(FilterEngine.siteKey("a.b.example.co.uk") == FilterEngine.siteKey("example.co.uk"))
        assertTrue(FilterEngine.siteKey("news.example.com") == FilterEngine.siteKey("example.com"))
        assertTrue(FilterEngine.siteKey("example.com") != FilterEngine.siteKey("example.net"))
    }
}
