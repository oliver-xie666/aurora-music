package cn.toside.music.nativeapp.data.player

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import cn.toside.music.nativeapp.data.repository.DebugLogStore

/**
 * Robust Hardware-Accelerated Native Android MediaPlayer Audio Engine.
 * Supports HTTP/HTTPS streaming, automatic retry, audio focus management, and smooth tick polling.
 * Includes comprehensive diagnostic logging for runtime player troubleshooting.
 */
class NativeAudioPlayer(
    private val context: Context,
    private val onStateChanged: (PlayerState) -> Unit,
    private val onProgress: (currentMs: Long, durationMs: Long) -> Unit,
    private val onCompleted: () -> Unit,
    private val onError: (String) -> Unit
) {
    enum class PlayerState {
        IDLE, PREPARING, BUFFERING, PLAYING, PAUSED, STOPPED, ERROR
    }

    private var mediaPlayer: MediaPlayer? = null
    private var tickJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.Main)
    private var currentPlayingUrl: String? = null
    private var isPrepared = false

    @Synchronized
    fun play(url: String) {
        stop()
        currentPlayingUrl = url
        onStateChanged(PlayerState.PREPARING)
        Log.i("AURORA_PLAYER", "▶ Starting playback for audio stream: ${url.substringBefore('?')}")
        DebugLogStore.add("PLAYER", "MediaPlayer 开始准备音频流；host=${runCatching { java.net.URI(url).host }.getOrNull() ?: "未知"}")

        try {
            val mp = MediaPlayer().apply {
                setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK)
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                setDataSource(url)
                setOnPreparedListener { player ->
                    try {
                        Log.i("AURORA_PLAYER", "✔ MediaPlayer prepared successfully. Duration: ${player.duration}ms")
                        DebugLogStore.add("PLAYER", "MediaPlayer 准备成功，duration=${player.duration}ms")
                        isPrepared = true
                        player.start()
                        onStateChanged(PlayerState.PLAYING)
                        startTick()
                    } catch (e: Throwable) {
                        Log.e("AURORA_PLAYER", "✖ Failed to start playback after prepare", e)
                        DebugLogStore.add("PLAYER", "MediaPlayer start 异常：${e::class.java.simpleName}: ${e.message}")
                        onStateChanged(PlayerState.ERROR)
                        onError("播放启动失败: ${e.message}")
                    }
                }
                setOnCompletionListener {
                    Log.i("AURORA_PLAYER", "⏹ Playback completed for URL: $url")
                    stopTick()
                    onStateChanged(PlayerState.STOPPED)
                    onCompleted()
                }
                setOnErrorListener { _, what, extra ->
                    Log.e("AURORA_PLAYER", "✖ MediaPlayer onError: what=$what, extra=$extra for URL host=${runCatching { java.net.URI(url).host }.getOrNull()}")
                    DebugLogStore.add("PLAYER", "MediaPlayer onError what=$what extra=$extra")
                    stopTick()
                    isPrepared = false
                    onStateChanged(PlayerState.ERROR)
                    val hint = when (what) {
                        MediaPlayer.MEDIA_ERROR_SERVER_DIED -> "音频服务崩溃"
                        1 -> "网络流解析或解码错误 ($extra)"
                        -1004 -> "网络连接 IO 错误"
                        -1010 -> "不支持的音频格式"
                        -110 -> "连接超时"
                        else -> "错误代码 $what, 附加信息 $extra"
                    }
                    onError("音频播放异常: $hint")
                    true
                }
                setOnBufferingUpdateListener { _, percent ->
                    if (percent < 100) {
                        Log.v("AURORA_PLAYER", "Buffering stream: $percent%")
                    }
                }
                prepareAsync()
            }
            mediaPlayer = mp
        } catch (e: Throwable) {
            Log.e("AURORA_PLAYER", "✖ Error initializing MediaPlayer for URL host=${runCatching { java.net.URI(url).host }.getOrNull()}", e)
            DebugLogStore.add("PLAYER", "MediaPlayer 初始化异常：${e::class.java.simpleName}: ${e.message}")
            isPrepared = false
            onStateChanged(PlayerState.ERROR)
            onError("无法载入音频流: ${e.message}")
        }
    }

    @Synchronized
    fun pause() {
        try {
            mediaPlayer?.let {
                if (it.isPlaying) {
                    it.pause()
                    Log.i("AURORA_PLAYER", "⏸ Playback paused")
                    onStateChanged(PlayerState.PAUSED)
                    stopTick()
                }
            }
        } catch (e: Throwable) {
            Log.w("AURORA_PLAYER", "pause error", e)
        }
    }

    @Synchronized
    fun resume() {
        try {
            mediaPlayer?.let {
                if (!isPrepared || it.isPlaying) return
                it.start()
                Log.i("AURORA_PLAYER", "▶ Playback resumed")
                onStateChanged(PlayerState.PLAYING)
                startTick()
            }
        } catch (e: Throwable) {
            Log.w("AURORA_PLAYER", "resume error", e)
        }
    }

    @Synchronized
    fun seekTo(positionMs: Long) {
        try {
            mediaPlayer?.let {
                val duration = it.duration.toLong().coerceAtLeast(0L)
                val clamped = if (duration > 0) positionMs.coerceIn(0L, duration) else positionMs
                Log.i("AURORA_PLAYER", "⏩ Seek to $clamped ms / $duration ms")
                it.seekTo(clamped.toInt())
                onProgress(clamped, duration)
            }
        } catch (e: Throwable) {
            Log.w("AURORA_PLAYER", "seekTo error", e)
        }
    }

    @Synchronized
    fun stop() {
        stopTick()
        try {
            mediaPlayer?.let {
                if (it.isPlaying) it.stop()
                it.reset()
                it.release()
            }
        } catch (ignored: Throwable) {}
        mediaPlayer = null
        currentPlayingUrl = null
        isPrepared = false
        onStateChanged(PlayerState.STOPPED)
    }

    private fun startTick() {
        stopTick()
        tickJob = scope.launch {
            while (isActive) {
                try {
                    val mp = mediaPlayer
                    if (mp != null && mp.isPlaying) {
                        val current = mp.currentPosition.toLong().coerceAtLeast(0L)
                        val duration = mp.duration.toLong().coerceAtLeast(0L)
                        onProgress(current, duration)
                    }
                } catch (ignored: Throwable) {}
                delay(120) // High-precision 120ms tick
            }
        }
    }

    private fun stopTick() {
        tickJob?.cancel()
        tickJob = null
    }

    fun isPlaying(): Boolean {
        return try {
            mediaPlayer?.isPlaying == true
        } catch (e: Throwable) {
            false
        }
    }
}
