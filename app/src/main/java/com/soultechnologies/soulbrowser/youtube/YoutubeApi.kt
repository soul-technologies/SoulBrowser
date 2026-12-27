package com.soultechnologies.soulbrowser.youtube

import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler
import org.schabi.newpipe.extractor.services.youtube.extractors.YoutubeSearchExtractor
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.VideoStream

/**
 * YouTube without youtube.com.
 *
 * Nothing here loads a YouTube page into a browser: the extractor asks YouTube for the data, and
 * the app plays the stream itself. That is what makes the background playback real, the ads
 * absent and the download possible. It is also the part that can break when YouTube changes
 * something, so every call returns a reason instead of throwing at the screen.
 */
object YoutubeApi {

    data class Item(
        val url: String,
        val title: String,
        val channel: String,
        val durationSeconds: Long,
        val thumbnail: String?
    )

    /** What the player needs: one video stream, one audio stream, and what to call it. */
    data class Playable(
        val title: String,
        val uploader: String,
        val videoUrl: String?,
        val audioUrl: String?,
        val videoOnlyUrl: String?,
        val isLive: Boolean,
        val durationSeconds: Long,
        /** Which identity got the streams: the extractor's desktop one, or the app's own. */
        val via: String = "extractor"
    )

    sealed class Result<out T> {
        data class Ok<T>(val value: T) : Result<T>()

        /**
         * [reason] is the raw cause; the screens turn it into one plain Arabic line. [trace] is
         * where inside the extractor it broke, kept for the self-check log only.
         */
        data class Failed(val reason: String, val trace: String = "") : Result<Nothing>()
    }

    @Volatile
    private var started = false

    fun init() {
        if (started) return
        synchronized(this) {
            if (started) return
            NewPipe.init(YtDownloader())
            started = true
        }
    }

    fun search(query: String): Result<List<Item>> = try {
        init()
        // The extractor's own query factory builds the search URL with a Java method Android
        // only grew in version 13 (URLEncoder.encode with a charset). That URL is for display
        // only - the search itself goes through YouTube's InnerTube API - so the handler is made
        // here and the search also works on Android 9 and 10.
        val searchUrl = "https://www.youtube.com/results?search_query=" + query
        val extractor = YoutubeSearchExtractor(
            ServiceList.YouTube,
            SearchQueryHandler(searchUrl, searchUrl, query, emptyList(), "")
        )
        // getInitialPage() only reads what onFetchPage() stored, and Kotlin's property syntax
        // reaches straight past the wrapper that fetches. Without this the page is empty and the
        // extractor dereferences null - which is exactly what it did.
        extractor.fetchPage()
        val page = extractor.initialPage
        val items = page.items
            .filterIsInstance<StreamInfoItem>()
            .map { item ->
                Item(
                    url = item.url ?: "",
                    title = item.name ?: "",
                    channel = item.uploaderName ?: "",
                    durationSeconds = item.duration,
                    thumbnail = item.thumbnails.firstOrNull()?.url
                )
            }
            .filter { it.url.isNotBlank() }
        Result.Ok(items)
    } catch (e: Throwable) {
        Result.Failed(e.javaClass.simpleName + ": " + (e.message ?: ""), where(e))
    }

    fun resolve(videoUrl: String): Result<Playable> = try {
        init()
        val info = StreamInfo.getInfo(ServiceList.YouTube, videoUrl)
        val progressive = pickProgressive(info.videoStreams)
        val videoOnly = pickVideoOnly(info.videoOnlyStreams)
        val audio = pickAudio(info.audioStreams)
        Result.Ok(
            Playable(
                title = info.name ?: "",
                uploader = info.uploaderName ?: "",
                videoUrl = progressive?.url,
                audioUrl = audio?.url,
                videoOnlyUrl = videoOnly?.url,
                isLive = info.streamType == org.schabi.newpipe.extractor.stream.StreamType.LIVE_STREAM,
                durationSeconds = info.duration
            )
        )
    } catch (e: Throwable) {
        val reason = e.javaClass.simpleName + ": " + (e.message ?: "")
        // YouTube refuses the extractor's desktop identity on some networks - a VPN or a
        // datacenter address gets "sign in to confirm you're not a bot". The app's own identity
        // is not refused the same way, so it is asked second.
        val second = YtClientPlayer.resolve(videoIdOf(videoUrl))
        if (second != null && (second.videoUrl != null || second.videoOnlyUrl != null)) {
            Result.Ok(
                Playable(
                    title = second.title,
                    uploader = "",
                    videoUrl = second.videoUrl,
                    audioUrl = second.audioUrl,
                    videoOnlyUrl = second.videoOnlyUrl,
                    isLive = false,
                    durationSeconds = 0,
                    via = "app-client"
                )
            )
        } else {
            Result.Failed(reason, where(e))
        }
    }

    /** The eleven-character id, from a watch link or a youtu.be one. */
    private fun videoIdOf(url: String): String {
        Regex("[?&]v=([A-Za-z0-9_-]{11})").find(url)?.let { return it.groupValues[1] }
        Regex("youtu\\.be/([A-Za-z0-9_-]{11})").find(url)?.let { return it.groupValues[1] }
        return ""
    }

    /**
     * True when YouTube itself refused this network, rather than the app failing: it answers
     * anonymous playback with "Sign in to confirm that you're not a bot" from addresses it does
     * not trust. The screen says that in his words instead of a generic failure.
     */
    fun isNetworkRefusal(reason: String): Boolean =
        reason.contains("SignInConfirmNotBot") ||
            reason.contains("LOGIN_REQUIRED") ||
            // YouTube answers a refused address with a block page instead of JSON, or with a
            // plain 403/429 on the player endpoint. That is the network, not the app.
            reason.contains("Got HTML document, expected JSON response") ||
            reason.contains("HTTP 403") ||
            reason.contains("HTTP 429") ||
            reason.contains("code: 403") ||
            reason.contains("code: 429")

    /** The first few frames of a failure, so a broken YouTube can be traced from the log alone. */
    private fun where(e: Throwable): String =
        e.stackTrace.take(6).joinToString(" <- ") {
            it.className.substringAfterLast('.') + "." + it.methodName + ":" + it.lineNumber
        }

    /** A stream that already carries picture and sound, so it needs no merging. */
    private fun pickProgressive(streams: List<VideoStream>): VideoStream? =
        streams.filter { it.isUrl && it.url != null }
            .maxByOrNull { height(it.resolution) }

    private fun pickVideoOnly(streams: List<VideoStream>): VideoStream? =
        streams.filter { it.isUrl && it.url != null }
            .maxByOrNull { height(it.resolution) }

    private fun pickAudio(streams: List<AudioStream>): AudioStream? =
        streams.filter { it.isUrl && it.url != null }
            .maxByOrNull { it.averageBitrate }

    /** "720p60" -> 720, so the best picture wins whatever the suffix is. */
    private fun height(resolution: String?): Int =
        resolution?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0
}
