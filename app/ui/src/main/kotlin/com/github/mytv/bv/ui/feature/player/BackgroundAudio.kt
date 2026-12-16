package com.github.mytv.bv.ui.feature.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.github.mytv.bv.appui.R
import com.github.mytv.bv.player.AbstractVideoPlayer
import com.github.mytv.bv.ui.MainActivity
import io.github.oshai.kotlinlogging.KotlinLogging

private val logger = KotlinLogging.logger("BackgroundAudio")

/**
 * 后台听：播放页注册当前播放器，前台服务持有 MediaSession 与媒体通知。
 * 开启后切后台 / 熄屏仍继续输出音频，通知栏与锁屏提供播放、暂停与进度控制。
 */
internal object BackgroundAudio {
    private var service: BackgroundAudioService? = null

    @Volatile
    private var player: AbstractVideoPlayer? = null

    @Volatile
    var title: String = ""
        private set

    @Volatile
    var subtitle: String = ""
        private set

    @Volatile
    var positionMs: Long = 0L
        private set

    @Volatile
    var durationMs: Long = 0L
        private set

    @Volatile
    var playing: Boolean = false
        private set

    fun attach(context: Context, player: AbstractVideoPlayer) {
        this.player = player
        val app = context.applicationContext
        if (service == null) {
            runCatching {
                ContextCompat.startForegroundService(
                    app,
                    Intent(app, BackgroundAudioService::class.java),
                )
            }.onFailure { logger.warn(it) { "Start background audio service failed" } }
        } else {
            service?.refresh(forceNotification = true)
        }
    }

    fun detach(context: Context, player: AbstractVideoPlayer) {
        if (this.player !== player) return
        this.player = null
        playing = false
        positionMs = 0L
        durationMs = 0L
        val app = context.applicationContext
        runCatching { app.stopService(Intent(app, BackgroundAudioService::class.java)) }
    }

    fun updateMetadata(title: String, subtitle: String) {
        if (this.title == title && this.subtitle == subtitle) return
        this.title = title
        this.subtitle = subtitle
        service?.refresh(forceNotification = true)
    }

    fun updatePlayback(playing: Boolean, positionMs: Long, durationMs: Long) {
        this.playing = playing
        this.positionMs = positionMs
        this.durationMs = durationMs
        service?.refresh(forceNotification = false)
    }

    internal fun onServiceStarted(service: BackgroundAudioService) {
        this.service = service
        service.refresh(forceNotification = true)
    }

    internal fun onServiceDestroyed(service: BackgroundAudioService) {
        if (this.service === service) this.service = null
    }

    internal fun requestToggle() {
        val player = player ?: return
        if (player.isPlaying) requestPause() else requestResume()
    }

    internal fun requestResume() {
        val player = player ?: return
        player.start()
        playing = true
        service?.refresh(forceNotification = true)
    }

    internal fun requestPause() {
        val player = player ?: return
        player.pause()
        playing = false
        service?.refresh(forceNotification = true)
    }

    internal fun requestSeekTo(positionMs: Long) {
        val player = player ?: return
        player.seekTo(positionMs.coerceAtLeast(0L))
        this.positionMs = positionMs.coerceAtLeast(0L)
        service?.refresh(forceNotification = false)
    }
}

/**
 * 后台听前台服务：维持 MediaSession（媒体按键 / 锁屏控制）与 MediaStyle 通知，
 * 并持有部分唤醒锁，保证熄屏后音频与网络读取不被挂起。
 */
class BackgroundAudioService : Service() {
    private companion object {
        const val CHANNEL_ID = "bv_background_audio"
        const val NOTIFICATION_ID = 0xBA01
        const val ACTION_PLAY = ".action.BACKGROUND_AUDIO_PLAY"
        const val ACTION_PAUSE = ".action.BACKGROUND_AUDIO_PAUSE"
        const val ACTION_TOGGLE = ".action.BACKGROUND_AUDIO_TOGGLE"
    }

    private var mediaSession: MediaSession? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var foregroundStarted = false
    private var notifiedPlaying: Boolean? = null
    private var notifiedTitle: String? = null
    private var notifiedSubtitle: String? = null
    private var notifiedDuration: Long? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        wakeLock = getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:background_audio")
            ?.apply { setReferenceCounted(false) }
        createSession()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            packageName + ACTION_TOGGLE -> BackgroundAudio.requestToggle()
            packageName + ACTION_PLAY -> BackgroundAudio.requestResume()
            packageName + ACTION_PAUSE -> BackgroundAudio.requestPause()
        }
        BackgroundAudio.onServiceStarted(this)
        ensureForeground()
        refresh(forceNotification = true)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        mediaSession?.let {
            it.isActive = false
            it.release()
        }
        mediaSession = null
        if (foregroundStarted) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
            foregroundStarted = false
        }
        BackgroundAudio.onServiceDestroyed(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        BackgroundAudio.requestPause()
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.settings_play_background_audio_channel),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.settings_play_background_audio_channel_desc)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        runCatching { manager.createNotificationChannel(channel) }
    }

    private fun createSession() {
        val session = MediaSession(this, "BvBackgroundAudio")
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() {
                BackgroundAudio.requestResume()
            }

            override fun onPause() {
                BackgroundAudio.requestPause()
            }

            override fun onStop() {
                BackgroundAudio.requestPause()
            }

            override fun onSeekTo(pos: Long) {
                BackgroundAudio.requestSeekTo(pos)
            }
        }, Handler(Looper.getMainLooper()))
        session.setSessionActivity(contentIntent())
        session.isActive = true
        mediaSession = session
    }

    private fun ensureForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        foregroundStarted = true
        notifiedPlaying = BackgroundAudio.playing
        notifiedTitle = BackgroundAudio.title
        notifiedSubtitle = BackgroundAudio.subtitle
        notifiedDuration = BackgroundAudio.durationMs
    }

    internal fun refresh(forceNotification: Boolean) {
        val playing = BackgroundAudio.playing
        val position = BackgroundAudio.positionMs
        val duration = BackgroundAudio.durationMs
        val title = BackgroundAudio.title
        val subtitle = BackgroundAudio.subtitle

        updateSession(playing, position, duration, title, subtitle)
        updateWakeLock(playing)

        val notificationChanged = forceNotification ||
            notifiedPlaying != playing ||
            notifiedTitle != title ||
            notifiedSubtitle != subtitle ||
            notifiedDuration != duration
        if (!notificationChanged || !foregroundStarted) return
        val manager = getSystemService(NotificationManager::class.java)
        runCatching { manager?.notify(NOTIFICATION_ID, buildNotification()) }
        notifiedPlaying = playing
        notifiedTitle = title
        notifiedSubtitle = subtitle
        notifiedDuration = duration
    }

    private fun updateSession(
        playing: Boolean,
        positionMs: Long,
        durationMs: Long,
        title: String,
        subtitle: String,
    ) {
        val session = mediaSession ?: return
        val state = if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        val actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SEEK_TO
        val playbackState = PlaybackState.Builder()
            .setActions(actions)
            .setState(
                state,
                positionMs.coerceAtLeast(0L),
                if (playing) 1f else 0f,
                SystemClock.elapsedRealtime(),
            )
            .build()
        session.setPlaybackState(playbackState)
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(
                    MediaMetadata.METADATA_KEY_TITLE,
                    title.ifBlank { getString(R.string.settings_play_background_audio) },
                )
                .putString(MediaMetadata.METADATA_KEY_ARTIST, subtitle)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs.coerceAtLeast(0L))
                .build()
        )
    }

    private fun updateWakeLock(playing: Boolean) {
        val lock = wakeLock ?: return
        runCatching {
            if (playing) {
                if (!lock.isHeld) lock.acquire(6 * 60 * 60 * 1000L)
            } else if (lock.isHeld) {
                lock.release()
            }
        }.onFailure { logger.warn(it) { "Update background audio wake lock failed" } }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { lock ->
            runCatching { if (lock.isHeld) lock.release() }
        }
    }

    private fun contentIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun servicePendingIntent(requestCode: Int, action: String): PendingIntent =
        PendingIntent.getService(
            this,
            requestCode,
            Intent(this, BackgroundAudioService::class.java).setAction(packageName + action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun buildNotification(): Notification {
        val playing = BackgroundAudio.playing
        val title = BackgroundAudio.title.ifBlank {
            getString(R.string.settings_play_background_audio)
        }
        val subtitle = BackgroundAudio.subtitle
        val toggleIcon = if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val toggleLabel = getString(
            if (playing) R.string.settings_play_background_audio_pause
            else R.string.settings_play_background_audio_play
        )
        val toggleIntent = servicePendingIntent(
            requestCode = if (playing) 2 else 1,
            action = if (playing) ACTION_PAUSE else ACTION_PLAY,
        )
        val toggleAction = Notification.Action.Builder(
            Icon.createWithResource(this, toggleIcon),
            toggleLabel,
            toggleIntent,
        ).build()
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val style = Notification.MediaStyle()
            .setMediaSession(mediaSession?.sessionToken)
            .setShowActionsInCompactView(0)
        builder
            .setSmallIcon(R.drawable.ic_audiotrack_24)
            .setContentTitle(title)
            .setContentIntent(contentIntent())
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(true)
            .setStyle(style)
            .addAction(toggleAction)
        if (subtitle.isNotBlank()) builder.setContentText(subtitle)
        return builder.build()
    }
}
