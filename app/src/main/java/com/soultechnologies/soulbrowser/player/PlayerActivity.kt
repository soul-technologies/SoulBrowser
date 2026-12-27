package com.soultechnologies.soulbrowser.player

import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.Context
import com.soultechnologies.soulbrowser.ui.YoutubeActivity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.PlayerView
import com.google.common.util.concurrent.ListenableFuture
import com.soultechnologies.soulbrowser.R
import com.soultechnologies.soulbrowser.downloads.Downloads
import com.soultechnologies.soulbrowser.media.MediaCatcher

/**
 * Our player, on top of the browser.
 *
 * It is handed one stream - caught from a page, or resolved for a YouTube video - and plays it
 * itself. That is why the background playback, the lock screen, the mini player, the small screen
 * and the download are real here: there is no web page deciding to pause.
 *
 * When it cannot play, it says so in one line and offers the way back to the page. A dead screen
 * is never the answer.
 */
class PlayerActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_URL = "url"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_REFERER = "referer"
        private const val EXTRA_PAGE = "page"
        private const val EXTRA_AUDIO = "audio"
        private const val EXTRA_EMPTY = "empty"

        /** Opens the player screen with nothing playing, so the feature can be found from the menu. */
        fun emptyIntent(context: Context): Intent =
            Intent(context, PlayerActivity::class.java).apply {
                putExtra(EXTRA_EMPTY, true)
            }

        fun intent(
            context: Context,
            url: String,
            title: String?,
            referer: String?,
            pageUrl: String?,
            audioUrl: String? = null
        ): Intent = Intent(context, PlayerActivity::class.java).apply {
            putExtra(EXTRA_URL, url)
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_REFERER, referer)
            putExtra(EXTRA_PAGE, pageUrl)
            putExtra(EXTRA_AUDIO, audioUrl)
        }
    }

    private lateinit var playerView: PlayerView
    private lateinit var titleView: TextView
    private lateinit var errorPanel: View
    private lateinit var errorText: TextView
    private lateinit var audioOnlyView: TextView

    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var audioOnly = false
    private var streamUrl = ""
    private var pageUrl = ""
    private var streamTitle = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra(EXTRA_EMPTY, false)) {
            showNothingPlaying()
            return
        }
        setContentView(R.layout.activity_player)
        playerView = findViewById(R.id.playerView)
        titleView = findViewById(R.id.playerTitle)
        errorPanel = findViewById(R.id.playerError)
        errorText = findViewById(R.id.playerErrorText)
        audioOnlyView = findViewById(R.id.playerAudioOnly)

        streamUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
        pageUrl = intent.getStringExtra(EXTRA_PAGE).orEmpty()
        streamTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        titleView.text = streamTitle.ifBlank { getString(R.string.app_name) }

        findViewById<TextView>(R.id.playerClose).setOnClickListener { finish() }
        findViewById<TextView>(R.id.playerPip).setOnClickListener { enterPip() }
        findViewById<TextView>(R.id.playerDownload).setOnClickListener { download() }
        audioOnlyView.setOnClickListener { toggleAudioOnly() }
        findViewById<TextView>(R.id.playerErrorBrowser).setOnClickListener { openInBrowser() }
        findViewById<TextView>(R.id.playerErrorRetry).setOnClickListener {
            errorPanel.visibility = View.GONE
            start()
            connect()
        }

        if (streamUrl.isBlank()) {
            fail(getString(R.string.player_no_stream))
            return
        }
        start()
        connect()
    }

    /**
     * The screen the menu opens: what is playing, or that nothing is, and the way to the YouTube
     * screen. Before this the player could only be reached from a page that had asked for media,
     * which is a rule nobody should have to know.
     */
    private fun showNothingPlaying() {
        setContentView(R.layout.activity_player_empty)
        val playing = PlayerService.currentTitle
        val something = PlayerService.running && !PlayerService.currentUrl.isNullOrBlank()
        findViewById<TextView>(R.id.emptyMessage).text =
            if (something && !playing.isNullOrBlank()) {
                getString(R.string.player_now_playing, playing)
            } else {
                getString(R.string.player_nothing_playing)
            }
        findViewById<TextView>(R.id.emptyOpen).apply {
            visibility = if (something) View.VISIBLE else View.GONE
            setOnClickListener {
                val url = PlayerService.currentUrl ?: return@setOnClickListener
                startActivity(
                    PlayerActivity.intent(
                        this@PlayerActivity,
                        url,
                        PlayerService.currentTitle,
                        PlayerService.currentReferer,
                        PlayerService.currentReferer,
                        PlayerService.currentAudio
                    )
                )
            }
        }
        findViewById<TextView>(R.id.emptyYoutube).setOnClickListener {
            startActivity(Intent(this, YoutubeActivity::class.java))
        }
        findViewById<TextView>(R.id.emptyClose).setOnClickListener { finish() }
    }

    private fun start() {
        PlayerService.play(
            this,
            streamUrl,
            streamTitle,
            intent.getStringExtra(EXTRA_REFERER) ?: pageUrl.ifBlank { null },
            android.webkit.CookieManager.getInstance().getCookie(streamUrl),
            PlayerService.DEFAULT_UA,
            intent.getStringExtra(EXTRA_AUDIO)
        )
    }

    private fun connect() {
        // Retry builds a new controller: the old future has to be released, or every retry
        // leaves a connection to the service behind.
        playerView.player = null
        controller = null
        future?.let { MediaController.releaseFuture(it) }
        future = null
        val token = SessionToken(this, ComponentName(this, PlayerService::class.java))
        val pending = MediaController.Builder(this, token).buildAsync()
        future = pending
        pending.addListener({
            try {
                val c = pending.get()
                controller = c
                playerView.player = c
                c.addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        fail(getString(R.string.player_cannot_play))
                    }
                })
                applyAudioOnly()
            } catch (e: Throwable) {
                fail(getString(R.string.player_cannot_play))
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun toggleAudioOnly() {
        audioOnly = !audioOnly
        applyAudioOnly()
    }

    private fun applyAudioOnly() {
        val c = controller ?: return
        c.trackSelectionParameters = c.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, audioOnly)
            .build()
        audioOnlyView.text = getString(
            if (audioOnly) R.string.player_audio_only_on else R.string.player_audio_only_off
        )
    }

    private fun download() {
        if (streamUrl.isBlank()) return
        val id = Downloads.enqueue(
            this,
            streamUrl,
            PlayerService.DEFAULT_UA,
            null,
            null,
            pageUrl.ifBlank { null }
        )
        android.widget.Toast.makeText(
            this,
            if (id != null) R.string.download_started else R.string.download_failed_retry,
            android.widget.Toast.LENGTH_SHORT
        ).show()
    }

    private fun enterPip() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            enterPictureInPictureMode(
                PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()
            )
        } catch (e: Throwable) {
            // A phone that cannot do picture in picture stays as it is.
        }
    }

    /** Back to the page, where the site's own player still works. */
    private fun openInBrowser() {
        val target = pageUrl.ifBlank { streamUrl }
        if (target.isBlank()) return
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
            setClassName(packageName, "com.soultechnologies.soulbrowser.ui.MainActivity")
        })
        finish()
    }

    private fun fail(message: String) {
        errorText.text = message
        errorPanel.visibility = View.VISIBLE
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!audioOnly && controller?.isPlaying == true) enterPip()
    }

    override fun onDestroy() {
        if (::playerView.isInitialized) playerView.player = null
        future?.let { MediaController.releaseFuture(it) }
        future = null
        controller = null
        super.onDestroy()
    }
}
