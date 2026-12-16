package cn.toside.music.nativeapp.ui.mvi

import cn.toside.music.nativeapp.data.repository.ArtistItem
import cn.toside.music.nativeapp.data.repository.InstalledSource
import cn.toside.music.nativeapp.data.repository.OpenedPlaylist
import cn.toside.music.nativeapp.data.repository.PlatformPlaylists
import cn.toside.music.nativeapp.data.repository.PlaylistRecommendation
import cn.toside.music.nativeapp.data.repository.SourcePackageInfo
import cn.toside.music.nativeapp.domain.download.LocalDownloadIndex
import cn.toside.music.nativeapp.domain.download.PlaylistDownloadBatch
import cn.toside.music.nativeapp.domain.local.LocalLibrary
import cn.toside.music.nativeapp.domain.model.DownloadFilter
import cn.toside.music.nativeapp.domain.model.DownloadTask
import cn.toside.music.nativeapp.domain.model.FavoritePlaylist
import cn.toside.music.nativeapp.domain.model.HotChart
import cn.toside.music.nativeapp.domain.model.LyricLine
import cn.toside.music.nativeapp.domain.model.PlayMode
import cn.toside.music.nativeapp.domain.model.PlayerStatus
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.domain.model.SourceType

/**
 * 收藏歌单批量下载的准备进度：回源读取 N 张歌单曲目时给用户看的实时反馈。
 * [done] 只增不减，包含解析失败的歌单；[ratio] 供进度条使用。
 */
data class PlaylistDownloadProgress(val done: Int, val total: Int) {
    val ratio: Float get() = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)
}

/** 搜索页分类：单曲 / 歌单 / 歌手。 */
enum class SearchCategory(val label: String) {
    SONG("单曲"),
    PLAYLIST("歌单"),
    ARTIST("歌手")
}

/**
 * Single Source of Truth for Aurora Music App State.
 * Fully immutable state rendered by Compose and background services.
 */
data class PlaybackUiState(
    val currentSong: SongItem? = null,
    /** 正在取链/等待播放器准备的下一首；底栏仍以 [currentSong] 显示真实在播曲目。 */
    val pendingSong: SongItem? = null,
    val queue: List<SongItem> = emptyList(),
    val currentIndex: Int = -1,
    val playerStatus: PlayerStatus = PlayerStatus.IDLE,
    val playMode: PlayMode = PlayMode.LIST_LOOP,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val lyrics: List<LyricLine> = emptyList(),
    val lyricSongKey: String = "",
    val activeLyricIndex: Int = -1,
    val lineProgress: Float = 0f,
    val isFullPlayerOpen: Boolean = false,
    val isQueueSheetOpen: Boolean = false,
    val selectedSource: SourceType = SourceType.KW,
    val errorMessage: String? = null,
    // Real dynamic datasets (zero hardcoded mock data)
    val leaderboardSongs: List<SongItem> = emptyList(),
    val isRefreshingLeaderboard: Boolean = false,
    val leaderboardError: String? = null,
    val platformPlaylists: List<PlatformPlaylists> = emptyList(),
    val playlistError: String? = null,
    val isLoadingRecommendations: Boolean = false,
    val isOpeningPlaylist: Boolean = false,
    val openingPlaylistError: String? = null,
    val openingPlaylistSource: SourceType? = null,
    val platformPlaylistErrors: Map<SourceType, String> = emptyMap(),
    val openedPlaylist: OpenedPlaylist? = null,
    val searchResults: List<SongItem> = emptyList(),
    val isSearching: Boolean = false,
    val searchError: String? = null,
    val searchQuery: String = "",
    // 歌单搜索（docs/features/11-playlist-search.md）
    val searchCategory: SearchCategory = SearchCategory.SONG,
    val playlistSearchResults: List<PlaylistRecommendation> = emptyList(),
    val isSearchingPlaylists: Boolean = false,
    val playlistSearchError: String? = null,
    // 搜索页热门榜单（docs/features/19-search-hot-charts.md）
    val activeHotChart: HotChart? = null,
    val hotChartSongs: List<SongItem> = emptyList(),
    val isLoadingHotChart: Boolean = false,
    val hotChartError: String? = null,
    // 歌手搜索（docs/features/18-artist-search.md）
    val artistSearchResults: List<ArtistItem> = emptyList(),
    val isSearchingArtists: Boolean = false,
    val artistSearchError: String? = null,
    val activeSourcePackage: SourcePackageInfo? = null,
    val installedSources: List<InstalledSource> = emptyList(),
    val activeSourceId: String? = null,
    val isImportingSource: Boolean = false,
    val sourceImportError: String? = null,
    val favoriteSongs: List<SongItem> = emptyList(),
    /** 收藏的歌单本体（最近收藏在前），与 [favoriteSongs] 是两个独立维度。 */
    val favoritePlaylists: List<FavoritePlaylist> = emptyList(),
    // 下载
    val downloadsUnlocked: Boolean = false,
    val downloadTasks: List<DownloadTask> = emptyList(),
    /** 下载记录还在从磁盘恢复；下载页此时应显示载入中，而不是「还没有下载」。 */
    val downloadRestoring: Boolean = false,
    val downloadFilter: DownloadFilter = DownloadFilter.ALL,
    val isDownloadManagerOpen: Boolean = false,
    /** 同时下载数量上限，来自设置。 */
    val downloadConcurrency: Int = 1,
    /** 下载目录（相对外部存储），来自设置。 */
    val downloadFolder: String = "Music/Aurora",
    /** 长按歌曲后弹出的操作面板所针对的歌曲。 */
    val songActionTarget: SongItem? = null,
    /** 收藏歌单解析完成后、等待选音质的下载批次。 */
    val pendingPlaylistDownload: PlaylistDownloadBatch? = null,
    /** 正在回源读取收藏歌单里的曲目。 */
    val isPreparingPlaylistDownload: Boolean = false,
    /** 准备期间的实时进度，选得多时不能让用户干等；结束时置空。 */
    val playlistDownloadProgress: PlaylistDownloadProgress? = null,
    /** 本地已下载且文件仍可读的曲目，供收藏列表打标记与批量入队去重。 */
    val localDownloadIndex: LocalDownloadIndex = LocalDownloadIndex(),
    /** 「本地」页数据：按目录归类的已下载歌单 + 未归入歌单的散曲。 */
    val localLibrary: LocalLibrary = LocalLibrary()
) {
    val isPlaying: Boolean
        get() = playerStatus == PlayerStatus.PLAYING

    val isBuffering: Boolean
        get() = playerStatus == PlayerStatus.BUFFERING || playerStatus == PlayerStatus.PREPARING

    val progressRatio: Float
        get() = if (durationMs > 0L) (currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}
