package cn.toside.music.nativeapp.data.player

import android.content.Context
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import cn.toside.music.nativeapp.data.repository.DebugLogStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * 基于 Media3 ExoPlayer 的音频播放内核。
 *
 * 与旧版 MediaPlayer 实现的关键差别：播放器实例全程复用，切歌只替换 MediaItem，
 * 不再 release/新建实例、重建解码器与网络连接。这是「切歌一顿、播放暂停迟滞」的根因修复，
 * 也与 Aurora Music 使用的 track-player（同为 ExoPlayer 内核）行为一致。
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

    private val scope = CoroutineScope(Dispatchers.Main)
    private var player: ExoPlayer? = null
    private var tickJob: Job? = null
    private var prepareTimeoutJob: Job? = null
    private var currentUrl: String? = null
    private var isPrepared = false

    /** 复用同一个 ExoPlayer 实例；只有真正释放时才重建。 */
    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }
        // 复用连接池，二次起播无需重新握手，切歌更快。
        val httpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            // 各平台 CDN 会校验来源：缺 Referer/UA 时直链直接 403（QQ 的 ws.stream.qqmusic 尤其严格）。
            .addInterceptor { chain ->
                val origin = chain.request()
                val host = origin.url.host.lowercase()
                val referer = when {
                    host.contains("qq.com") || host.contains("qqmusic") -> "https://y.qq.com/"
                    host.contains("kugou") -> "https://www.kugou.com/"
                    host.contains("kuwo") -> "https://www.kuwo.cn/"
                    host.contains("163.com") || host.contains("126.net") -> "https://music.163.com/"
                    host.contains("migu") -> "https://music.migu.cn/"
                    else -> null
                }
                val builder = origin.newBuilder()
                if (origin.header("User-Agent") == null) builder.header("User-Agent", DESKTOP_UA)
                if (referer != null && origin.header("Referer") == null) builder.header("Referer", referer)
                chain.proceed(builder.build())
            }
            .build()
        // 在线直链走 OkHttp（要带 Referer/UA），本地文件与 content:// 走系统数据源。
        // 只用 OkHttpDataSource 会把 content:// 当成畸形 URL，本地播放直接失败。
        val dataSourceFactory = DefaultDataSource.Factory(
            context,
            OkHttpDataSource.Factory(httpClient)
        )
        // 缩短起播所需缓冲，兼顾瞬时起播与弱网抗抖动。
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 15_000,
                /* maxBufferMs = */ 50_000,
                /* bufferForPlaybackMs = */ 1_500,
                /* bufferForPlaybackAfterRebufferMs = */ 3_000
            )
            .build()
        val exo = ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setLoadControl(loadControl)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                /* handleAudioFocus = */ false
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
        exo.addListener(listener)
        player = exo
        return exo
    }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    if (!isPrepared) onStateChanged(PlayerState.PREPARING)
                    else onStateChanged(PlayerState.BUFFERING)
                }
                Player.STATE_READY -> {
                    isPrepared = true
                    cancelPrepareTimeout()
                    val duration = player?.duration?.coerceAtLeast(0L) ?: 0L
                    Log.i("AURORA_PLAYER", "✔ ExoPlayer ready. duration=${duration}ms")
                    DebugLogStore.add("PLAYER", "播放器准备完成，duration=${duration}ms")
                    onStateChanged(if (player?.playWhenReady == true) PlayerState.PLAYING else PlayerState.PAUSED)
                    startTick()
                }
                Player.STATE_ENDED -> {
                    Log.i("AURORA_PLAYER", "⏹ Playback ended")
                    stopTick()
                    cancelPrepareTimeout()
                    isPrepared = false
                    onStateChanged(PlayerState.STOPPED)
                    onCompleted()
                }
                Player.STATE_IDLE -> Unit
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                onStateChanged(PlayerState.PLAYING)
                startTick()
            } else if (isPrepared) {
                onStateChanged(PlayerState.PAUSED)
                stopTick()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.e("AURORA_PLAYER", "✖ ExoPlayer error: ${error.errorCodeName} ${error.message}", error)
            DebugLogStore.add("PLAYER", "播放错误 ${error.errorCodeName}: ${error.message}")
            stopTick()
            cancelPrepareTimeout()
            isPrepared = false
            onStateChanged(PlayerState.ERROR)
            onError(humanize(error))
        }
    }

    private fun humanize(error: PlaybackException): String = when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "音频地址返回异常状态码"
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "音频地址不存在"
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "网络连接失败"
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED -> "该音频格式无法解码"
        else -> "播放异常 ${error.errorCodeName}"
    }

    /** 切歌入口：只替换媒体项，实例与连接池全部复用。 */
    @Synchronized
    fun play(url: String) {
        val exo = try {
            ensurePlayer()
        } catch (error: Throwable) {
            Log.e("AURORA_PLAYER", "✖ 创建播放器失败", error)
            onStateChanged(PlayerState.ERROR)
            onError("播放器初始化失败: ${error.message}")
            return
        }
        stopTick()
        isPrepared = false
        currentUrl = url
        onStateChanged(PlayerState.PREPARING)
        Log.i("AURORA_PLAYER", "▶ Playing: ${url.substringBefore('?')}")
        DebugLogStore.add("PLAYER", "开始加载音频流；host=${runCatching { java.net.URI(url).host }.getOrNull() ?: "未知"}")
        startPrepareTimeout()

        try {
            exo.setMediaItem(MediaItem.fromUri(url))
            exo.prepare()
            exo.playWhenReady = true
        } catch (error: Throwable) {
            Log.e("AURORA_PLAYER", "✖ 设置播放源失败", error)
            DebugLogStore.add("PLAYER", "设置播放源失败：${error::class.java.simpleName}: ${error.message}")
            isPrepared = false
            onStateChanged(PlayerState.ERROR)
            onError("无法载入音频流: ${error.message}")
        }
    }

    @Synchronized
    fun pause() {
        runCatching {
            // 即使在准备阶段也接受暂停意图：ExoPlayer 会记住 playWhenReady=false。
            player?.pause()
            Log.i("AURORA_PLAYER", "⏸ Paused")
        }.onFailure { Log.w("AURORA_PLAYER", "pause error", it) }
    }

    @Synchronized
    fun resume() {
        runCatching {
            val exo = player ?: return
            if (!exo.isPlaying) exo.play()
            Log.i("AURORA_PLAYER", "▶ Resumed")
        }.onFailure { Log.w("AURORA_PLAYER", "resume error", it) }
    }

    @Synchronized
    fun seekTo(positionMs: Long) {
        runCatching {
            val exo = player ?: return
            val duration = exo.duration.coerceAtLeast(0L)
            val clamped = if (duration > 0) positionMs.coerceIn(0L, duration) else positionMs.coerceAtLeast(0L)
            Log.i("AURORA_PLAYER", "⏩ Seek to $clamped ms / $duration ms")
            exo.seekTo(clamped)
            onProgress(clamped, duration)
        }.onFailure { Log.w("AURORA_PLAYER", "seekTo error", it) }
    }

    /** 停止播放但保留播放器实例，下次起播可省去初始化开销。 */
    @Synchronized
    fun stop() {
        stopTick()
        cancelPrepareTimeout()
        runCatching {
            player?.let {
                it.stop()
                it.clearMediaItems()
            }
        }
        currentUrl = null
        isPrepared = false
        onStateChanged(PlayerState.STOPPED)
    }

    fun release() {
        stop()
        runCatching {
            player?.removeListener(listener)
            player?.release()
        }
        player = null
    }

    private fun startTick() {
        if (tickJob?.isActive == true) return
        tickJob = scope.launch {
            while (isActive) {
                runCatching {
                    val exo = player
                    if (exo != null && exo.isPlaying) {
                        onProgress(
                            exo.currentPosition.coerceAtLeast(0L),
                            exo.duration.coerceAtLeast(0L)
                        )
                    }
                }
                delay(200)
            }
        }
    }

    private fun stopTick() {
        tickJob?.cancel()
        tickJob = null
    }

    /** 准备阶段最长 25 秒，超时即报错，避免界面永久停在加载中。 */
    private fun startPrepareTimeout() {
        cancelPrepareTimeout()
        prepareTimeoutJob = scope.launch {
            delay(PREPARE_TIMEOUT_MS)
            if (isPrepared) return@launch
            Log.e("AURORA_PLAYER", "✖ Prepare timeout for ${currentUrl?.substringBefore('?')}")
            DebugLogStore.add("PLAYER", "播放准备超时（${PREPARE_TIMEOUT_MS / 1000} 秒未返回音频数据）")
            onStateChanged(PlayerState.ERROR)
            onError("音频流加载超时，请重试或切换音源")
        }
    }

    private fun cancelPrepareTimeout() {
        prepareTimeoutJob?.cancel()
        prepareTimeoutJob = null
    }

    fun isPlaying(): Boolean = runCatching { player?.isPlaying == true }.getOrDefault(false)

    private companion object {
        const val PREPARE_TIMEOUT_MS = 25_000L

        /** 与音源脚本一致的桌面浏览器 UA，平台 CDN 按客户端分流时不会拒绝。 */
        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/69.0.3497.100 Safari/537.36"
    }
}
