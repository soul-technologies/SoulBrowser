package com.soultechnologies.soulbrowser.player

import android.content.Context
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * The player that lives outside the page.
 *
 * A page's own player is part of the page: it pauses when the page is hidden and there is nothing
 * a browser can do about that. This one is ours, so the sound keeps going when he leaves the app
 * or locks the screen, the lock screen has controls, and the same stream can be saved.
 *
 * It plays what it is handed: a caught stream from any site, or a stream the extractor resolved
 * for YouTube. HLS and DASH are played natively, so a playlist works without a browser.
 */
class PlayerService : MediaSessionService() {

    private var player: ExoPlayer? = null
    private var session: MediaSession? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_PLAY) prepare(intent)
        return super.onStartCommand(intent, flags, startId)
    }

    private fun prepare(intent: Intent) {
        val url = intent.getStringExtra(EXTRA_URL) ?: return
        val headers = HashMap<String, String>()
        intent.getStringExtra(EXTRA_REFERER)?.let { if (it.isNotEmpty()) headers["Referer"] = it }
        intent.getStringExtra(EXTRA_COOKIE)?.let { if (it.isNotEmpty()) headers["Cookie"] = it }
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(intent.getStringExtra(EXTRA_UA) ?: DEFAULT_UA)
            .setDefaultRequestProperties(headers)
            .setAllowCrossProtocolRedirects(true)
        val exo = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(http))
            .build()
            .apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(),
                    true
                )
                setHandleAudioBecomingNoisy(true)
            }
        val metadata = MediaMetadata.Builder()
            .setTitle(intent.getStringExtra(EXTRA_TITLE) ?: "")
            .build()
        val item = MediaItem.Builder().setUri(url).setMediaMetadata(metadata).build()
        val audioUrl = intent.getStringExtra(EXTRA_AUDIO_URL)
        if (!audioUrl.isNullOrEmpty()) {
            // YouTube gives picture and sound separately at the good qualities; the player can
            // play them as one, so the video he gets is the best one available, with sound.
            val factory = DefaultMediaSourceFactory(http)
            val video = factory.createMediaSource(item)
            val audioItem = MediaItem.Builder().setUri(audioUrl).setMediaMetadata(metadata).build()
            val audio = factory.createMediaSource(audioItem)
            exo.setMediaSource(MergingMediaSource(video, audio))
        } else {
            exo.setMediaItem(item)
        }
        exo.prepare()
        exo.playWhenReady = true
        session?.release()
        player?.release()
        player = exo
        session = MediaSession.Builder(this, exo).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val current = player
        if (current == null || !current.playWhenReady) stopSelf()
    }

    override fun onDestroy() {
        session?.release()
        session = null
        player?.release()
        player = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_PLAY = "com.soultechnologies.soulbrowser.PLAYER_PLAY"
        const val EXTRA_URL = "url"
        const val EXTRA_TITLE = "title"
        const val EXTRA_REFERER = "referer"
        const val EXTRA_COOKIE = "cookie"
        const val EXTRA_UA = "ua"
        const val EXTRA_AUDIO_URL = "audio_url"

        const val DEFAULT_UA = "Mozilla/5.0 (Linux; Android 10; Redmi Note 7) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

        /** Hands a stream to the player and starts it. Called while the browser is on screen. */
        fun play(
            context: Context,
            url: String,
            title: String?,
            referer: String?,
            cookie: String?,
            userAgent: String?,
            audioUrl: String? = null
        ) {
            val intent = Intent(context, PlayerService::class.java).apply {
                action = ACTION_PLAY
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_REFERER, referer)
                putExtra(EXTRA_COOKIE, cookie)
                putExtra(EXTRA_UA, userAgent)
                putExtra(EXTRA_AUDIO_URL, audioUrl)
            }
            context.startService(intent)
        }
    }
}
