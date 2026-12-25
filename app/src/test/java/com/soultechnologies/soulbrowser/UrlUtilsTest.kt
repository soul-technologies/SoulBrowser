package com.soultechnologies.soulbrowser

import com.soultechnologies.soulbrowser.data.UrlUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlUtilsTest {

    @Test
    fun bareDomainBecomesHttps() {
        assertEquals("https://example.com", UrlUtils.toUrl("example.com"))
        assertEquals("https://www.example.com/path?a=1", UrlUtils.toUrl("www.example.com/path?a=1"))
    }

    @Test
    fun fullUrlIsKept() {
        assertEquals("https://example.com/a", UrlUtils.toUrl("https://example.com/a"))
        assertEquals("http://example.com/a", UrlUtils.toUrl("http://example.com/a"))
    }

    @Test
    fun wordsBecomeASearch() {
        val url = UrlUtils.toUrl("اسعار الحديد")
        assertTrue(url.startsWith(UrlUtils.GOOGLE))
        assertTrue(url.contains("%D8"))
    }

    @Test
    fun searchEngineIsHonoured() {
        assertTrue(UrlUtils.toUrl("cats", UrlUtils.DUCKDUCKGO).startsWith(UrlUtils.DUCKDUCKGO))
    }

    @Test
    fun addressDetection() {
        assertTrue(UrlUtils.isAddress("example.com"))
        assertTrue(UrlUtils.isAddress("https://example.com"))
        assertTrue(!UrlUtils.isAddress("hello world"))
        assertTrue(!UrlUtils.isAddress("what is 2+2"))
    }

    @Test
    fun homeSchemeIsKept() {
        assertEquals(UrlUtils.SEARCH_HOME, UrlUtils.toUrl("soulbrowser://home"))
    }
}
