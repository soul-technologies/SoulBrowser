package com.soultechnologies.soulbrowser

import com.soultechnologies.soulbrowser.filter.BlockResponder
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What a blocked request answers with has to match what the request is. A page that loads an
 * image from an ad host and gets an error back concludes that a blocker is running, which is how
 * an anti-adblock notice gets triggered. These are the shapes that matter.
 */
class BlockResponderTest {

    private val imageAccept =
        "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8"

    @Test
    fun extensionlessAdImageIsAnsweredAsAnImage() {
        val url = "https://pagead2.googlesyndication.com/pagead/imgad?id=CICAgKCr6dP9-QEQARgBMgjGDN_tg4kL&rand=0.42"
        assertEquals("image/gif", BlockResponder.mimeFor(url, imageAccept, "image"))
    }

    @Test
    fun extensionlessImageWithOnlyTheAcceptHeader() {
        val url = "https://ads.example.com/track?id=1&rand=0.1"
        assertEquals("image/gif", BlockResponder.mimeFor(url, imageAccept, null))
    }

    @Test
    fun scriptWithoutExtensionIsAnsweredAsJavaScript() {
        val url = "https://securepubads.g.doubleclick.net/tag/js/gpt"
        assertEquals("application/javascript", BlockResponder.mimeFor(url, "*/*", "script"))
    }

    @Test
    fun aKnownExtensionWinsOverTheHeaders() {
        assertEquals(
            "image/png",
            BlockResponder.mimeFor("https://ads.example.com/pixel.png", imageAccept, "image")
        )
        assertEquals(
            "application/javascript",
            BlockResponder.mimeFor("https://ads.example.com/a.js", imageAccept, "image")
        )
    }

    @Test
    fun noHeadersAtAllFallsBackToThePath() {
        assertEquals(
            "image/gif",
            BlockResponder.mimeFor("https://ads.example.com/banner/1", null, null)
        )
        assertEquals("text/plain", BlockResponder.mimeFor("https://ads.example.com/x", null, null))
    }
}
