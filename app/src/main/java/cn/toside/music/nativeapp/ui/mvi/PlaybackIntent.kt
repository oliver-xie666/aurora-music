package cn.toside.music.nativeapp.ui.mvi

import cn.toside.music.nativeapp.data.repository.OpenedPlaylist
import cn.toside.music.nativeapp.data.repository.PlaylistRecommendation
import cn.toside.music.nativeapp.domain.download.DownloadGroup
import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.DownloadFilter
import cn.toside.music.nativeapp.domain.model.FavoritePlaylist
import cn.toside.music.nativeapp.domain.model.HotChart
import cn.toside.music.nativeapp.domain.model.PlayMode
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.domain.model.SourceType

/**
 * User intents and lifecycle actions dispatched to PlaybackViewModel.
 */
sealed interface PlaybackIntent {
    data class Play(val song: SongItem) : PlaybackIntent
    data class PlayAt(val index: Int) : PlaybackIntent
    data object TogglePlayPause : PlaybackIntent
    data object Next : PlaybackIntent
    data object Previous : PlaybackIntent
    data class SeekTo(val positionMs: Long) : PlaybackIntent
    data class SetPlayMode(val mode: PlayMode) : PlaybackIntent
    data object TogglePlayMode : PlaybackIntent
    data class SetQueue(val songs: List<SongItem>, val startIndex: Int = 0) : PlaybackIntent
    data class InsertNext(val song: SongItem) : PlaybackIntent
    data class RemoveFromQueue(val index: Int) : PlaybackIntent
    data class ReorderQueue(val fromIndex: Int, val toIndex: Int) : PlaybackIntent
    data object ClearQueue : PlaybackIntent
    data class ToggleLike(val songId: String) : PlaybackIntent
    data class ToggleFavoriteSong(val song: SongItem) : PlaybackIntent
    /** 批量取消收藏曲目（「我的 → 收藏曲目」批量态）。 */
    data class RemoveFavoriteSongs(val songs: List<SongItem>) : PlaybackIntent
    /** 收藏 / 取消收藏整张歌单本体；不会顺带收藏歌单里的曲子。 */
    data class ToggleFavoritePlaylist(val playlist: OpenedPlaylist) : PlaybackIntent
    /** 批量取消收藏歌单（「我的 → 收藏歌单」批量态）。 */
    data class RemoveFavoritePlaylists(val playlists: List<FavoritePlaylist>) : PlaybackIntent
    data class SetFullPlayerOpen(val open: Boolean) : PlaybackIntent
    data class SetQueueSheetOpen(val open: Boolean) : PlaybackIntent
    data class SwitchSource(val source: SourceType) : PlaybackIntent
    data class OpenPlaylist(
        val source: SourceType,
        val linkOrId: String,
        val seed: PlaylistRecommendation? = null
    ) : PlaybackIntent
    data object CloseOpenedPlaylist : PlaybackIntent
    // Real Data & Source Intents
    data object RefreshLeaderboard : PlaybackIntent
    data class PerformSearch(val query: String) : PlaybackIntent
    data class PerformPlaylistSearch(val query: String) : PlaybackIntent
    /** 打开搜索页热门榜单并拉取榜单歌曲。 */
    data class OpenHotChart(val chart: HotChart) : PlaybackIntent
    data object CloseHotChart : PlaybackIntent
    data class PerformArtistSearch(val query: String) : PlaybackIntent
    /** 点击歌手结果：切到「单曲」分类并按歌手名搜索其歌曲。 */
    data class SearchArtistSongs(val artistName: String) : PlaybackIntent
    data class SwitchSearchCategory(
        val category: SearchCategory,
        /** 输入框当前值；为 null 时退回上次已提交的关键词。 */
        val query: String? = null
    ) : PlaybackIntent
    data class ImportSourceUrl(val url: String, val onSuccess: () -> Unit = {}) : PlaybackIntent
    data class ImportLocalScript(val script: String, val onSuccess: () -> Unit = {}) : PlaybackIntent
    data object ClearSource : PlaybackIntent
    data class ActivateSource(val id: String) : PlaybackIntent
    data class RemoveSource(val id: String) : PlaybackIntent
    // 下载
    data class OpenSongActions(val song: SongItem?) : PlaybackIntent
    data class EnqueueDownload(
        val songs: List<SongItem>,
        val quality: AudioQuality,
        /** 「我的」页发起的批量下载要跳过本地已有可读副本的曲目。 */
        val skipDownloaded: Boolean = false
    ) : PlaybackIntent
    /** 长按收藏歌单：回源解析每张歌单的曲目，准备「每歌单一个目录」的下载批次。 */
    data class PrepareFavoritePlaylistDownload(val playlists: List<FavoritePlaylist>) : PlaybackIntent
    data class EnqueueFavoritePlaylistDownload(
        val groups: List<DownloadGroup>,
        val quality: AudioQuality
    ) : PlaybackIntent
    data object DismissFavoritePlaylistDownload : PlaybackIntent
    /** 准备阶段耗时过长时允许中途放弃，不等整批歌单全部回源。 */
    data object CancelFavoritePlaylistDownload : PlaybackIntent
    data class PauseDownload(val id: String) : PlaybackIntent
    data class ResumeDownload(val id: String) : PlaybackIntent
    data class RetryDownload(val id: String) : PlaybackIntent
    data class RetryDownloadWithQuality(val id: String, val quality: AudioQuality) : PlaybackIntent
    data class RemoveDownload(val id: String) : PlaybackIntent
    data object PauseAllDownloads : PlaybackIntent
    data object ResumeAllDownloads : PlaybackIntent
    data object ClearCompletedDownloads : PlaybackIntent
    data class SetDownloadFilter(val filter: DownloadFilter) : PlaybackIntent
    data class SetDownloadManagerOpen(val open: Boolean) : PlaybackIntent
    data class UnlockDownloads(val code: String) : PlaybackIntent
    data class PlayLocalDownload(val taskId: String) : PlaybackIntent
    /** 从「本地」页整张歌单或未归组列表发起播放，队列里都是本地已落盘曲目。 */
    data class PlayLocalDownloads(val taskIds: List<String>, val startIndex: Int = 0) : PlaybackIntent
    data class SetDownloadConcurrency(val count: Int) : PlaybackIntent
    data class SetDownloadFolder(val folder: String) : PlaybackIntent
    /** 回到前台时重查已完成任务的本地文件是否还在，及时撤掉被外部删除曲目的已下载标记。 */
    data object RefreshLocalDownloads : PlaybackIntent
}
