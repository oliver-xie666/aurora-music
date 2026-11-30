package cn.toside.music.nativeapp.ui.mvi

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.toside.music.nativeapp.AuroraApplication
import cn.toside.music.nativeapp.data.engine.QuickJsSourceEngine
import cn.toside.music.nativeapp.data.player.NativeAudioPlayer
import cn.toside.music.nativeapp.data.repository.DebugLogStore
import cn.toside.music.nativeapp.data.repository.SettingsRepository
import cn.toside.music.nativeapp.data.repository.SourceRepository
import cn.toside.music.nativeapp.domain.lyric.LyricParser
import cn.toside.music.nativeapp.domain.lyric.LyricSyncEngine
import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.LyricLine
import cn.toside.music.nativeapp.domain.model.PlayMode
import cn.toside.music.nativeapp.domain.model.PlayerStatus
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.domain.model.SourceType
import cn.toside.music.nativeapp.domain.player.AudioPlayerStateMachine
import cn.toside.music.nativeapp.domain.player.PlaybackQueueManager
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

/**
 * Global MVI Playback ViewModel: Single Source of Truth for Aurora Music.
 * Orchestrates native audio hardware player, QuickJS source engine, and dynamic reactive UI states.
 */
class PlaybackViewModel @JvmOverloads constructor(
    private val queueManager: PlaybackQueueManager = PlaybackQueueManager(),
    val sourceRepository: SourceRepository = SourceRepository(
        sourceEngine = QuickJsSourceEngine(),
        context = runCatching { AuroraApplication.instance }.getOrNull()
    ),
    val settingsRepository: SettingsRepository = SettingsRepository(
        context = runCatching { AuroraApplication.instance }.getOrNull()
    )
) : ViewModel() {

    private val _uiState = MutableStateFlow(PlaybackUiState(isLoadingRecommendations = true))
    private var playbackRequestId = 0L
    private var sleepTimerJob: Job? = null
    private var searchRequestId = 0L
    private var leaderboardRequestId = 0L
    private var playlistRequestId = 0L
    val uiState: StateFlow<PlaybackUiState> = _uiState.asStateFlow()

    private val _uiEffect = MutableSharedFlow<PlaybackEffect>(extraBufferCapacity = 16)
    val uiEffect: SharedFlow<PlaybackEffect> = _uiEffect.asSharedFlow()

    private val audioPlayer: NativeAudioPlayer? = runCatching {
        val ctx = AuroraApplication.instance
        NativeAudioPlayer(
            context = ctx,
            onStateChanged = { state ->
                val status = when (state) {
                    NativeAudioPlayer.PlayerState.PLAYING -> PlayerStatus.PLAYING
                    NativeAudioPlayer.PlayerState.PAUSED -> PlayerStatus.PAUSED
                    NativeAudioPlayer.PlayerState.PREPARING, NativeAudioPlayer.PlayerState.BUFFERING -> PlayerStatus.PREPARING
                    NativeAudioPlayer.PlayerState.STOPPED, NativeAudioPlayer.PlayerState.IDLE -> PlayerStatus.STOPPED
                    NativeAudioPlayer.PlayerState.ERROR -> PlayerStatus.ERROR
                }
                when (state) {
                    NativeAudioPlayer.PlayerState.PLAYING -> stateMachine.transitionTo(AudioPlayerStateMachine.State.PLAYING)
                    NativeAudioPlayer.PlayerState.PAUSED -> stateMachine.transitionTo(AudioPlayerStateMachine.State.PAUSED)
                    NativeAudioPlayer.PlayerState.PREPARING, NativeAudioPlayer.PlayerState.BUFFERING -> stateMachine.transitionTo(AudioPlayerStateMachine.State.PREPARING)
                    NativeAudioPlayer.PlayerState.STOPPED, NativeAudioPlayer.PlayerState.IDLE -> stateMachine.transitionTo(AudioPlayerStateMachine.State.STOPPED)
                    NativeAudioPlayer.PlayerState.ERROR -> stateMachine.transitionTo(AudioPlayerStateMachine.State.ERROR)
                }
                _uiState.update { it.copy(playerStatus = status) }
            },
            onProgress = { current, duration ->
                onPlaybackTick(current, duration)
            },
            onCompleted = {
                playNext()
            },
            onError = { msg ->
                _uiState.update { it.copy(playerStatus = PlayerStatus.ERROR, errorMessage = msg) }
                viewModelScope.launch {
                    _uiEffect.emit(PlaybackEffect.ShowToast(msg))
                }
            }
        )
    }.getOrNull()

    val stateMachine = AudioPlayerStateMachine(
        onExecutePlay = {
            if (audioPlayer != null && !audioPlayer.isPlaying()) {
                audioPlayer.resume()
            }
        },
        onExecutePause = {
            audioPlayer?.pause()
        },
        onExecuteSeek = { pos ->
            audioPlayer?.seekTo(pos)
            seekInternal(pos)
        },
        onExecuteStop = {
            audioPlayer?.stop()
            _uiState.update { it.copy(playerStatus = PlayerStatus.STOPPED) }
        }
    )

    init {
        // Collect sound source package info updates
        viewModelScope.launch {
            sourceRepository.currentPackageInfo.collect { packageInfo ->
                _uiState.update { it.copy(activeSourcePackage = packageInfo) }
            }
        }
        viewModelScope.launch {
            sourceRepository.installedSources.collect { sources -> _uiState.update { it.copy(installedSources = sources) } }
        }
        viewModelScope.launch {
            sourceRepository.activeSourceId.collect { id -> _uiState.update { it.copy(activeSourceId = id) } }
        }
        _uiState.update { it.copy(favoriteSongs = settingsRepository.favoriteSongs.value) }
        viewModelScope.launch {
            settingsRepository.favoriteSongs.collect { favorites ->
                _uiState.update { state ->
                    val favoriteKeys = favorites.mapTo(mutableSetOf()) { "${it.source}:${it.id}" }
                    val queue = state.queue.map { it.copy(isLiked = "${it.source}:${it.id}" in favoriteKeys) }
                    val current = state.currentSong?.let { it.copy(isLiked = "${it.source}:${it.id}" in favoriteKeys) }
                    state.copy(favoriteSongs = favorites, queue = queue, currentSong = current)
                }
            }
        }
        viewModelScope.launch {
            settingsRepository.settings.collect { settings -> scheduleSleepTimer(settings.sleepTimerMinutes) }
        }
    }

    private fun scheduleSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        sleepTimerJob = if (minutes > 0) viewModelScope.launch {
            delay(minutes.coerceAtMost(24 * 60) * 60_000L)
            clearQueue()
            _uiEffect.emit(PlaybackEffect.ShowToast("睡眠定时结束，已停止播放"))
            settingsRepository.setSleepTimer(0)
        } else null
    }

    fun onIntent(intent: PlaybackIntent) {
        when (intent) {
            is PlaybackIntent.Play -> playSong(intent.song)
            is PlaybackIntent.PlayAt -> playAt(intent.index)
            is PlaybackIntent.TogglePlayPause -> togglePlayPause()
            is PlaybackIntent.Next -> playNext()
            is PlaybackIntent.Previous -> playPrevious()
            is PlaybackIntent.SeekTo -> {
                audioPlayer?.seekTo(intent.positionMs)
                stateMachine.requestSeek(intent.positionMs)
                seekInternal(intent.positionMs)
            }
            is PlaybackIntent.SetPlayMode -> setPlayMode(intent.mode)
            is PlaybackIntent.TogglePlayMode -> togglePlayMode()
            is PlaybackIntent.SetQueue -> setQueue(intent.songs, intent.startIndex)
            is PlaybackIntent.InsertNext -> insertNext(intent.song)
            is PlaybackIntent.RemoveFromQueue -> removeFromQueue(intent.index)
            is PlaybackIntent.ReorderQueue -> reorderQueue(intent.fromIndex, intent.toIndex)
            is PlaybackIntent.ClearQueue -> clearQueue()
            is PlaybackIntent.ToggleLike -> toggleLike(intent.songId)
            is PlaybackIntent.SetFullPlayerOpen -> _uiState.update { it.copy(isFullPlayerOpen = intent.open) }
            is PlaybackIntent.SetQueueSheetOpen -> _uiState.update { it.copy(isQueueSheetOpen = intent.open) }
            is PlaybackIntent.SwitchSource -> {
                _uiState.update { it.copy(selectedSource = intent.source) }
            }
            is PlaybackIntent.RefreshLeaderboard -> refreshLeaderboard()
            is PlaybackIntent.OpenPlaylist -> openPlaylist(intent.source, intent.linkOrId)
            PlaybackIntent.CloseOpenedPlaylist -> _uiState.update { it.copy(openedPlaylistTitle = null, openedPlaylistSongs = emptyList(), openedPlaylistSource = null, openingPlaylistError = null, openingPlaylistSource = null) }
            is PlaybackIntent.PerformSearch -> performSearch(intent.query)
            is PlaybackIntent.ImportSourceUrl -> importSourceUrl(intent.url, intent.onSuccess)
            is PlaybackIntent.ImportLocalScript -> importLocalScript(intent.script, intent.onSuccess)
            is PlaybackIntent.ActivateSource -> activateSource(intent.id)
            is PlaybackIntent.RemoveSource -> sourceRepository.removeSource(intent.id)
            PlaybackIntent.ClearSource -> {
                sourceRepository.clearActiveSource()
                _uiState.update { it.copy(activeSourcePackage = null, isImportingSource = false, sourceImportError = null) }
            }
        }
    }

    private fun playSong(song: SongItem) {
        if (!queueManager.queue.any { it.id == song.id }) {
            queueManager.insertNext(song)
        }
        val idx = queueManager.queue.indexOfFirst { it.id == song.id }
        playAt(if (idx >= 0) idx else 0)
    }

    private fun playAt(index: Int) {
        val selectedSong = queueManager.selectIndex(index) ?: return
        val song = selectedSong.copy(isLiked = settingsRepository.favoriteSongs.value.any { it.id == selectedSong.id && it.source == selectedSong.source })
        val requestId = ++playbackRequestId
        Log.i("AURORA_PLAYBACK", "▶ playAt: index=$index, song='${song.name}' (${song.id}), source='${song.source}'")
        stateMachine.transitionTo(AudioPlayerStateMachine.State.PREPARING)
        // Lyrics are not fetched from a provider yet. Never show fabricated lines or seek to fake timestamps.
        val initialLyrics = emptyList<LyricLine>()
        _uiState.update {
            it.copy(
                currentSong = song,
                queue = queueManager.queue,
                currentIndex = queueManager.currentIndex,
                currentPositionMs = 0L,
                durationMs = song.durationMs,
                playerStatus = PlayerStatus.PREPARING,
                errorMessage = null,
                lyrics = initialLyrics,
                activeLyricIndex = 0,
                lineProgress = 0f
            )
        }

        if (audioPlayer == null) {
            stateMachine.transitionTo(AudioPlayerStateMachine.State.ERROR)
            _uiState.update { it.copy(playerStatus = PlayerStatus.ERROR, errorMessage = "音频播放器初始化失败") }
            return
        }

        viewModelScope.launch {
            val qualityStr = when (settingsRepository.settings.value.preferredQuality) {
                AudioQuality.LOSSLESS -> "flac"
                AudioQuality.HI_RES -> "hires"
                AudioQuality.HIGH -> "320k"
                AudioQuality.STANDARD -> "128k"
            }

            // Real audio stream resolving through QuickJS sound source or native fallback
            val realUrl = song.playUrl ?: try {
                sourceRepository.resolveAudioUrl(song.source, song.id, qualityStr)
            } catch (e: Throwable) {
                Log.e("AURORA_PLAYBACK", "Exception resolving audio URL", e)
                DebugLogStore.add("PLAYER", "音频链接解析异常：${e::class.java.simpleName}: ${e.message}")
                null
            }

            if (requestId != playbackRequestId) return@launch

            if (!realUrl.isNullOrBlank()) {
                Log.i("AURORA_PLAYBACK", "✔ Stream URL resolved: $realUrl")
                DebugLogStore.add("PLAYER", "已解析播放链接，song=${song.name} source=${song.source} quality=$qualityStr；链接已脱敏")
                audioPlayer.play(realUrl)
            } else {
                Log.e("AURORA_PLAYBACK", "✖ Failed to resolve stream for ${song.name} (${song.id}, ${song.source})")
                DebugLogStore.add("PLAYER", "音源未返回播放链接，song=${song.name} id=${song.id} source=${song.source} quality=$qualityStr")
                stateMachine.transitionTo(AudioPlayerStateMachine.State.ERROR)
                _uiState.update {
                    it.copy(
                        playerStatus = PlayerStatus.ERROR,
                        errorMessage = "音源未能解析播放链接，请检查音源配置"
                    )
                }
                _uiEffect.emit(PlaybackEffect.ShowToast("播放失败：音源未返回可用音频链接（${song.name}，${SourceType.fromId(song.source).displayName}）。请先加载有效音源，或切换平台后重试。"))
            }
        }
    }

    private fun togglePlayPause() {
        if (_uiState.value.isPlaying) {
            stateMachine.requestPause()
        } else {
            if (_uiState.value.currentSong != null) {
                stateMachine.requestPlay()
            } else if (queueManager.queue.isNotEmpty()) {
                playAt(0)
            }
        }
    }

    private fun playNext() {
        val nextSong = queueManager.next()
        if (nextSong != null) {
            playAt(queueManager.currentIndex)
        }
    }

    private fun playPrevious() {
        val prevSong = queueManager.previous()
        if (prevSong != null) {
            playAt(queueManager.currentIndex)
        }
    }

    private fun seekInternal(posMs: Long) {
        val duration = _uiState.value.durationMs
        val clamped = if (duration > 0) posMs.coerceIn(0L, duration) else posMs.coerceAtLeast(0L)
        val activeIdx = LyricSyncEngine.findActiveLyricIndex(_uiState.value.lyrics, clamped)
        val lineProg = LyricSyncEngine.calculateLineProgress(_uiState.value.lyrics, activeIdx, clamped)

        _uiState.update {
            it.copy(
                currentPositionMs = clamped,
                activeLyricIndex = activeIdx,
                lineProgress = lineProg
            )
        }
    }

    private fun setPlayMode(mode: PlayMode) {
        queueManager.setPlayMode(mode)
        _uiState.update { it.copy(playMode = mode) }
    }

    private fun togglePlayMode() {
        val nextMode = _uiState.value.playMode.next()
        setPlayMode(nextMode)
        viewModelScope.launch {
            _uiEffect.emit(PlaybackEffect.ShowToast(nextMode.label))
        }
    }

    private fun setQueue(songs: List<SongItem>, startIndex: Int) {
        queueManager.setQueue(songs, startIndex)
        _uiState.update {
            it.copy(
                queue = queueManager.queue,
                currentIndex = queueManager.currentIndex
            )
        }
        if (songs.isNotEmpty()) {
            playAt(startIndex)
        }
    }

    private fun insertNext(song: SongItem) {
        queueManager.insertNext(song)
        _uiState.update {
            it.copy(
                queue = queueManager.queue,
                currentIndex = queueManager.currentIndex
            )
        }
        viewModelScope.launch {
            _uiEffect.emit(PlaybackEffect.ShowToast("已添加到下一首播放"))
        }
    }

    private fun removeFromQueue(index: Int) {
        queueManager.removeAt(index)
        _uiState.update {
            it.copy(
                queue = queueManager.queue,
                currentIndex = queueManager.currentIndex,
                currentSong = queueManager.currentSong
            )
        }
    }

    private fun reorderQueue(from: Int, to: Int) {
        queueManager.move(from, to)
        _uiState.update {
            it.copy(
                queue = queueManager.queue,
                currentIndex = queueManager.currentIndex
            )
        }
    }

    private fun clearQueue() {
        queueManager.clear()
        playbackRequestId++
        audioPlayer?.stop()
        stateMachine.requestStop()
        _uiState.update {
            it.copy(
                queue = emptyList(),
                currentSong = null,
                currentIndex = -1,
                currentPositionMs = 0L,
                durationMs = 0L,
                playerStatus = PlayerStatus.STOPPED,
                lyrics = emptyList(),
                activeLyricIndex = -1
            )
        }
    }

    private fun toggleLike(songId: String) {
        val state = _uiState.value
        val song = state.currentSong?.takeIf { it.id == songId }
            ?: state.queue.firstOrNull { it.id == songId }
            ?: state.favoriteSongs.firstOrNull { it.id == songId }
            ?: return
        settingsRepository.toggleFavorite(song)
    }

    fun onPlaybackTick(currentMs: Long, durationMs: Long = _uiState.value.durationMs) {
        val activeIdx = LyricSyncEngine.findActiveLyricIndex(_uiState.value.lyrics, currentMs)
        val lineProg = LyricSyncEngine.calculateLineProgress(_uiState.value.lyrics, activeIdx, currentMs)
        _uiState.update {
            it.copy(
                currentPositionMs = currentMs,
                durationMs = if (durationMs > 0L) durationMs else it.durationMs,
                activeLyricIndex = activeIdx,
                lineProgress = lineProg
            )
        }
    }

    private fun openPlaylist(source: SourceType, linkOrId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isOpeningPlaylist = true, openingPlaylistSource = source, openingPlaylistError = null) }
            sourceRepository.openPlaylist(source, linkOrId).fold(
                onSuccess = { (title, songs) -> _uiState.update { it.copy(isOpeningPlaylist = false, openedPlaylistTitle = title, openedPlaylistSongs = songs, openedPlaylistSource = source, openingPlaylistError = null) } },
                onFailure = { error ->
                    val message = error.message ?: "歌单打开失败"
                    DebugLogStore.add("DISCOVERY", "打开${source.displayName}歌单失败：$message")
                    _uiState.update { it.copy(isOpeningPlaylist = false, openingPlaylistSource = source, openingPlaylistError = message) }
                }
            )
        }
    }

    private suspend fun refreshRecommendedPlaylists() {
        val requestId = ++playlistRequestId
        _uiState.update { it.copy(isLoadingRecommendations = true, playlistError = null) }
        val platforms = sourceRepository.fetchAllPlatformPlaylists()
        if (requestId != playlistRequestId) return
        platforms.filter { it.error != null }.forEach { DebugLogStore.add("DISCOVERY", "${it.source.displayName}：${it.error}") }
        _uiState.update {
            it.copy(
                platformPlaylists = platforms,
                platformPlaylistErrors = platforms.mapNotNull { entry -> entry.error?.let { entry.source to it } }.toMap(),
                isLoadingRecommendations = false,
                playlistError = if (platforms.all { it.playlists.isEmpty() }) "暂时没有获取到推荐歌单。音源脚本只影响播放解析，不影响这些公开歌单请求。" else null
            )
        }
    }

    private fun refreshLeaderboard() {
        val requestId = ++leaderboardRequestId
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshingLeaderboard = true, playlistError = null) }
            refreshRecommendedPlaylists()
            if (requestId == leaderboardRequestId) _uiState.update { it.copy(isRefreshingLeaderboard = false) }
        }
    }

    private fun performSearch(query: String) {
        val requestId = ++searchRequestId
        viewModelScope.launch {
            if (query.isBlank()) {
                _uiState.update { it.copy(searchResults = emptyList(), isSearching = false, searchQuery = "", searchError = null) }
                return@launch
            }
            val source = _uiState.value.selectedSource
            _uiState.update { it.copy(isSearching = true, searchQuery = query, searchError = null) }
            val result = sourceRepository.searchMusicResult(query, source)
            if (requestId != searchRequestId) return@launch
            result.fold(
                onSuccess = { songs -> _uiState.update { it.copy(searchResults = songs, isSearching = false, searchError = null) } },
                onFailure = { error -> _uiState.update { it.copy(searchResults = emptyList(), isSearching = false, searchError = error.message ?: "搜索失败") } }
            )
        }
    }

    private fun activateSource(id: String) {
        viewModelScope.launch {
            val activated = sourceRepository.activateSource(id)
            if (activated) _uiEffect.emit(PlaybackEffect.ShowToast("已切换音源：${sourceRepository.currentPackageInfo.value?.name.orEmpty()}"))
            else _uiEffect.emit(PlaybackEffect.ShowToast("音源切换失败：${sourceRepository.lastSourceError ?: "无法加载脚本文件"}"))
        }
    }

    private fun importSourceUrl(url: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingSource = true, sourceImportError = null) }
            val result = sourceRepository.fetchAndLoadRemoteScript(url)
            result.onSuccess { meta ->
                _uiState.update { it.copy(isImportingSource = false, sourceImportError = null) }
                DebugLogStore.add("SOURCE", "在线音源导入成功：${meta.name}，平台=${meta.sources.joinToString()}")
                _uiState.update { it.copy(activeSourcePackage = meta) }
                _uiEffect.emit(PlaybackEffect.ShowToast("✅ 音源加载成功: ${meta.name}"))
                onSuccess()
                refreshLeaderboard()
            }.onFailure { err ->
                val details = "${err::class.java.simpleName}: ${err.message ?: "未知错误"}"
                _uiState.update { it.copy(isImportingSource = false, sourceImportError = details) }
                DebugLogStore.add("SOURCE", "在线音源导入失败：$details")
                _uiEffect.emit(PlaybackEffect.ShowToast("❌ 音源导入失败: ${err.message}"))
            }
        }
    }

    private fun importLocalScript(script: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingSource = true, sourceImportError = null) }
            val success = sourceRepository.loadScript(script)
            if (success) {
                _uiState.update { it.copy(isImportingSource = false, sourceImportError = null) }
                DebugLogStore.add("SOURCE", "本地音源导入成功：${sourceRepository.currentPackageInfo.value?.name}")
                _uiState.update { it.copy(activeSourcePackage = sourceRepository.currentPackageInfo.value) }
                _uiEffect.emit(PlaybackEffect.ShowToast("✅ 本地脚本导入成功"))
                onSuccess()
                refreshLeaderboard()
            } else {
                val details = sourceRepository.lastSourceError ?: "脚本执行或初始化失败"
                _uiState.update { it.copy(isImportingSource = false, sourceImportError = details) }
                DebugLogStore.add("SOURCE", "本地音源导入失败：$details")
                _uiEffect.emit(PlaybackEffect.ShowToast("❌ 音源加载失败：${sourceRepository.lastSourceError ?: "脚本执行或初始化失败"}"))
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        audioPlayer?.stop()
        sleepTimerJob?.cancel()
        sourceRepository.clearCache()
    }
}
