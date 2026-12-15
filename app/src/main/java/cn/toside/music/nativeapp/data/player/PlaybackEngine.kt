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
    /** 与底层播放器实际出声的音频对应的曲目；底栏 / 通知 / MediaSession 都以此为准。 */
    val currentSong: SongItem? = null,
    /**
     * 正在取链或等待播放器准备的下一首。存在时 [currentSong] 仍是旧歌，
     * 避免「界面显示新歌、耳机里还是旧歌」的错配窗口。
     */
    val pendingSong: SongItem? = null,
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
    private val preferredQuality: () -> String = { "320k" },
    /** 仅用于单测注入替身；生产环境始终为 null。 */
    private val audioPlayer: NativeAudioPlayer? = null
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
        if (appContext != null || audioPlayer != null) {
            val playbackContext = appContext
            player = audioPlayer ?: NativeAudioPlayer(
                context = requireNotNull(playbackContext) { "注入 audioPlayer 时可不传 context" },
                onStateChanged = { state -> onPlayerStateChanged(state) },
                onProgress = { current, duration -> onPlayerProgress(current, duration) },
                onCompleted = { next() },
                onError = { message -> onPlayerError(message) }
            )
        }
    }

    fun setQueue(songs: List<SongItem>, startIndex: Int = 0) {
        // 在改队列前留存「音频真正在播」的那份状态，供取链失败时整体回滚。
        val previous = _state.value
        queueManager.setQueue(songs, startIndex)
        // 不在这里 publishQueue：取链期间仍要把旧歌留在界面上，发布时机交给 playAt。
        if (songs.isEmpty()) {
            stop()
        } else {
            playAt(startIndex, previous)
        }
    }

    fun playSong(song: SongItem) {
        val previous = _state.value
        if (!queueManager.queue.any { it.id == song.id }) {
            queueManager.insertNext(song)
        }
        val index = queueManager.queue.indexOfFirst { it.id == song.id }
        playAt(if (index >= 0) index else 0, previous)
    }

    fun playAt(index: Int) {
        playAt(index, _state.value)
    }

    private fun playAt(index: Int, previous: EngineState) {
        val song = queueManager.selectIndex(index) ?: return
        val requestId = ++playbackRequestId
        // 取链是异步的：在链接真正交给播放器之前，底层仍是上一首在播（Issue #IL31JS）。
        // 有旧歌在出声时，取链/换源窗口（主源 10s + 多个候选源各 10s）里界面必须继续
        // 显示旧歌，只用 pendingSong 表达「正在准备下一首」；否则底栏 / 通知 / MediaSession
        // 宣称在播新歌，onPlayerProgress 却把旧歌进度一路写进新歌状态。
        val deferCurrentSong = player != null && previous.currentSong != null &&
            previous.playerStatus != PlayerStatus.STOPPED &&
            previous.playerStatus != PlayerStatus.IDLE &&
            previous.playerStatus != PlayerStatus.ERROR
        _state.update {
            if (deferCurrentSong) {
                it.copy(pendingSong = song, errorMessage = null)
            } else {
                it.copy(
                    currentSong = song,
                    pendingSong = null,
                    queue = queueManager.queue,
                    currentIndex = queueManager.currentIndex,
                    currentPositionMs = 0L,
                    durationMs = song.durationMs,
                    lyrics = emptyList(),
                    playerStatus = PlayerStatus.PREPARING,
                    errorMessage = null
                )
            }
        }
        DebugLogStore.add("PLAYER", "开始解析播放链接，song=${song.name} source=${song.source}")

        if (player == null) {
            // 没有播放器就没有任何音频在播，保留失败曲目 + ERROR 让用户看到原因。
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
                if (player != null) {
                    // 有真实播放器：旧歌仍在出声，界面必须回滚到它（Issue #IL31JS）。
                    DebugLogStore.add("PLAYER", "取链失败，界面回滚到在播曲目：${previous.currentSong?.name ?: "无"}（尝试 ${song.name}）")
                    restorePreviousPlayback(previous)
                } else {
                    _state.update { it.copy(playerStatus = PlayerStatus.ERROR, errorMessage = message) }
                }
                _effects.emit(message)
                return@launch
            }

            // URL 到手、即将交给播放器：此刻才允许把新歌当作「在播曲目」发布。
            publishResolvedSong(song)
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
        val previous = _state.value
        val song = queueManager.next() ?: return
        playAt(queueManager.currentIndex, previous)
        DebugLogStore.add("PLAYER", "切换下一首，song=${song.name}")
    }

    fun previous() {
        val previous = _state.value
        val song = queueManager.previous() ?: return
        playAt(queueManager.currentIndex, previous)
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
                pendingSong = null,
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
            // 取链期间 queueManager 已经指向待播曲目，不能用它覆盖仍在出声的旧歌。
            it.copy(
                queue = queueManager.queue,
                currentIndex = queueManager.currentIndex,
                currentSong = if (it.pendingSong != null) it.currentSong else queueManager.currentSong
            )
        }
    }

    /** 取链成功、URL 即将交给播放器时才调用：界面从此刻起才能宣称新歌在播。 */
    private fun publishResolvedSong(song: SongItem) {
        _state.update {
            it.copy(
                currentSong = song,
                pendingSong = null,
                queue = queueManager.queue,
                currentIndex = queueManager.currentIndex,
                currentPositionMs = 0L,
                durationMs = song.durationMs,
                lyrics = emptyList(),
                playerStatus = PlayerStatus.PREPARING,
                errorMessage = null
            )
        }
    }

    /**
     * 取链失败后把界面回滚到「音频仍在播」的那首（Issue #IL31JS）。
     *
     * 播放器只有拿到 URL 才会 `play()`，失败时底层解码器仍是旧歌；因此不能把取链失败的歌
     * 留在 `currentSong` 冒充在播。队列也一并回滚：否则底栏显示旧歌、播放队列却是新歌单，
     * 点下一首又会从新队列开始，依旧对不上。失败原因通过 Toast 告知，不写进 errorMessage，
     * 避免旧歌一恢复就被错误横幅盖住。
     */
    private fun restorePreviousPlayback(previous: EngineState) {
        if (queueManager.queue != previous.queue) {
            // setQueue / insertNext 改变了队列内容，整份回滚。
            queueManager.setQueue(previous.queue, previous.currentIndex.coerceAtLeast(0))
        } else if (previous.currentIndex in queueManager.queue.indices) {
            // next / previous 只挪了下标：用 selectIndex 回滚，保留洗牌策略的内部顺序。
            queueManager.selectIndex(previous.currentIndex)
        }
        _state.update {
            previous.copy(
                queue = queueManager.queue,
                currentIndex = queueManager.currentIndex,
                pendingSong = null,
                errorMessage = null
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
