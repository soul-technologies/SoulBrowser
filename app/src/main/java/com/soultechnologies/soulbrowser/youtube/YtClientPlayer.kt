package com.soultechnologies.soulbrowser.youtube

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * YouTube asked the way the YouTube app asks it.
 *
 * The extractor presents YouTube's desktop web client. YouTube refuses anonymous playback from
 * addresses it does not trust - a VPN, a datacenter - with "Sign in to confirm that you're not a
 * bot". The phone app's own identity is not challenged the same way: asked with it, YouTube hands
 * back the stream addresses directly. That makes this the fallback when the extractor is refused,
 * not the first choice.
 */
object YtClientPlayer {

    data class Streams(
        /** Picture and sound already together, so nothing has to be merged. */
        val videoUrl: String?,
        /** Picture only, the highest one offered. */
        val videoOnlyUrl: String?,
        /** Sound only, the highest bitrate offered. */
        val audioUrl: String?,
        val title: String
    )

    private const val TAG = "SoulBrowser"
    private const val ENDPOINT = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
    private const val CLIENT_VERSION = "20.10.38"
    private const val UA = "com.google.android.youtube/20.10.38 (Linux; U; Android 14; en_US; " +
        "Pixel 7; Build/AP1A.240405.002) gzip"

    /** The streams, or null when YouTube refuses this network or hands back nothing usable. */
    fun resolve(videoId: String): Streams? = try {
        if (videoId.isBlank()) {
            null
        } else {
            val client = JSONObject()
                .put("hl", "en")
                .put("gl", "US")
                .put("clientName", "ANDROID")
                .put("clientVersion", CLIENT_VERSION)
                .put("platform", "MOBILE")
                .put("osName", "Android")
                .put("osVersion", "14")
                .put("androidSdkVersion", 34)
                .put("deviceModel", "Pixel 7")
                .put("utcOffsetMinutes", 0)
            val body = JSONObject()
                .put("videoId", videoId)
                .put("contentCheckOk", true)
                .put("racyCheckOk", true)
                .put("context", JSONObject().put("client", client))
            val answer = post(body.toString())
            val status = answer.optJSONObject("playabilityStatus")?.optString("status").orEmpty()
            if (status != "OK") {
                Log.i(TAG, "YTCLIENT refused status=" + status.ifBlank { "none" })
                null
            } else {
                val data = answer.optJSONObject("streamingData")
                val progressive = best(data?.optJSONArray("formats")) { it.has("url") }
                val videoOnly = best(data?.optJSONArray("adaptiveFormats")) {
                    it.optString("mimeType").startsWith("video/") &&
                        !it.has("contentProtection") && it.has("url")
                }
                val audio = best(data?.optJSONArray("adaptiveFormats")) {
                    it.optString("mimeType").startsWith("audio/") && it.has("url")
                }
                if (progressive == null && videoOnly == null) {
                    Log.i(TAG, "YTCLIENT no streams")
                    null
                } else {
                    Log.i(TAG, "YTCLIENT streams ok")
                    Streams(
                        videoUrl = progressive,
                        videoOnlyUrl = videoOnly,
                        audioUrl = audio,
                        title = answer.optJSONObject("videoDetails")?.optString("title").orEmpty()
                    )
                }
            }
        }
    } catch (e: Throwable) {
        Log.i(TAG, "YTCLIENT failed " + e.javaClass.simpleName + ": " + (e.message ?: "").take(80))
        null
    }

    private fun post(json: String): JSONObject {
        val connection = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 20000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Origin", "https://www.youtube.com")
            setRequestProperty("Referer", "https://www.youtube.com")
            setRequestProperty("X-YouTube-Client-Name", "3")
            setRequestProperty("X-YouTube-Client-Version", CLIENT_VERSION)
            setRequestProperty("User-Agent", UA)
        }
        try {
            connection.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code >= 400) connection.errorStream else connection.inputStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code >= 400) throw IOException("HTTP " + code)
            return JSONObject(text)
        } finally {
            connection.disconnect()
        }
    }

    /** Highest picture wins; for sound the bitrate decides. */
    private fun best(array: JSONArray?, accept: (JSONObject) -> Boolean): String? {
        if (array == null) return null
        var winner: JSONObject? = null
        var score = -1
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            if (!accept(item)) continue
            val height = item.optInt("height", 0)
            val bitrate = item.optInt("bitrate", 0)
            val value = if (height > 0) height else bitrate
            if (value > score) {
                score = value
                winner = item
            }
        }
        val url = winner?.optString("url").orEmpty()
        return if (url.isBlank()) null else url
    }
}
