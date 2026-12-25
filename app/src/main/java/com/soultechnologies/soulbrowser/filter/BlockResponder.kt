package com.soultechnologies.soulbrowser.filter

import android.util.Base64
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

/**
 * What a blocked request answers with.
 *
 * A blocker that fails a request (or answers 204) is easy to notice. These answers are empty
 * but successful, with the content type the page asked for, so the page treats the ad as a slot
 * that simply came back with nothing in it. That is what keeps most anti-adblock checks quiet.
 */
object BlockResponder {

    private const val TRANSPARENT_GIF = "R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAICRAEAOw=="
    private val EMPTY = ByteArray(0)
    private val GIF: ByteArray by lazy { Base64.decode(TRANSPARENT_GIF, Base64.DEFAULT) }

    fun responseFor(url: String): WebResourceResponse {
        val mime = mimeFor(url)
        val headers = HashMap<String, String>()
        headers["Access-Control-Allow-Origin"] = "*"
        headers["Cache-Control"] = "no-store"
        val body = if (mime.startsWith("image/")) GIF else EMPTY
        val encoding = when {
            mime.startsWith("text/") -> "UTF-8"
            mime.contains("javascript") -> "UTF-8"
            mime.contains("json") -> "UTF-8"
            mime.contains("xml") -> "UTF-8"
            else -> null
        }
        return WebResourceResponse(mime, encoding, 200, "OK", headers, ByteArrayInputStream(body))
    }

    /** The content type a page expects for this URL, so the empty answer is not suspicious. */
    fun mimeFor(url: String): String {
        val path = url.substringBefore('?').substringBefore('#')
        val ext = path.substringAfterLast('.', "").lowercase()
        return when (ext) {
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
            else -> "text/plain"
        }
    }
}
