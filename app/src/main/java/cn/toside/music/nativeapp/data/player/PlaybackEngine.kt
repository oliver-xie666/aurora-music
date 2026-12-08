package cn.toside.music.nativeapp.data.player

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import cn.toside.music.nativeapp.data.repository.DebugLogStore
import cn.toside.music.nativeapp.data.repository.SourceRepository
import cn.toside.music.nativeapp.domain.model.PlayMode
import cn.toside.music.nativeapp.domain.model.PlayerStatus
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.domain.model.SourceType
import cn.toside.music.nativeapp.domain.player.PlaybackQueueManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EngineState(
    val currentSong: SongItem? = null,
    val queue: List<SongItem> = emptyList(),
    val currentIndex: Int = -1,
    val playerStatus: PlayerStatus = PlayerStatus.IDLE,
    val playMode: PlayMode = PlayMode.LIST_LOOP,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val lyrics: List<cn.toside.music.nativeapp.domain.model.LyricLine> = emptyList(),
    val errorMessage: String? = null
) {
    val isPlaying: Boolean
        get() = playerStatus == PlayerStatus.PLAYING

    val isBuffering: Boolean
        get() = playerStatus == PlayerStatus.BUFFERING || playerStatus == PlayerStatus.PREPARING
}

class PlaybackEngine(
    context: Context?,
    private val sourceRepository: SourceRepository,
    private val queueManager: PlaybackQueueManager = PlaybackQueueManager(),
    private val scope: CoroutineScope,
    private val preferredQuality: () -> String = { "320k" }
) {
    private val appContext = context?.applicationContext
    private val _state = MutableStateFlow(EngineState(playMode = queueManager.playMode))
    val state: StateFlow<EngineState> = _state.asStateFlow()

    private val _effects = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val effects: SharedFlow<String> = _effects.asSharedFlow()

    private var player: NativeAudioPlayer? = null
    private var playbackRequestId = 0L

    /** 当前正在进行的取链协程；切歌时取消，避免连点把旧请求堆在后台继续消耗音源额度。 */
    private var resolveJob: kotlinx.coroutines.Job? = null

    /** 播放失败后是否已经换源重试过，防止错误循环。 */
    private var playErrorRetried = false

    init {
        if (appContext != null) {
            player = NativeAudioPlayer(
                context = appContext,
                onStateChanged = { state -> onPlayerStateChanged(state) },
                onProgress = { current, duration -> onPlayerProgress(current, duration) },
                onCompleted = { next() },
                onError = { message -> onPlayerError(message) }
            )
        }
    }

    fun setQueue(songs: List<SongItem>, startIndex: Int = 0) {
        queueManager.setQueue(songs, startIndex)
        publishQueue()
        if (songs.isEmpty()) {
            stop()
        } else {
            playAt(startIndex)
        }
    }

    fun playSong(song: SongItem) {
        if (!queueManager.queue.any { it.id == song.id }) {
            queueManager.insertNext(song)
        }
        val index = queueManager.queue.indexOfFirst { it.id == song.id }
        playAt(if (index >= 0) index else 0)
    }

    fun playAt(index: Int) {
        val song = queueManager.selectIndex(index) ?: return
        val requestId = ++playbackRequestId
        _state.update {
            it.copy(
                currentSong = song,
                queue = queueManager.queue,
                currentIndex = queueManager.currentIndex,
                currentPositionMs = 0L,
                durationMs = song.durationMs,
                lyrics = emptyList(),
                playerStatus = PlayerStatus.PREPARING,
                errorMessage = null
            )
        }
        DebugLogStore.add("PLAYER", "开始解析播放链接，song=${song.name} source=${song.source}")

        if (player == null) {
            val message = "音频播放器初始化失败"
            _state.update { it.copy(playerStatus = PlayerStatus.ERROR, errorMessage = message) }
            scope.launch { _effects.emit(message) }
            return
        }

        // 快速切歌时先掐掉上一首的取链，否则连点会留下多个在途请求继续跑，
        // 既拖慢当前这首，也把音源服务的每日额度白白吃掉。
        resolveJob?.cancel()
        playErrorRetried = false
        resolveJob = scope.launch {
            val url = song.playUrl ?: try {
                sourceRepository.resolveAudioUrl(song.source, song, preferredQuality())
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (error: Throwable) {
                null
            }
            if (requestId != playbackRequestId) return@launch

            // 换源播放：当前平台取不到链接但用同名歌曲在别的平台播成功时提示用户，
            // 否则界面显示酷狗、实际放的是网易，用户会以为放错了歌。
            // 本地文件不经过取链，也就谈不上换源，不能沿用上一首的残留标记。
            val toggledSource = if (song.playUrl == null) sourceRepository.lastToggledSource else null
            if (!toggledSource.isNullOrBlank() && !toggledSource.equals(song.source, ignoreCase = true)) {
                val label = SourceType.fromId(toggledSource).displayName
                DebugLogStore.add("PLAYER", "已换源播放：${song.name} → $label")
                _effects.emit("已换源播放：$label")
            }

            if (url.isNullOrBlank() || player == null) {
                val message = if (url.isNullOrBlank()) "音源未能解析播放链接，请检查音源配置" else "音频播放器初始化失败"
                _state.update { it.copy(playerStatus = PlayerStatus.ERROR, errorMessage = message) }
                _effects.emit(message)
                return@launch
            }

            // 本地曲目没有对应的在线条目，查歌词只会查到同名他曲。
            if (!SourceType.isLocal(song.source)) loadLyrics(song, requestId)
            startForegroundServiceIfNeeded()
            player?.play(url)
        }
    }

    fun togglePlayPause() {
        val currentPlayer = player ?: return
        if (_state.value.isPlaying) {
            currentPlayer.pause()
        } else {
            if (_state.value.currentSong != null) {
                currentPlayer.resume()
            } else if (queueManager.queue.isNotEmpty()) {
                playAt(0)
            }
        }
    }

    fun next() {
        val song = queueManager.next() ?: return
        playAt(queueManager.currentIndex)
        DebugLogStore.add("PLAYER", "切换下一首，song=${song.name}")
    }

    fun previous() {
        val song = queueManager.previous() ?: return
        playAt(queueManager.currentIndex)
        DebugLogStore.add("PLAYER", "切换上一首，song=${song.name}")
    }

    fun seekTo(positionMs: Long) {
        val duration = _state.value.durationMs
        val clamped = if (duration > 0L) positionMs.coerceIn(0L, duration) else positionMs.coerceAtLeast(0L)
        player?.seekTo(clamped)
        _state.update { it.copy(currentPositionMs = clamped) }
    }

    fun setPlayMode(mode: PlayMode) {
        queueManager.setPlayMode(mode)
        _state.update { it.copy(playMode = mode) }
    }

    fun togglePlayMode(): PlayMode {
        val next = when (_state.value.playMode) {
            PlayMode.LIST_LOOP -> PlayMode.SINGLE_LOOP
            PlayMode.SINGLE_LOOP -> PlayMode.SHUFFLE
            PlayMode.SHUFFLE -> PlayMode.LIST_LOOP
        }
        setPlayMode(next)
        return next
    }

    fun insertNext(song: SongItem) {
        queueManager.insertNext(song)
        publishQueue()
    }

    fun removeAt(index: Int) {
        if (!queueManager.removeAt(index)) return
        _state.update {
            it.copy(
                queue = queueManager.queue,
                currentIndex = queueManager.currentIndex,
                currentSong = queueManager.currentSong
            )
        }
    }

    fun reorder(fromIndex: Int, toIndex: Int) {
        queueManager.move(fromIndex, toIndex)
        publishQueue()
    }

    fun stop() {
        playbackRequestId++
        resolveJob?.cancel()
        resolveJob = null
        player?.stop()
        _state.update {
            it.copy(
                currentSong = null,
                queue = emptyList(),
                currentIndex = -1,
                currentPositionMs = 0L,
                durationMs = 0L,
                lyrics = emptyList(),
                playerStatus = PlayerStatus.STOPPED,
                errorMessage = null
            )
        }
        queueManager.clear()
    }

    fun updateLikes(likedKeys: Set<String>) {
        _state.update { state ->
            val current = state.currentSong
            state.copy(
                queue = state.queue.map { song -> song.copy(isLiked = key(song) in likedKeys) },
                currentSong = current?.copy(isLiked = key(current) in likedKeys)
            )
        }
    }

    fun release() {
        resolveJob?.cancel()
        resolveJob = null
        player?.release()
        player = null
    }

    private fun publishQueue() {
        _state.update {
            it.copy(
                queue = queueManager.queue,
                currentIndex = queueManager.currentIndex,
                currentSong = queueManager.currentSong
            )
        }
    }

    private fun onPlayerStateChanged(playerState: NativeAudioPlayer.PlayerState) {
        val status = when (playerState) {
            NativeAudioPlayer.PlayerState.PLAYING -> PlayerStatus.PLAYING
            NativeAudioPlayer.PlayerState.PAUSED -> PlayerStatus.PAUSED
            NativeAudioPlayer.PlayerState.PREPARING, NativeAudioPlayer.PlayerState.BUFFERING -> PlayerStatus.PREPARING
            NativeAudioPlayer.PlayerState.STOPPED, NativeAudioPlayer.PlayerState.IDLE -> PlayerStatus.STOPPED
            NativeAudioPlayer.PlayerState.ERROR -> PlayerStatus.ERROR
        }
        _state.update { it.copy(playerStatus = status) }
    }

    private fun onPlayerProgress(current: Long, duration: Long) {
        _state.update { state ->
            val metadataDuration = state.currentSong?.durationMs ?: 0L
            val effectiveDuration = when {
                duration <= 0L -> state.durationMs
                metadataDuration > 0L && duration < metadataDuration * 0.6 -> metadataDuration
                else -> duration
            }
            state.copy(currentPositionMs = current, durationMs = effectiveDuration)
        }
    }

    private fun loadLyrics(song: SongItem, requestId: Long) {
        scope.launch {
            val result = runCatching { sourceRepository.fetchLyrics(song) }.getOrNull()
            if (requestId != playbackRequestId) return@launch
            if (result?.lyric.isNullOrBlank()) {
                DebugLogStore.add("PLAYER", "歌词为空，song=${song.name} source=${song.source} id=${song.id}")
                return@launch
            }
            val lines = cn.toside.music.nativeapp.domain.lyric.LyricParser.parse(result?.lyric, result?.tlyric)
            _state.update { it.copy(lyrics = lines) }
            DebugLogStore.add("PLAYER", "歌词加载完成，song=${song.name}，${lines.size} 行")
        }
    }

    private fun onPlayerError(message: String) {
        val song = _state.value.currentSong
        // 直链拿到手却播不了（CDN 拒绝 403、链接过期）时，换一个源再试一次，
        // 与 音源脚本 在播放失败后换源的行为一致；只重试一次，避免死循环。
        if (!playErrorRetried && song != null && appContext != null) {
            playErrorRetried = true
            DebugLogStore.add("PLAYER", "播放失败，尝试换源重试：${song.name}（$message）")
            scope.launch {
                val url = runCatching {
                    sourceRepository.resolveFromOtherSource(song, preferredQuality(), setOf(song.source))
                }.getOrNull()
                if (!url.isNullOrBlank()) {
                    val label = sourceRepository.lastToggledSource?.let { SourceType.fromId(it).displayName }
                    if (label != null) {
                        DebugLogStore.add("PLAYER", "换源重试成功：${song.name} → $label")
                        _effects.emit("已换源播放：$label")
                    }
                    player?.play(url)
                    return@launch
                }
                _state.update { it.copy(playerStatus = PlayerStatus.ERROR, errorMessage = message) }
                _effects.emit(message)
            }
            return
        }
        _state.update { it.copy(playerStatus = PlayerStatus.ERROR, errorMessage = message) }
        scope.launch { _effects.emit(message) }
    }

    private fun startForegroundServiceIfNeeded() {
        val context = appContext ?: return
        runCatching {
            ContextCompat.startForegroundService(context, Intent(context, PlaybackService::class.java))
        }.onFailure { error ->
            DebugLogStore.add("PLAYER", "前台播放服务启动失败：${error::class.java.simpleName}: ${error.message}")
        }
    }

    private fun key(song: SongItem): String = "${song.source}:${song.id}"
}

object PlaybackEngineHolder {
    @Volatile
    private var instance: PlaybackEngine? = null

    fun getOrCreate(
        context: Context,
        sourceRepository: SourceRepository,
        scope: CoroutineScope,
        preferredQuality: () -> String
    ): PlaybackEngine {
        return instance ?: synchronized(this) {
            instance ?: PlaybackEngine(
                context = context,
                sourceRepository = sourceRepository,
                scope = scope,
                preferredQuality = preferredQuality
            ).also { instance = it }
        }
    }

    fun set(engine: PlaybackEngine) {
        instance = engine
    }

    fun peek(): PlaybackEngine? = instance
}
