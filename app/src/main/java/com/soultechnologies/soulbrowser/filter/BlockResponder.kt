package com.soultechnologies.soulbrowser.filter

import android.util.Base64
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

/**
 * What a blocked request answers with.
 *
 * A blocker that fails a request (or answers 204) is easy to notice. These answers are empty
 * but successful, with the content type the page asked for, so the page treats the ad as a slot
 * that simply came back with nothing in it.
 *
 * The content type has to match what the request actually is, not only what its file extension
 * says. An ad image is often asked for by a path with no extension at all
 * (pagead2.googlesyndication.com/pagead/imgad?id=...), and an anti-adblock check that loads that
 * image treats an error as "blocker running". Answering it as text/plain is what makes the check
 * fire, so the request's own Accept and Sec-Fetch-Dest headers decide when the extension cannot.
 */
object BlockResponder {

    private const val TRANSPARENT_GIF = "R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAICRAEAOw=="
    private val EMPTY = ByteArray(0)

    /**
     * What a blocked ad script answers with.
     *
     * An empty script makes a page that checks "did my ad code define googletag / adsbygoogle"
     * believe the blocker is running. This stub is a valid script that defines exactly what such
     * a check looks for, so the page finds its globals and carries on.
     */
    private val SCRIPT_STUB: ByteArray = (
        "(function(){" +
            "window.googletag=window.googletag||{cmd:[],apiReady:true,pubadsReady:true," +
            "pubads:function(){return{addEventListener:function(){},refresh:function(){},getSlots:function(){return[]}}}," +
            "defineSlot:function(){return{addService:function(){return this}}}," +
            "enableServices:function(){},display:function(){},destroySlots:function(){}};" +
            "window.adsbygoogle=window.adsbygoogle||[];" +
            "if(typeof window.adsbygoogle.push!=='function'){window.adsbygoogle.push=function(){}};" +
            "if(typeof window.canRunAds==='undefined'){window.canRunAds=true;}" +
            "if(typeof window.isAdBlockActive==='undefined'){window.isAdBlockActive=false;}" +
            "if(!window.blockAdBlock){window.blockAdBlock={parse:function(){},check:function(){return false},clear:function(){}}}" +
            "})();"
        ).toByteArray()

    private val FRAME_STUB: ByteArray =
        "<!doctype html><html><body><div class=\"ad-slot\" style=\"width:300px;height:250px\"></div></body></html>"
            .toByteArray()
    private val GIF: ByteArray by lazy { Base64.decode(TRANSPARENT_GIF, Base64.DEFAULT) }

    fun responseFor(url: String, accept: String? = null, dest: String? = null): WebResourceResponse {
        val mime = mimeFor(url, accept, dest)
        val headers = HashMap<String, String>()
        headers["Access-Control-Allow-Origin"] = "*"
        headers["Cache-Control"] = "no-store"
        val body = when {
            mime.startsWith("image/") -> GIF
            mime.contains("javascript") -> SCRIPT_STUB
            mime == "text/html" -> FRAME_STUB
            mime.contains("json") -> "{}".toByteArray()
            else -> EMPTY
        }
        val encoding = when {
            mime.startsWith("text/") -> "UTF-8"
            mime.contains("javascript") -> "UTF-8"
            mime.contains("json") -> "UTF-8"
            mime.contains("xml") -> "UTF-8"
            else -> null
        }
        return WebResourceResponse(mime, encoding, 200, "OK", headers, ByteArrayInputStream(body))
    }

    /**
     * The content type a page expects for this URL: the extension when the path has a usable one,
     * otherwise what the request says it wants, otherwise a guess from the path.
     */
    fun mimeFor(url: String, accept: String? = null, dest: String? = null): String {
        val noScheme = url.substringAfter("://", url)
        val path = noScheme.substringAfter('/', "").substringBefore('?').substringBefore('#')
        val ext = if (path.contains('.')) path.substringAfterLast('.').lowercase() else ""
        val byExtension = when (ext) {
            "js", "mjs" -> "application/javascript"
            "css" -> "text/css"
            "gif" -> "image/gif"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "svg" -> "image/svg+xml"
            "html", "htm" -> "text/html"
            "json" -> "application/json"
            "xml" -> "text/xml"
            "woff" -> "font/woff"
            "woff2" -> "font/woff2"
            "ttf" -> "font/ttf"
            "mp4" -> "video/mp4"
            "webm" -> "video/webm"
            else -> null
        }
        if (byExtension != null) return byExtension

        val a = (accept ?: "").lowercase()
        val d = (dest ?: "").lowercase()
        return when {
            d == "image" || a.contains("image/") -> "image/gif"
            d == "script" || a.contains("javascript") -> "application/javascript"
            d == "style" || a.contains("text/css") -> "text/css"
            d == "document" || d == "iframe" || a.contains("text/html") -> "text/html"
            d == "font" || a.contains("font/") -> "font/woff2"
            d == "empty" -> "text/plain"
            a.contains("json") -> "application/json"
            a.contains("text/plain") -> "text/plain"
            // No header at all (an old WebView): the path is the only hint left.
            looksLikeImage(path) -> "image/gif"
            else -> "text/plain"
        }
    }

    private fun looksLikeImage(path: String): Boolean {
        val p = path.lowercase()
        return p.contains("img") || p.contains("image") || p.contains("pixel") ||
            p.contains("banner") || p.contains("beacon") || p.contains("ad.gif")
    }
}
