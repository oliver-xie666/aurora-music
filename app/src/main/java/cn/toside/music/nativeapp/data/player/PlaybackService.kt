package cn.toside.music.nativeapp.data.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.media.session.MediaButtonReceiver
import cn.toside.music.nativeapp.MainActivity
import cn.toside.music.nativeapp.R
import cn.toside.music.nativeapp.domain.model.PlayerStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class PlaybackService : Service() {

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.Main + serviceJob)
    private var mediaSession: MediaSessionCompat? = null
    private var isForeground = false

    override fun onCreate() {
        super.onCreate()
        val engine = PlaybackEngineHolder.peek()
        if (engine == null) {
            stopSelf()
            return
        }
        createChannel()
        mediaSession = MediaSessionCompat(this, SESSION_TAG).apply {
            setCallback(SessionCallback(engine))
            setActive(true)
        }
        serviceScope.launch {
            engine.state.collectLatest { state ->
                mediaSession?.let { session ->
                    session.setMetadata(buildMetadata(state))
                    session.setPlaybackState(buildPlaybackState(state))
                }
                syncNotification(state)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        MediaButtonReceiver.handleIntent(mediaSession, intent)
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        serviceScope.cancel()
        mediaSession?.apply {
            setActive(false)
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "播放控制",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "极光音乐后台播放控制"
            setShowBadge(false)
        }
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(channel)
    }

    private fun buildMetadata(state: EngineState): MediaMetadataCompat {
        val song = state.currentSong
        return MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, song?.name.orEmpty())
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, song?.singer.orEmpty())
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, song?.album.orEmpty())
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, state.durationMs)
            .build()
    }

    private fun buildPlaybackState(state: EngineState): PlaybackStateCompat {
        val sessionState = when (state.playerStatus) {
            PlayerStatus.PLAYING -> PlaybackStateCompat.STATE_PLAYING
            PlayerStatus.PAUSED -> PlaybackStateCompat.STATE_PAUSED
            PlayerStatus.PREPARING, PlayerStatus.BUFFERING -> PlaybackStateCompat.STATE_BUFFERING
            PlayerStatus.ERROR -> PlaybackStateCompat.STATE_ERROR
            PlayerStatus.STOPPED, PlayerStatus.IDLE -> PlaybackStateCompat.STATE_STOPPED
        }
        return PlaybackStateCompat.Builder()
            .setState(sessionState, state.currentPositionMs, 1f)
            .setActions(
                PlaybackStateCompat.ACTION_PLAY_PAUSE or
                    PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                    PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                    PlaybackStateCompat.ACTION_SEEK_TO
            )
            .build()
    }

    private fun syncNotification(state: EngineState) {
        if (state.currentSong == null || state.playerStatus == PlayerStatus.STOPPED ||
            state.playerStatus == PlayerStatus.IDLE
        ) {
            if (isForeground) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                isForeground = false
            }
            return
        }
        val notification = buildNotification(state)
        if (!isForeground) {
            startForeground(NOTIFICATION_ID, notification)
            isForeground = true
        } else {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(state: EngineState): Notification {
        val song = state.currentSong
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val previousIntent = mediaButtonIntent(PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS)
        val playPauseIntent = mediaButtonIntent(PlaybackStateCompat.ACTION_PLAY_PAUSE)
        val nextIntent = mediaButtonIntent(PlaybackStateCompat.ACTION_SKIP_TO_NEXT)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(song?.name.orEmpty())
            .setContentText(song?.singer.orEmpty())
            .setContentIntent(contentIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(state.isPlaying)
            .addAction(android.R.drawable.ic_media_previous, "上一首", previousIntent)
            .addAction(
                if (state.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (state.isPlaying) "暂停" else "播放",
                playPauseIntent
            )
            .addAction(android.R.drawable.ic_media_next, "下一首", nextIntent)
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(mediaSession?.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    private fun mediaButtonIntent(action: Long): PendingIntent {
        return MediaButtonReceiver.buildMediaButtonPendingIntent(this, action)
    }

    private inner class SessionCallback(private val engine: PlaybackEngine) : MediaSessionCompat.Callback() {
        override fun onPlay() {
            engine.togglePlayPause()
        }

        override fun onPause() {
            engine.togglePlayPause()
        }

        override fun onStop() {
            engine.stop()
            stopSelf()
        }

        override fun onSkipToNext() {
            engine.next()
        }

        override fun onSkipToPrevious() {
            engine.previous()
        }

        override fun onSeekTo(pos: Long) {
            engine.seekTo(pos)
        }
    }

    private companion object {
        const val SESSION_TAG = "AuroraMusicPlayback"
        const val CHANNEL_ID = "aurora_playback"
        const val NOTIFICATION_ID = 2026
    }
}
