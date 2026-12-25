package com.soultechnologies.soulbrowser.web

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.soultechnologies.soulbrowser.data.Settings
import com.soultechnologies.soulbrowser.filter.BlockResponder
import com.soultechnologies.soulbrowser.filter.Cosmetic
import com.soultechnologies.soulbrowser.filter.FilterEngine
import com.soultechnologies.soulbrowser.filter.FilterRepository
import com.soultechnologies.soulbrowser.media.MediaCatcher

/**
 * The network side of the blocking: every request the page makes passes here first, and an ad
 * or tracker request is answered by the app itself instead of going out to the network.
 *
 * Nothing outside the app changes: no VPN, no DNS, no proxy. A site has nothing to notice
 * except an ad that came back empty.
 */
open class SoulWebViewClient(private val context: Context, private val callbacks: Callbacks) : WebViewClient() {

    // Built once: a SharedPreferences read on every request is disk traffic on the network thread.
    private val settings = Settings(context)

    interface Callbacks {
        fun onPageStarted(url: String)
        fun onPageFinished(url: String, title: String)
        fun onAppScheme(url: String): Boolean
    }

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        // This runs on a WebView thread, and anything that escapes it kills the page's renderer
        // process. A blocker that crashes a page is worse than one that misses an ad.
        return try {
            intercept(view, request)
        } catch (e: Throwable) {
            null
        }
    }

    private fun intercept(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val url = request.url?.toString() ?: return null
        if (request.isForMainFrame) return null
        if (!url.startsWith("http", ignoreCase = true)) return null
        if (!settings.adBlock) return null
        // A site he paused stays untouched, whatever the rules say.
        if (paused(view.url)) return null
        val engine = FilterRepository.get(context).engine ?: return null
        val pageUrl = try {
            view.url
        } catch (e: Throwable) {
            null
        }
        // Anything the page is allowed to load that looks like media is remembered, so the
        // browser can offer to play it in our own player instead of the page's.
        try {
            MediaCatcher.observe(url, pageUrl, view.title)
        } catch (e: Throwable) {
            // A page that is going away mid-request is not a problem.
        }
        if (engine.shouldBlock(url, pageUrl)) {
            BlockStats.add()
            // The request's own headers say what it is; the URL alone does not always.
            val headers = request.requestHeaders
            return BlockResponder.responseFor(
                url,
                header(headers, "Accept"),
                header(headers, "Sec-Fetch-Dest")
            )
        }
        return null
    }

    private fun header(headers: Map<String, String>?, name: String): String? {
        if (headers == null) return null
        for ((key, value) in headers) {
            if (key.equals(name, ignoreCase = true)) return value
        }
        return null
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url?.toString() ?: return false
        return handle(url)
    }

    @Suppress("DEPRECATION")
    override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
        return handle(url)
    }

    private fun handle(url: String): Boolean {
        if (url.startsWith("soulbrowser://")) {
            return callbacks.onAppScheme(url)
        }
        if (url.startsWith("http://") || url.startsWith("https://") ||
            url.startsWith("about:") || url.startsWith("file://") || url.startsWith("data:")
        ) {
            return false
        }
        // mailto:, tel:, intent:, market: ... hand them to the phone.
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (e: Throwable) {
            true
        }
    }

    override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
        super.onPageStarted(view, url, favicon)
        callbacks.onPageStarted(url)
        inject(view, url)
        injectYouTube(view, url)
    }

    override fun onPageCommitVisible(view: WebView, url: String) {
        super.onPageCommitVisible(view, url)
        inject(view, url)
    }

    override fun onPageFinished(view: WebView, url: String) {
        super.onPageFinished(view, url)
        callbacks.onPageFinished(url, view.title ?: "")
        inject(view, url)
        injectYouTube(view, url)
        view.postDelayed({ inject(view, url) }, 900)
        view.postDelayed({ inject(view, url) }, 2600)
    }

    private fun paused(pageUrl: String?): Boolean {
        val host = FilterEngine.hostOf(pageUrl ?: return false) ?: return false
        return settings.isPaused(host)
    }

    /**
     * The YouTube player's ad surface, injected as early as the WebView allows so the response
     * wrappers are in place before the player asks for its player response.
     */
    private fun injectYouTube(view: WebView, url: String) {
        if (!settings.adBlock || !settings.youtubeFix) return
        if (paused(url)) return
        if (!YouTube.isYouTube(url)) return
        try {
            view.evaluateJavascript(YouTube.SCRIPT, null)
        } catch (e: Throwable) {
            // A page navigating away mid-injection is not a problem.
        }
    }

    /** Runs the element rules in the page: empties ad slots, leaves the bait in place. */
    private fun inject(view: WebView, url: String) {
        if (!url.startsWith("http", ignoreCase = true)) return
        if (!settings.adBlock || !settings.cosmetic) return
        if (paused(url)) return
        val engine = FilterRepository.get(context).engine ?: return
        val script = Cosmetic.script(engine.cosmeticFor(url))
        try {
            view.evaluateJavascript(script, null)
            view.evaluateJavascript(MediaScript.SCRIPT, null)
            view.evaluateJavascript(MediaState.SCRIPT, null)
        } catch (e: Throwable) {
            // A page that is going away mid-injection is not a problem.
        }
    }
}
