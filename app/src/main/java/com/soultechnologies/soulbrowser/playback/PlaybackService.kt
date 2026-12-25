package com.soultechnologies.soulbrowser.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.soultechnologies.soulbrowser.R

/**
 * Keeps a page's sound alive while the phone is doing something else.
 *
 * A WebView stops being reliable once the app leaves the screen, so the page's playback is held
 * up by a foreground service with a media session: the system keeps the process, the notification
 * carries play and pause, and the lock screen shows what is playing. It exists only while
 * something is actually playing - it is started when sound starts and stopped the moment it ends,
 * so it costs nothing the rest of the time.
 */
class PlaybackService : Service() {

    interface Controls {
        fun onPlayPause()
        fun onStopPlayback()
    }

    companion object {
        const val ACTION_START = "com.soultechnologies.soulbrowser.PLAYBACK_START"
        const val ACTION_UPDATE = "com.soultechnologies.soulbrowser.PLAYBACK_UPDATE"
        const val ACTION_STOP = "com.soultechnologies.soulbrowser.PLAYBACK_STOP"
        const val ACTION_TOGGLE = "com.soultechnologies.soulbrowser.PLAYBACK_TOGGLE"
        const val EXTRA_TITLE = "title"
        const val EXTRA_PAUSED = "paused"

        private const val CHANNEL = "playback"
        private const val NOTIFICATION_ID = 41

        /** The screen that owns the sound. Set while the browser is alive. */
        @Volatile
        var controls: Controls? = null

        /** True only while the service is actually up, so a background start is never attempted. */
        @Volatile
        var running: Boolean = false

        fun start(context: Context, title: String, paused: Boolean) {
            val intent = Intent(context, PlaybackService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_PAUSED, paused)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun update(context: Context, title: String, paused: Boolean) {
            if (!running) {
                start(context, title, paused)
                return
            }
            context.startService(Intent(context, PlaybackService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_PAUSED, paused)
            })
        }

        fun stop(context: Context) {
            if (!running) return
            context.startService(Intent(context, PlaybackService::class.java).apply {
                action = ACTION_STOP
            })
        }
    }

    private var session: MediaSession? = null
    private var title: String = ""
    private var paused: Boolean = false
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        session = MediaSession(this, "SoulBrowser").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    paused = false
                    controls?.onPlayPause()
                    publish()
                }

                override fun onPause() {
                    paused = true
                    controls?.onPlayPause()
                    publish()
                }

                override fun onStop() {
                    controls?.onStopPlayback()
                    stopSelf()
                }
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE -> {
                controls?.onPlayPause()
            }
            else -> {
                title = intent?.getStringExtra(EXTRA_TITLE) ?: title
                paused = intent?.getBooleanExtra(EXTRA_PAUSED, paused) ?: paused
            }
        }
        publish()
        return START_NOT_STICKY
    }

    private fun publish() {
        running = true
        // With the screen off the phone is free to sleep, and a page's sound sleeps with it.
        if (!paused) holdWakeLock() else releaseWakeLock()
        val notification = buildNotification()
        startForeground(NOTIFICATION_ID, notification)
        session?.apply {
            setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, getString(R.string.app_name))
                    .build()
            )
            setPlaybackState(
                PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_STOP)
                    .setState(
                        if (paused) PlaybackState.STATE_PAUSED else PlaybackState.STATE_PLAYING,
                        PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                        1f
                    )
                    .build()
            )
        }
    }

    private fun buildNotification(): Notification {
        val toggle = PendingIntent.getService(
            this,
            1,
            Intent(this, PlaybackService::class.java).setAction(ACTION_TOGGLE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this,
            2,
            Intent(this, PlaybackService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val open = PendingIntent.getActivity(
            this,
            3,
            packageManager.getLaunchIntentForPackage(packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title.ifBlank { getString(R.string.app_name) })
            .setContentText(getString(if (paused) R.string.playback_paused else R.string.playback_playing))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                Notification.Action.Builder(
                    null,
                    getString(if (paused) R.string.playback_play else R.string.playback_pause),
                    toggle
                ).build()
            )
            .addAction(Notification.Action.Builder(null, getString(R.string.playback_stop), stop).build())
            .setStyle(Notification.MediaStyle().setShowActionsInCompactView(0, 1))
        return builder.build()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL) != null) return
        val channel = NotificationChannel(
            CHANNEL,
            getString(R.string.playback_channel),
            NotificationManager.IMPORTANCE_LOW
        )
        channel.setShowBadge(false)
        manager.createNotificationChannel(channel)
    }

    private fun holdWakeLock() {
        if (wakeLock?.isHeld == true) return
        val power = getSystemService(PowerManager::class.java) ?: return
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SoulBrowser:playback").apply {
            setReferenceCounted(false)
            acquire(6 * 60 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (e: Throwable) {
            // A lock that is already gone is not a problem.
        }
        wakeLock = null
    }

    override fun onDestroy() {
        releaseWakeLock()
        running = false
        session?.isActive = false
        session?.release()
        session = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
