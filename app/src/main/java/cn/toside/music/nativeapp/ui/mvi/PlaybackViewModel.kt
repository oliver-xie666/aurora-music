package cn.toside.music.nativeapp.ui.mvi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.toside.music.nativeapp.AuroraApplication
import cn.toside.music.nativeapp.data.ProcessScope
import cn.toside.music.nativeapp.data.download.DownloadRepository
import cn.toside.music.nativeapp.data.download.DownloadRepositoryHolder
import cn.toside.music.nativeapp.data.download.DownloadService
import cn.toside.music.nativeapp.data.download.DownloadServicePolicy
import cn.toside.music.nativeapp.data.download.LocalFileResolver
import cn.toside.music.nativeapp.data.engine.QuickJsSourceEngine
import cn.toside.music.nativeapp.data.player.PlaybackEngine
import cn.toside.music.nativeapp.data.player.PlaybackEngineHolder
import cn.toside.music.nativeapp.data.repository.DebugLogStore
import cn.toside.music.nativeapp.data.repository.OpenedPlaylist
import cn.toside.music.nativeapp.data.repository.PlaylistRecommendation
import cn.toside.music.nativeapp.data.repository.SettingsRepository
import cn.toside.music.nativeapp.data.repository.SourceRepository
import cn.toside.music.nativeapp.data.repository.toFavoritePlaylist
import cn.toside.music.nativeapp.domain.download.DownloadFolder
import cn.toside.music.nativeapp.domain.download.LocalDownloadIndex
import cn.toside.music.nativeapp.domain.download.DownloadGroup
import cn.toside.music.nativeapp.domain.download.PlaylistDownloadBatch
import cn.toside.music.nativeapp.domain.local.LocalLibrary
import cn.toside.music.nativeapp.domain.lyric.LyricSyncEngine
import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.DownloadStatus
import cn.toside.music.nativeapp.domain.model.DownloadTask
import cn.toside.music.nativeapp.domain.model.FavoritePlaylist
import cn.toside.music.nativeapp.domain.model.HotChart
import cn.toside.music.nativeapp.domain.model.PlayMode
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.domain.model.SourceType
import cn.toside.music.nativeapp.domain.player.PlaybackQueueManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Global MVI Playback ViewModel: UI state and non-playback data orchestration.
 */
class PlaybackViewModel @JvmOverloads constructor(
    private val queueManager: PlaybackQueueManager = PlaybackQueueManager(),
    val sourceRepository: SourceRepository = SourceRepository(
        sourceEngine = QuickJsSourceEngine(),
        context = runCatching { AuroraApplication.instance }.getOrNull()
    ),
    val settingsRepository: SettingsRepository = SettingsRepository(
        context = runCatching { AuroraApplication.instance }.getOrNull()
    ),
    engine: PlaybackEngine? = null,
    /** 测试可注入仓库，便于构造「已完成且文件还在」的任务验证跳过逻辑。 */
    private val downloadRepositoryOverride: DownloadRepository? = null,
    /** 文件可读性判定；默认走 [LocalFileResolver]，测试可注入。 */
    private val localFileAvailability: (DownloadTask) -> Boolean = { task ->
        LocalFileResolver.isAvailable(runCatching { AuroraApplication.instance }.getOrNull(), task)
    },
    /** 索引计算的调度器，默认 IO；测试可注入测试调度器避免异步竞态。 */
    private val indexDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {

    private val _uiState = MutableStateFlow(PlaybackUiState(isLoadingRecommendations = true))
    private var sleepTimerJob: Job? = null
    private var searchRequestId = 0L
    private var playlistSearchRequestId = 0L
    private var hotChartRequestId = 0L
    private var artistSearchRequestId = 0L
    private var leaderboardRequestId = 0L
    private var playlistRequestId = 0L
    private var playlistDownloadRequestId = 0L
    private var playlistDownloadJob: Job? = null

    /** 已完成任务的签名与索引缓存：签名不变时下载进度 tick 不重复做文件可读性检查。 */
    private var localIndexSignature: List<String> = emptyList()
    private var cachedLocalDownloadIndex = LocalDownloadIndex()
    private var cachedLocalLibrary = LocalLibrary()
    private var localIndexJob: Job? = null

    /** 发现页当前取到第几页推荐歌单：下拉刷新即往后翻一页。 */
    private var discoveryPage = 1
    val uiState: StateFlow<PlaybackUiState> = _uiState.asStateFlow()

    private val _uiEffect = MutableSharedFlow<PlaybackEffect>(extraBufferCapacity = 16)
    val uiEffect: SharedFlow<PlaybackEffect> = _uiEffect.asSharedFlow()

    private val playbackEngine: PlaybackEngine

    /** 下载队列。状态由仓库持有，界面只读取 [PlaybackUiState.downloadTasks]。 */
    val downloadRepository: DownloadRepository

    init {
        val appContext = runCatching { AuroraApplication.instance }.getOrNull()
        downloadRepository = downloadRepositoryOverride ?: DownloadRepository(
            context = appContext,
            sourceRepository = sourceRepository,
            // 下载必须活到进程结束：挂在 viewModelScope 上会在退出界面时被取消。
            scope = ProcessScope.coroutine,
            concurrencyProvider = { settingsRepository.settings.value.downloadConcurrency },
            folderProvider = { settingsRepository.settings.value.downloadFolder }
        )
        if (appContext != null) DownloadRepositoryHolder.set(downloadRepository)
        playbackEngine = engine ?: PlaybackEngine(
            context = appContext,
            sourceRepository = sourceRepository,
            queueManager = queueManager,
            // 播放同理：后台续播与切歌取链不能被 ViewModel 的清理连带取消。
            scope = ProcessScope.coroutine,
            preferredQuality = { qualityString() }
        ).also { created ->
            if (appContext != null) {
                PlaybackEngineHolder.set(created)
            }
        }

        viewModelScope.launch {
            playbackEngine.state.collect { state ->
                _uiState.update { ui -> mergeEngineState(ui, state) }
            }
        }
        viewModelScope.launch {
            playbackEngine.effects.collect { message ->
                _uiEffect.emit(PlaybackEffect.ShowToast(message))
            }
        }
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
                val keys = favorites.mapTo(mutableSetOf()) { "${it.source}:${it.id}" }
                playbackEngine.updateLikes(keys)
                _uiState.update { it.copy(favoriteSongs = favorites) }
            }
        }
        _uiState.update { it.copy(favoritePlaylists = settingsRepository.favoritePlaylists.value) }
        viewModelScope.launch {
            settingsRepository.favoritePlaylists.collect { playlists ->
                _uiState.update { it.copy(favoritePlaylists = playlists) }
            }
        }
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                scheduleSleepTimer(settings.sleepTimerMinutes)
                _uiState.update {
                    it.copy(
                        downloadsUnlocked = settings.downloadsUnlocked,
                        downloadConcurrency = settings.downloadConcurrency,
                        downloadFolder = settings.downloadFolder
                    )
                }
                // 并发数与目录都可能被改动，仓库需要立刻知道。
                downloadRepository.refreshSettings()
            }
        }
        viewModelScope.launch {
            downloadRepository.tasks.collect { tasks ->
                _uiState.update { it.copy(downloadTasks = tasks) }
                syncDownloadService(tasks)
                refreshLocalDownloadIndex(tasks)
            }
        }
        // 恢复在后台线程跑，首帧读到的往往是空表；把「还在载入」如实告诉界面，
        // 否则下载页会先闪一次空态再跳出上百条记录。
        _uiState.update { it.copy(downloadRestoring = !downloadRepository.loaded.value) }
        viewModelScope.launch {
            downloadRepository.loaded.collect { loaded ->
                _uiState.update { it.copy(downloadRestoring = !loaded) }
            }
        }
    }

    /**
     * 重算「本地已下载且文件可读」索引。
     *
     * 文件可读性检查走 IO；任务列表进度 tick 不改变「已完成任务」签名时直接复用缓存，
     * 避免每次下载进度刷新都对上千条已完成记录重复 openFileDescriptor。
     * [force] 用于回到前台时绕过签名缓存：文件被外部删除时任务表本身不会变化。
     */
    private fun refreshLocalDownloadIndex(
        tasks: List<DownloadTask> = downloadRepository.tasks.value,
        force: Boolean = false
    ) {
        val completed = tasks.filter { it.status == DownloadStatus.COMPLETED }
        val signature = completed.map { "${it.id}|${it.contentUri}|${it.tempPath}|${it.folder}" }
        if (!force && signature == localIndexSignature) {
            _uiState.update {
                it.copy(
                    localDownloadIndex = cachedLocalDownloadIndex,
                    localLibrary = cachedLocalLibrary
                )
            }
            return
        }
        localIndexJob?.cancel()
        localIndexJob = viewModelScope.launch {
            val (index, library) = withContext(indexDispatcher) {
                // 文件可读性只探测一次，已下载标记与「本地」页共用同一份结果。
                val readable = completed.filter { localFileAvailability(it) }
                LocalDownloadIndex.of(readable) to LocalLibrary.from(readable)
            }
            localIndexSignature = signature
            cachedLocalDownloadIndex = index
            cachedLocalLibrary = library
            _uiState.update { it.copy(localDownloadIndex = index, localLibrary = library) }
        }
    }

    private fun qualityString(): String = when (settingsRepository.settings.value.preferredQuality) {
        AudioQuality.LOSSLESS -> "flac"
        AudioQuality.HI_RES -> "hires"
        AudioQuality.HIGH -> "320k"
        AudioQuality.STANDARD -> "128k"
    }

    private fun mergeEngineState(ui: PlaybackUiState, state: cn.toside.music.nativeapp.data.player.EngineState): PlaybackUiState {
        val likedKeys = ui.favoriteSongs.mapTo(mutableSetOf()) { "${it.source}:${it.id}" }
        val position = state.currentPositionMs
        val songKey = state.currentSong?.let { key(it) }.orEmpty()
        val lyrics = when {
            songKey != ui.lyricSongKey -> emptyList()
            state.lyrics.isNotEmpty() -> state.lyrics
            else -> ui.lyrics
        }
        val activeIdx = LyricSyncEngine.findActiveLyricIndex(lyrics, position)
        val lineProg = LyricSyncEngine.calculateLineProgress(lyrics, activeIdx, position)
        return ui.copy(
            currentSong = state.currentSong?.copy(isLiked = key(state.currentSong) in likedKeys),
            pendingSong = state.pendingSong,
            queue = state.queue.map { it.copy(isLiked = key(it) in likedKeys) },
            currentIndex = state.currentIndex,
            playerStatus = state.playerStatus,
            playMode = state.playMode,
            currentPositionMs = position,
            durationMs = state.durationMs,
            lyrics = lyrics,
            lyricSongKey = songKey,
            errorMessage = state.errorMessage,
            activeLyricIndex = activeIdx,
            lineProgress = lineProg
        )
    }

    private fun syncFromEngine() {
        _uiState.update { ui -> mergeEngineState(ui, playbackEngine.state.value) }
    }

    private fun key(song: SongItem): String = "${song.source}:${song.id}"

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
            is PlaybackIntent.Play -> {
                playbackEngine.playSong(intent.song)
                syncFromEngine()
            }
            is PlaybackIntent.PlayAt -> {
                playbackEngine.playAt(intent.index)
                syncFromEngine()
            }
            is PlaybackIntent.TogglePlayPause -> {
                playbackEngine.togglePlayPause()
                syncFromEngine()
            }
            is PlaybackIntent.Next -> {
                playbackEngine.next()
                syncFromEngine()
            }
            is PlaybackIntent.Previous -> {
                playbackEngine.previous()
                syncFromEngine()
            }
            is PlaybackIntent.SeekTo -> {
                playbackEngine.seekTo(intent.positionMs)
                onPlaybackTick(intent.positionMs)
            }
            is PlaybackIntent.SetPlayMode -> {
                playbackEngine.setPlayMode(intent.mode)
                syncFromEngine()
            }
            is PlaybackIntent.TogglePlayMode -> {
                val mode = playbackEngine.togglePlayMode()
                syncFromEngine()
                viewModelScope.launch { _uiEffect.emit(PlaybackEffect.ShowToast(mode.label)) }
            }
            is PlaybackIntent.SetQueue -> {
                playbackEngine.setQueue(intent.songs, intent.startIndex)
                syncFromEngine()
            }
            is PlaybackIntent.InsertNext -> {
                playbackEngine.insertNext(intent.song)
                syncFromEngine()
                viewModelScope.launch { _uiEffect.emit(PlaybackEffect.ShowToast("已添加到下一首播放")) }
            }
            is PlaybackIntent.RemoveFromQueue -> {
                playbackEngine.removeAt(intent.index)
                syncFromEngine()
            }
            is PlaybackIntent.ReorderQueue -> {
                playbackEngine.reorder(intent.fromIndex, intent.toIndex)
                syncFromEngine()
            }
            is PlaybackIntent.ClearQueue -> clearQueue()
            is PlaybackIntent.ToggleLike -> toggleLike(intent.songId)
            is PlaybackIntent.ToggleFavoriteSong -> settingsRepository.toggleFavorite(intent.song)
            is PlaybackIntent.ToggleFavoritePlaylist -> toggleFavoritePlaylist(intent.playlist)
            is PlaybackIntent.RemoveFavoriteSongs -> removeFavoriteSongs(intent.songs)
            is PlaybackIntent.RemoveFavoritePlaylists -> removeFavoritePlaylists(intent.playlists)
            is PlaybackIntent.SetFullPlayerOpen -> _uiState.update { it.copy(isFullPlayerOpen = intent.open) }
            is PlaybackIntent.SetQueueSheetOpen -> _uiState.update { it.copy(isQueueSheetOpen = intent.open) }
            is PlaybackIntent.SwitchSource -> {
                closeHotChart()
                _uiState.update { it.copy(selectedSource = intent.source) }
            }
            is PlaybackIntent.RefreshLeaderboard -> refreshLeaderboard()
            is PlaybackIntent.OpenPlaylist -> openPlaylist(intent.source, intent.linkOrId, intent.seed)
            PlaybackIntent.CloseOpenedPlaylist -> _uiState.update {
                it.copy(
                    openedPlaylist = null,
                    openingPlaylistError = null,
                    openingPlaylistSource = null
                )
            }
            is PlaybackIntent.PerformSearch -> performSearch(intent.query)
            is PlaybackIntent.PerformPlaylistSearch -> performPlaylistSearch(intent.query)
            is PlaybackIntent.OpenHotChart -> openHotChart(intent.chart)
            PlaybackIntent.CloseHotChart -> closeHotChart()
            is PlaybackIntent.PerformArtistSearch -> performArtistSearch(intent.query)
            is PlaybackIntent.SearchArtistSongs -> searchArtistSongs(intent.artistName)
            is PlaybackIntent.SwitchSearchCategory -> switchSearchCategory(intent.category, intent.query)
            is PlaybackIntent.ImportSourceUrl -> importSourceUrl(intent.url, intent.onSuccess)
            is PlaybackIntent.ImportLocalScript -> importLocalScript(intent.script, intent.onSuccess)
            is PlaybackIntent.ActivateSource -> activateSource(intent.id)
            is PlaybackIntent.RemoveSource -> sourceRepository.removeSource(intent.id)
            PlaybackIntent.ClearSource -> {
                sourceRepository.clearActiveSource()
                _uiState.update { it.copy(activeSourcePackage = null, isImportingSource = false, sourceImportError = null) }
            }
            is PlaybackIntent.OpenSongActions -> _uiState.update { it.copy(songActionTarget = intent.song) }
            is PlaybackIntent.EnqueueDownload ->
                enqueueDownload(intent.songs, intent.quality, intent.skipDownloaded)
            is PlaybackIntent.PrepareFavoritePlaylistDownload ->
                prepareFavoritePlaylistDownload(intent.playlists)
            is PlaybackIntent.EnqueueFavoritePlaylistDownload ->
                enqueueFavoritePlaylistDownload(intent.groups, intent.quality)
            PlaybackIntent.DismissFavoritePlaylistDownload ->
                _uiState.update { it.copy(pendingPlaylistDownload = null) }
            PlaybackIntent.CancelFavoritePlaylistDownload -> cancelFavoritePlaylistDownload()
            PlaybackIntent.RefreshLocalDownloads -> refreshLocalDownloadIndex(force = true)
            is PlaybackIntent.PauseDownload -> downloadRepository.pause(intent.id)
            is PlaybackIntent.ResumeDownload -> downloadRepository.resume(intent.id)
            is PlaybackIntent.RetryDownload -> downloadRepository.retry(intent.id)
            is PlaybackIntent.RetryDownloadWithQuality -> downloadRepository.retryWithQuality(intent.id, intent.quality)
            is PlaybackIntent.RemoveDownload -> downloadRepository.remove(intent.id)
            PlaybackIntent.PauseAllDownloads -> downloadRepository.pauseAll()
            PlaybackIntent.ResumeAllDownloads -> downloadRepository.resumeAll()
            PlaybackIntent.ClearCompletedDownloads -> downloadRepository.clearCompleted()
            is PlaybackIntent.SetDownloadFilter -> _uiState.update { it.copy(downloadFilter = intent.filter) }
            is PlaybackIntent.SetDownloadManagerOpen -> {
                _uiState.update { it.copy(isDownloadManagerOpen = intent.open) }
                // 打开列表时顺手补齐历史记录缺的封面，补到一次就落库。
                if (intent.open) downloadRepository.backfillMissingCovers()
            }
            is PlaybackIntent.UnlockDownloads -> unlockDownloads(intent.code)
            is PlaybackIntent.PlayLocalDownload -> playLocalDownload(intent.taskId)
            is PlaybackIntent.PlayLocalDownloads -> playLocalDownloads(intent.taskIds, intent.startIndex)
            is PlaybackIntent.SetDownloadConcurrency ->
                settingsRepository.setDownloadConcurrency(intent.count)
            is PlaybackIntent.SetDownloadFolder -> {
                if (DownloadFolder.normalize(intent.folder) == null) {
                    viewModelScope.launch { _uiEffect.emit(PlaybackEffect.ShowToast("目录不可用：请填写相对路径")) }
                } else {
                    settingsRepository.setDownloadFolder(intent.folder)
                }
            }
        }
    }

    /**
     * 播放已下载的曲目：直接把落盘文件交给播放器，不取链、不换源、不查在线歌词。
     */
    /** 「本地」页整队列播放：按传入顺序落成队列，缺失文件就地标记并跳过。 */
    private fun playLocalDownloads(taskIds: List<String>, startIndex: Int) {
        if (taskIds.isEmpty()) return
        val byId = downloadRepository.tasks.value.associateBy { it.id }
        val context = runCatching { AuroraApplication.instance }.getOrNull()
        val resolved = mutableListOf<SongItem>()
        var resolvedStart = 0
        var missing = 0
        taskIds.forEachIndexed { index, id ->
            val task = byId[id] ?: return@forEachIndexed
            if (task.status != DownloadStatus.COMPLETED) return@forEachIndexed
            val uri = resolveLocalUri(context, task)
            if (uri == null) {
                missing++
                downloadRepository.markMissing(id)
                return@forEachIndexed
            }
            if (index == startIndex) resolvedStart = resolved.size
            resolved += task.song.copy(
                source = SourceType.LOCAL_ID,
                playUrl = uri,
                picUrl = task.song.picUrl,
                quality = task.quality
            )
        }
        if (resolved.isEmpty()) {
            viewModelScope.launch { _uiEffect.emit(PlaybackEffect.ShowToast("本地文件已不存在，已标记为需要重新下载")) }
            return
        }
        playbackEngine.setQueue(resolved, resolvedStart.coerceIn(0, resolved.lastIndex))
        DebugLogStore.add("DOWNLOAD", "本地队列播放：${resolved.size} 首" + if (missing > 0) "（跳过 $missing 首缺失）" else "")
    }

    private fun playLocalDownload(taskId: String) {
        val task = downloadRepository.tasks.value.firstOrNull { it.id == taskId } ?: return
        if (task.status != DownloadStatus.COMPLETED) return
        val context = runCatching { AuroraApplication.instance }.getOrNull()
        val uri = resolveLocalUri(context, task)
        if (uri == null) {
            downloadRepository.markMissing(taskId)
            viewModelScope.launch { _uiEffect.emit(PlaybackEffect.ShowToast("文件已不存在，已标记为需要重新下载")) }
            return
        }
        val local = task.song.copy(
            source = SourceType.LOCAL_ID,
            playUrl = uri,
            picUrl = task.song.picUrl,
            quality = task.quality
        )
        playbackEngine.setQueue(listOf(local), 0)
        DebugLogStore.add("DOWNLOAD", "本地播放：${task.song.name}")
    }

    /** 文件可能被用户在文件管理器里删掉，播放前先确认可读；与已下载标记共用同一套判定。 */
    private fun resolveLocalUri(context: android.content.Context?, task: DownloadTask): String? =
        LocalFileResolver.uriOrNull(context, task)

    private fun enqueueDownload(songs: List<SongItem>, quality: AudioQuality, skipDownloaded: Boolean) {
        if (!_uiState.value.downloadsUnlocked) {
            viewModelScope.launch { _uiEffect.emit(PlaybackEffect.ShowToast("下载功能尚未解锁")) }
            return
        }
        val candidates = if (skipDownloaded) {
            _uiState.value.localDownloadIndex.withoutDownloaded(songs)
        } else {
            songs
        }
        if (candidates.isEmpty()) {
            viewModelScope.launch { _uiEffect.emit(PlaybackEffect.ShowToast("所选歌曲都已下载，无需重复添加")) }
            return
        }
        val added = downloadRepository.enqueue(candidates, quality)
        viewModelScope.launch {
            val message = if (added > 0) {
                "已加入下载队列：$added 首 · ${quality.tag}"
            } else {
                "这些歌曲已在下载列表中"
            }
            _uiEffect.emit(PlaybackEffect.ShowToast(message))
        }
    }

    /** 单张歌单回源的结果：成功带分组，失败带可读原因，二者互斥；skipped 是本地已下载的曲目数。 */
    private data class PlaylistResolveOutcome(
        val group: DownloadGroup? = null,
        val failure: String? = null,
        val skipped: Int = 0
    )

    /**
     * 收藏歌单长按「下载」：收藏记录只有歌单元信息，先回源把每张歌单的曲目取回来。
     *
     * 每张歌单单独成组，目录在此时按歌单名冻结；后续用户改全局下载目录不会影响
     * 这批已确认的任务。失败歌单只提示，不让整批下载被一张失效歌单拖垮。
     *
     * 选十几二十张时若逐张串行回源，总耗时随张数线性增长（每张一次网络请求），
     * 用户会干等很久且看不到任何反馈。这里用有上限的并发把在途请求压到
     * [PLAYLIST_PREPARE_CONCURRENCY] 路（避免打爆平台接口），并逐张上报进度；
     * 结果按选择顺序汇总，保证目录与曲目顺序稳定。
     */
    private fun prepareFavoritePlaylistDownload(playlists: List<FavoritePlaylist>) {
        if (playlists.isEmpty()) return
        if (!_uiState.value.downloadsUnlocked) {
            viewModelScope.launch { _uiEffect.emit(PlaybackEffect.ShowToast("下载功能尚未解锁")) }
            return
        }
        val requestId = ++playlistDownloadRequestId
        playlistDownloadJob?.cancel()
        playlistDownloadJob = viewModelScope.launch {
            val total = playlists.size
            val startedAt = System.currentTimeMillis()
            DebugLogStore.add("DOWNLOAD", "开始准备收藏歌单下载：$total 张")
            _uiState.update {
                it.copy(
                    isPreparingPlaylistDownload = true,
                    pendingPlaylistDownload = null,
                    playlistDownloadProgress = PlaylistDownloadProgress(done = 0, total = total)
                )
            }
            try {
                val root = settingsRepository.settings.value.downloadFolder
                val index = _uiState.value.localDownloadIndex
                val gate = Semaphore(PLAYLIST_PREPARE_CONCURRENCY)
                val done = java.util.concurrent.atomic.AtomicInteger(0)
                val outcomes = coroutineScope {
                    playlists.map { playlist ->
                        async {
                            gate.withPermit {
                                val outcome = resolvePlaylistGroup(playlist, root, index)
                                if (requestId == playlistDownloadRequestId) {
                                    _uiState.update {
                                        it.copy(
                                            playlistDownloadProgress = PlaylistDownloadProgress(
                                                done = done.incrementAndGet(),
                                                total = total
                                            )
                                        )
                                    }
                                }
                                outcome
                            }
                        }
                    }.awaitAll()
                }
                if (requestId != playlistDownloadRequestId) return@launch
                val groups = outcomes.mapNotNull { it.group }
                val failures = outcomes.mapNotNull { it.failure }
                val skipped = outcomes.sumOf { it.skipped }
                val batch = PlaylistDownloadBatch.of(groups, "下载 ${groups.size} 张歌单")
                DebugLogStore.add(
                    "DOWNLOAD",
                    "收藏歌单准备完成：${groups.size}/$total 张，耗时 ${System.currentTimeMillis() - startedAt}ms"
                )
                _uiState.update { it.copy(pendingPlaylistDownload = batch) }
                if (batch == null) {
                    val message = if (skipped > 0 && failures.isEmpty()) {
                        "所选歌曲都已下载，无需重复添加"
                    } else {
                        "歌单下载准备失败：${failures.firstOrNull() ?: "没有可下载的歌曲"}"
                    }
                    _uiEffect.emit(PlaybackEffect.ShowToast(message))
                } else if (failures.isNotEmpty() || skipped > 0) {
                    _uiEffect.emit(
                        PlaybackEffect.ShowToast(
                            buildString {
                                append("已准备 ${groups.size}/$total 张歌单")
                                if (skipped > 0) append("，跳过 $skipped 首已下载")
                                if (failures.isNotEmpty()) append("，${failures.size} 张解析失败")
                            }
                        )
                    )
                    if (failures.isNotEmpty()) {
                        DebugLogStore.add("DOWNLOAD", "部分收藏歌单未解析：${failures.joinToString("；")}")
                    }
                }
            } finally {
                // 正常结束与异常结束都要收掉进度；取消路径的 requestId 已失效，由取消意图统一清状态。
                if (requestId == playlistDownloadRequestId) {
                    _uiState.update {
                        it.copy(isPreparingPlaylistDownload = false, playlistDownloadProgress = null)
                    }
                }
            }
        }
    }

    private suspend fun resolvePlaylistGroup(
        playlist: FavoritePlaylist,
        root: String,
        index: LocalDownloadIndex
    ): PlaylistResolveOutcome {
        val seed = PlaylistRecommendation(
            id = playlist.id,
            name = playlist.title,
            description = playlist.description,
            coverUrl = playlist.coverUrl,
            playCount = playlist.playCount,
            source = playlist.source,
            songCount = playlist.songCount
        )
        // runCatching 会把 CancellationException 也包成失败，协程取消必须原样抛出，
        // 否则点「取消」后整批还会在后台继续回源。
        val result = runCatching {
            sourceRepository.openPlaylist(playlist.source, playlist.id, seed)
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            Result.failure(error)
        }
        return result.fold(
            onSuccess = { detail ->
                val title = detail.title.ifBlank { playlist.title }
                val candidates = index.withoutDownloaded(detail.songs)
                val skipped = detail.songs.size - candidates.size
                val group = DownloadGroup.forPlaylist(
                    playlist = playlist.copy(title = title),
                    songs = candidates,
                    baseFolder = root
                )
                when {
                    group != null -> PlaylistResolveOutcome(group = group, skipped = skipped)
                    skipped > 0 -> PlaylistResolveOutcome(skipped = skipped)
                    else -> PlaylistResolveOutcome(failure = "《$title》没有可下载的歌曲")
                }
            },
            onFailure = { error ->
                PlaylistResolveOutcome(failure = "《${playlist.title}》：${error.message ?: "解析失败"}")
            }
        )
    }

    /** 放弃当前准备：取消在途请求、递增 requestId 丢弃晚到结果、清掉进度与待确认面板。 */
    private fun cancelFavoritePlaylistDownload() {
        ++playlistDownloadRequestId
        playlistDownloadJob?.cancel()
        playlistDownloadJob = null
        _uiState.update {
            it.copy(
                isPreparingPlaylistDownload = false,
                playlistDownloadProgress = null,
                pendingPlaylistDownload = null
            )
        }
    }

    /** 音质面板确认后按分组入队：每组一首或多首都带自己的 folder。 */
    private fun enqueueFavoritePlaylistDownload(groups: List<DownloadGroup>, quality: AudioQuality) {
        if (groups.isEmpty()) {
            _uiState.update { it.copy(pendingPlaylistDownload = null) }
            return
        }
        if (!_uiState.value.downloadsUnlocked) {
            viewModelScope.launch { _uiEffect.emit(PlaybackEffect.ShowToast("下载功能尚未解锁")) }
            return
        }
        // 面板打开期间可能有别的路径完成了下载，入队前再按最新索引过一次。
        val index = _uiState.value.localDownloadIndex
        var added = 0
        groups.forEach { group ->
            val candidates = index.withoutDownloaded(group.songs)
            if (candidates.isNotEmpty()) {
                added += downloadRepository.enqueue(candidates, quality, folder = group.folder)
            }
        }
        _uiState.update { it.copy(pendingPlaylistDownload = null) }
        viewModelScope.launch {
            val message = if (added > 0) {
                "已加入下载队列：$added 首 · ${groups.size} 张歌单 · ${quality.tag}"
            } else {
                "这些歌曲已在下载列表中"
            }
            _uiEffect.emit(PlaybackEffect.ShowToast(message))
        }
    }

    /**
     * 口令码校验：必须已导入音源，且口令匹配，才写入解锁标记并重建界面。
     */
    private fun unlockDownloads(code: String) {
        viewModelScope.launch {
            val hasSource = sourceRepository.activeSourceId.value != null ||
                sourceRepository.installedSources.value.isNotEmpty()
            when {
                !hasSource -> _uiEffect.emit(PlaybackEffect.ShowToast("请先导入音源后再输入口令码"))
                code.trim() != DOWNLOAD_UNLOCK_CODE ->
                    _uiEffect.emit(PlaybackEffect.ShowToast("口令码不正确"))
                else -> {
                    settingsRepository.setDownloadsUnlocked(true)
                    DebugLogStore.add("DOWNLOAD", "下载功能已解锁")
                    _uiEffect.emit(PlaybackEffect.RelaunchApp)
                }
            }
        }
    }

    /** 有排队或下载中的任务时保活前台服务，全部结束后由服务自行退出。 */
    private fun syncDownloadService(tasks: List<DownloadTask>) {
        val context = runCatching { AuroraApplication.instance }.getOrNull() ?: return
        val hasActive = tasks.any { it.status.isActive }
        if (!DownloadServicePolicy.needsStart(hasActive, DownloadService.isRunning)) return
        runCatching {
            androidx.core.content.ContextCompat.startForegroundService(
                context,
                android.content.Intent(context, DownloadService::class.java)
            )
        }.onFailure { DebugLogStore.add("DOWNLOAD", "下载服务启动失败：${it.message}") }
    }

    private fun clearQueue() {
        playbackEngine.stop()
        syncFromEngine()
    }

    private fun toggleLike(songId: String) {
        val state = _uiState.value
        val song = state.currentSong?.takeIf { it.id == songId }
            ?: state.queue.firstOrNull { it.id == songId }
            ?: state.favoriteSongs.firstOrNull { it.id == songId }
            ?: return
        settingsRepository.toggleFavorite(song)
    }

    /**
     * 收藏 / 取消收藏「歌单」。只改收藏歌单列表，绝不动 [SettingsRepository.favoriteSongs]：
     * 收藏歌单与收藏曲目是两个独立维度，用户收藏一张歌单不等于喜欢它里面的每一首歌。
     */
    private fun toggleFavoritePlaylist(playlist: OpenedPlaylist) {
        if (playlist.id.isBlank()) {
            // 没有平台 ID 就没法再次打开，收藏了也是死记录。
            viewModelScope.launch {
                _uiEffect.emit(PlaybackEffect.ShowToast("这张歌单缺少 ID，无法收藏"))
            }
            return
        }
        val alreadySaved = settingsRepository.isFavoritePlaylist(playlist.source, playlist.id)
        settingsRepository.toggleFavoritePlaylist(playlist.toFavoritePlaylist())
        viewModelScope.launch {
            _uiEffect.emit(
                PlaybackEffect.ShowToast(
                    if (alreadySaved) "已取消收藏歌单" else "已收藏歌单《${playlist.title}》"
                )
            )
        }
    }

    /**
     * 批量取消收藏曲目。一次写盘，而不是逐首调用 [SettingsRepository.toggleFavorite]：
     * 逐首写会让每首歌都重写一遍完整 JSON，选 50 首就是 50 次全量序列化。
     */
    private fun removeFavoriteSongs(songs: List<SongItem>) {
        if (songs.isEmpty()) return
        settingsRepository.removeLikedSongs(songs)
        viewModelScope.launch {
            _uiEffect.emit(PlaybackEffect.ShowToast("已取消收藏 ${songs.size} 首歌曲"))
        }
    }

    /** 批量取消收藏歌单。只动收藏歌单列表，不影响这些歌单里的单曲收藏状态。 */
    private fun removeFavoritePlaylists(playlists: List<FavoritePlaylist>) {
        if (playlists.isEmpty()) return
        settingsRepository.removeFavoritePlaylists(playlists)
        viewModelScope.launch {
            _uiEffect.emit(PlaybackEffect.ShowToast("已取消收藏 ${playlists.size} 张歌单"))
        }
    }

    fun onPlaybackTick(currentMs: Long, durationMs: Long = _uiState.value.durationMs) {        val activeIdx = LyricSyncEngine.findActiveLyricIndex(_uiState.value.lyrics, currentMs)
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

    private fun openPlaylist(
        source: SourceType,
        linkOrId: String,
        seed: PlaylistRecommendation? = null
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isOpeningPlaylist = true, openingPlaylistSource = source, openingPlaylistError = null) }
            sourceRepository.openPlaylist(source, linkOrId, seed).fold(
                onSuccess = { detail ->
                    _uiState.update {
                        it.copy(
                            isOpeningPlaylist = false,
                            openedPlaylist = detail,
                            openingPlaylistError = null
                        )
                    }
                },
                onFailure = { error ->
                    val message = error.message ?: "歌单打开失败"
                    DebugLogStore.add("DISCOVERY", "打开${source.displayName}歌单失败：$message")
                    _uiState.update {
                        it.copy(
                            isOpeningPlaylist = false,
                            openingPlaylistSource = source,
                            openingPlaylistError = message
                        )
                    }
                    // 非弹窗入口（发现页卡片）没有错误展示位，用 Toast 保证失败可见
                    _uiEffect.emit(PlaybackEffect.ShowToast(message))
                }
            )
        }
    }

    private suspend fun refreshRecommendedPlaylists(page: Int = discoveryPage) {
        val requestId = ++playlistRequestId
        _uiState.update { it.copy(isLoadingRecommendations = true, playlistError = null) }
        val platforms = sourceRepository.fetchAllPlatformPlaylists(page)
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
            // 各平台的「推荐位」是固定列表，同一页重复请求只会得到同样歌单；
            // 下拉刷新按页往后取，翻到头再回到第一页，用户才能看到「换了一批」。
            discoveryPage = if (discoveryPage >= DISCOVERY_PAGE_LIMIT) 1 else discoveryPage + 1
            refreshRecommendedPlaylists(discoveryPage)
            if (requestId == leaderboardRequestId) _uiState.update { it.copy(isRefreshingLeaderboard = false) }
        }
    }

    private fun performSearch(query: String) {
        if (_uiState.value.activeHotChart != null) closeHotChart()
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
                onFailure = { error ->
                    _uiState.update { it.copy(searchResults = emptyList(), isSearching = false, searchError = error.message ?: "搜索失败") }
                }
            )
        }
    }

    /** 歌单搜索：与 [performSearch] 同构，独立请求号做竞态保护，互不干扰。 */
    private fun performPlaylistSearch(query: String) {
        val requestId = ++playlistSearchRequestId
        viewModelScope.launch {
            if (query.isBlank()) {
                _uiState.update {
                    it.copy(
                        playlistSearchResults = emptyList(),
                        isSearchingPlaylists = false,
                        searchQuery = "",
                        playlistSearchError = null
                    )
                }
                return@launch
            }
            val source = _uiState.value.selectedSource
            _uiState.update { it.copy(isSearchingPlaylists = true, searchQuery = query, playlistSearchError = null) }
            val result = sourceRepository.searchPlaylistResult(query, source)
            if (requestId != playlistSearchRequestId) return@launch
            result.fold(
                onSuccess = { playlists ->
                    _uiState.update {
                        it.copy(
                            playlistSearchResults = playlists,
                            isSearchingPlaylists = false,
                            playlistSearchError = null
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            playlistSearchResults = emptyList(),
                            isSearchingPlaylists = false,
                            playlistSearchError = error.message ?: "歌单搜索失败"
                        )
                    }
                }
            )
        }
    }

    /** 打开热门榜单：先展示榜单头与加载态，再拉取该平台榜单歌曲。 */
    private fun openHotChart(chart: HotChart) {
        val requestId = ++hotChartRequestId
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    activeHotChart = chart,
                    hotChartSongs = emptyList(),
                    isLoadingHotChart = true,
                    hotChartError = null
                )
            }
            val result = sourceRepository.fetchHotChartResult(chart)
            if (requestId != hotChartRequestId) return@launch
            result.fold(
                onSuccess = { songs ->
                    _uiState.update {
                        it.copy(hotChartSongs = songs, isLoadingHotChart = false, hotChartError = null)
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            hotChartSongs = emptyList(),
                            isLoadingHotChart = false,
                            hotChartError = error.message ?: "榜单加载失败"
                        )
                    }
                }
            )
        }
    }

    /** 歌手搜索：与单曲 / 歌单搜索同构，独立请求号做竞态保护。 */
    private fun performArtistSearch(query: String) {
        val requestId = ++artistSearchRequestId
        viewModelScope.launch {
            if (query.isBlank()) {
                _uiState.update {
                    it.copy(
                        artistSearchResults = emptyList(),
                        isSearchingArtists = false,
                        searchQuery = "",
                        artistSearchError = null
                    )
                }
                return@launch
            }
            val source = _uiState.value.selectedSource
            _uiState.update { it.copy(isSearchingArtists = true, searchQuery = query, artistSearchError = null) }
            val result = sourceRepository.searchArtistResult(query, source)
            if (requestId != artistSearchRequestId) return@launch
            result.fold(
                onSuccess = { artists ->
                    _uiState.update {
                        it.copy(
                            artistSearchResults = artists,
                            isSearchingArtists = false,
                            artistSearchError = null
                        )
                    }
                },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(
                            artistSearchResults = emptyList(),
                            isSearchingArtists = false,
                            artistSearchError = error.message ?: "歌手搜索失败"
                        )
                    }
                }
            )
        }
    }

    private fun closeHotChart() {
        hotChartRequestId++
        _uiState.update {
            it.copy(
                activeHotChart = null,
                hotChartSongs = emptyList(),
                isLoadingHotChart = false,
                hotChartError = null
            )
        }
    }

    /** 点击歌手名称：回到「单曲」分类，把关键词换成歌手名并搜索其歌曲。 */
    private fun searchArtistSongs(artistName: String) {
        if (artistName.isBlank()) return
        _uiState.update { it.copy(searchCategory = SearchCategory.SONG, searchQuery = artistName) }
        performSearch(artistName)
    }

    /** 切换搜索分类；已有查询词时按新分类立即重发，与切平台 tab 的口径一致。 */
    private fun switchSearchCategory(category: SearchCategory, inputQuery: String? = null) {
        if (_uiState.value.searchCategory == category) return
        if (_uiState.value.activeHotChart != null) closeHotChart()
        _uiState.update { it.copy(searchCategory = category) }
        // 优先用输入框当前值：用户可能改了词但没回车，此时旧 searchQuery 已与界面不一致。
        val query = inputQuery?.takeIf { it.isNotBlank() } ?: _uiState.value.searchQuery
        if (query.isNotBlank()) {
            when (category) {
                SearchCategory.PLAYLIST -> performPlaylistSearch(query)
                SearchCategory.ARTIST -> performArtistSearch(query)
                SearchCategory.SONG -> performSearch(query)
            }
        }
    }

    private fun activateSource(id: String) {
        viewModelScope.launch {
            val activated = sourceRepository.activateSource(id)
            if (activated) {
                _uiEffect.emit(PlaybackEffect.ShowToast("已切换音源：${sourceRepository.currentPackageInfo.value?.name.orEmpty()}"))
            } else {
                _uiEffect.emit(PlaybackEffect.ShowToast("音源切换失败：${sourceRepository.lastSourceError ?: "无法加载脚本文件"}"))
            }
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
                _uiEffect.emit(PlaybackEffect.ShowToast("音源加载成功: ${meta.name}"))
                onSuccess()
                refreshLeaderboard()
            }.onFailure { err ->
                val details = "${err::class.java.simpleName}: ${err.message ?: "未知错误"}"
                _uiState.update { it.copy(isImportingSource = false, sourceImportError = details) }
                DebugLogStore.add("SOURCE", "在线音源导入失败：$details")
                _uiEffect.emit(PlaybackEffect.ShowToast("音源导入失败: ${err.message}"))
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
                _uiEffect.emit(PlaybackEffect.ShowToast("本地脚本导入成功"))
                onSuccess()
                refreshLeaderboard()
            } else {
                val details = sourceRepository.lastSourceError ?: "脚本执行或初始化失败"
                _uiState.update { it.copy(isImportingSource = false, sourceImportError = details) }
                DebugLogStore.add("SOURCE", "本地音源导入失败：$details")
                _uiEffect.emit(PlaybackEffect.ShowToast("音源加载失败：$details"))
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        sleepTimerJob?.cancel()
        // 只释放内存副本；磁盘链接缓存保留，下次启动仍可命中。
        sourceRepository.clearMemoryCache()
    }

    private companion object {
        /** 发现页最多翻到第几页，超出后回到第一页循环。 */
        const val DISCOVERY_PAGE_LIMIT = 5

        /** 下载功能的解锁口令。 */
        const val DOWNLOAD_UNLOCK_CODE = "666"

        /** 批量准备收藏歌单时同时在途的回源请求数：并发提速，同时避免触发平台限流。 */
        const val PLAYLIST_PREPARE_CONCURRENCY = 4
    }
}
