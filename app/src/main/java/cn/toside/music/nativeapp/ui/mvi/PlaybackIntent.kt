package cn.toside.music.nativeapp.ui.mvi

import cn.toside.music.nativeapp.data.repository.PlaylistRecommendation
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
    data class CollectPlaylist(val songs: List<SongItem>) : PlaybackIntent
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
    data class ImportSourceUrl(val url: String, val onSuccess: () -> Unit = {}) : PlaybackIntent
    data class ImportLocalScript(val script: String, val onSuccess: () -> Unit = {}) : PlaybackIntent
    data object ClearSource : PlaybackIntent
    data class ActivateSource(val id: String) : PlaybackIntent
    data class RemoveSource(val id: String) : PlaybackIntent
}
