package cn.toside.music.nativeapp.ui.mvi

import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.PlayMode
import cn.toside.music.nativeapp.domain.model.PlayerStatus
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.domain.player.PlaybackQueueManager
import cn.toside.music.nativeapp.data.repository.SourceRepository
import cn.toside.music.nativeapp.data.repository.SourcePackageInfo
import cn.toside.music.nativeapp.data.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var queueManager: PlaybackQueueManager
    private lateinit var viewModel: PlaybackViewModel

    private val sampleSongs = listOf(
        SongItem(id = "1", name = "Song 1", singer = "Singer A", durationMs = 200_000L),
        SongItem(id = "2", name = "Song 2", singer = "Singer B", durationMs = 180_000L),
        SongItem(id = "3", name = "Song 3", singer = "Singer C", durationMs = 240_000L)
    )

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        queueManager = PlaybackQueueManager()
        viewModel = PlaybackViewModel(queueManager = queueManager)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun testInitialUiState() {
        val state = viewModel.uiState.value
        assertThat(state.currentSong).isNull()
        assertThat(state.queue).isEmpty()
        assertThat(state.playerStatus).isEqualTo(PlayerStatus.IDLE)
        assertThat(state.isPlaying).isFalse()
    }

    @Test
    fun testSetQueueAndAutoPlay() = runTest(testDispatcher) {
        viewModel.onIntent(PlaybackIntent.SetQueue(sampleSongs, startIndex = 0))
        testDispatcher.scheduler.advanceUntilIdle()

        val state = viewModel.uiState.value
        assertThat(state.queue).hasSize(3)
        assertThat(state.currentSong?.id).isEqualTo("1")
        // JVM tests have no Android MediaPlayer; the UI must not claim playback without audio.
        assertThat(state.isPlaying).isFalse()
        assertThat(state.playerStatus).isEqualTo(PlayerStatus.ERROR)
        assertThat(state.durationMs).isEqualTo(200_000L)
        assertThat(state.lyrics).isEmpty()
    }

    @Test
    fun testTogglePlayPause() = runTest(testDispatcher) {
        viewModel.onIntent(PlaybackIntent.SetQueue(sampleSongs, startIndex = 0))
        testDispatcher.scheduler.advanceUntilIdle()
        assertThat(viewModel.uiState.value.isPlaying).isFalse()
        assertThat(viewModel.uiState.value.playerStatus).isEqualTo(PlayerStatus.ERROR)

        // A missing native player must not transition into a fake playing/paused state.
        viewModel.onIntent(PlaybackIntent.TogglePlayPause)
        assertThat(viewModel.uiState.value.playerStatus).isEqualTo(PlayerStatus.ERROR)
        assertThat(viewModel.uiState.value.isPlaying).isFalse()
    }

    @Test
    fun testNextAndPrevious() = runTest(testDispatcher) {
        viewModel.onIntent(PlaybackIntent.SetQueue(sampleSongs, startIndex = 0))
        testDispatcher.scheduler.advanceUntilIdle()
        assertThat(viewModel.uiState.value.currentSong?.id).isEqualTo("1")

        viewModel.onIntent(PlaybackIntent.Next)
        testDispatcher.scheduler.advanceUntilIdle()
        assertThat(viewModel.uiState.value.currentSong?.id).isEqualTo("2")

        viewModel.onIntent(PlaybackIntent.Previous)
        testDispatcher.scheduler.advanceUntilIdle()
        assertThat(viewModel.uiState.value.currentSong?.id).isEqualTo("1")
    }

    @Test
    fun testSeekTo() = runTest(testDispatcher) {
        viewModel.onIntent(PlaybackIntent.SetQueue(sampleSongs, startIndex = 0))
        testDispatcher.scheduler.advanceUntilIdle()

        viewModel.onIntent(PlaybackIntent.SeekTo(50_000L))
        assertThat(viewModel.uiState.value.currentPositionMs).isEqualTo(50_000L)
        assertThat(viewModel.uiState.value.progressRatio).isEqualTo(50_000f / 200_000f)
    }

    @Test
    fun testTogglePlayMode() = runTest(testDispatcher) {
        assertThat(viewModel.uiState.value.playMode).isEqualTo(PlayMode.LIST_LOOP)

        viewModel.onIntent(PlaybackIntent.TogglePlayMode)
        assertThat(viewModel.uiState.value.playMode).isEqualTo(PlayMode.SINGLE_LOOP)

        viewModel.onIntent(PlaybackIntent.TogglePlayMode)
        assertThat(viewModel.uiState.value.playMode).isEqualTo(PlayMode.SHUFFLE)

        viewModel.onIntent(PlaybackIntent.TogglePlayMode)
        assertThat(viewModel.uiState.value.playMode).isEqualTo(PlayMode.LIST_LOOP)
    }

    @Test
    fun testInsertNext() = runTest(testDispatcher) {
        viewModel.onIntent(PlaybackIntent.SetQueue(sampleSongs, startIndex = 0))
        testDispatcher.scheduler.advanceUntilIdle()

        val bonus = SongItem(id = "bonus", name = "Bonus", singer = "VIP", durationMs = 120_000L)
        viewModel.onIntent(PlaybackIntent.InsertNext(bonus))

        assertThat(viewModel.uiState.value.queue).hasSize(4)
        assertThat(viewModel.uiState.value.queue[1].id).isEqualTo("bonus")
    }

    @Test
    fun testFullPlayerVisibility() {
        assertThat(viewModel.uiState.value.isFullPlayerOpen).isFalse()
        viewModel.onIntent(PlaybackIntent.SetFullPlayerOpen(true))
        assertThat(viewModel.uiState.value.isFullPlayerOpen).isTrue()
        viewModel.onIntent(PlaybackIntent.SetFullPlayerOpen(false))
        assertThat(viewModel.uiState.value.isFullPlayerOpen).isFalse()
    }

    @Test
    fun testClearQueue() = runTest(testDispatcher) {
        viewModel.onIntent(PlaybackIntent.SetQueue(sampleSongs, startIndex = 0))
        testDispatcher.scheduler.advanceUntilIdle()
        assertThat(viewModel.uiState.value.queue).isNotEmpty()

        viewModel.onIntent(PlaybackIntent.ClearQueue)
        val state = viewModel.uiState.value
        assertThat(state.queue).isEmpty()
        assertThat(state.currentSong).isNull()
        assertThat(state.playerStatus).isEqualTo(PlayerStatus.STOPPED)
    }

    @Test
    fun testZeroHardcodedMockData() {
        val state = viewModel.uiState.value
        assertThat(state.leaderboardSongs).isEmpty()
        assertThat(state.searchResults).isEmpty()
        assertThat(state.queue).isEmpty()
    }

    @Test
    fun testToggleLike() = runTest(testDispatcher) {
        viewModel.onIntent(PlaybackIntent.SetQueue(sampleSongs, startIndex = 0))
        testDispatcher.scheduler.advanceUntilIdle()

        viewModel.onIntent(PlaybackIntent.ToggleLike("1"))
        testDispatcher.scheduler.advanceUntilIdle()
        assertThat(viewModel.uiState.value.currentSong?.isLiked).isTrue()
        assertThat(viewModel.uiState.value.queue.first().isLiked).isTrue()

        viewModel.onIntent(PlaybackIntent.ToggleLike("1"))
        testDispatcher.scheduler.advanceUntilIdle()
        assertThat(viewModel.uiState.value.currentSong?.isLiked).isFalse()
        assertThat(viewModel.uiState.value.favoriteSongs).isEmpty()
    }

    @Test
    fun testFavoriteCanBeToggledOffQueue() = runTest(testDispatcher) {
        viewModel.onIntent(PlaybackIntent.SetQueue(sampleSongs, startIndex = 0))
        testDispatcher.scheduler.advanceUntilIdle()
        viewModel.onIntent(PlaybackIntent.ToggleLike("1"))
        testDispatcher.scheduler.advanceUntilIdle()
        viewModel.onIntent(PlaybackIntent.ClearQueue)
        viewModel.onIntent(PlaybackIntent.ToggleLike("1"))
        testDispatcher.scheduler.advanceUntilIdle()
        assertThat(viewModel.uiState.value.favoriteSongs).isEmpty()
    }

    @Test
    fun searchFailureIsNotReportedAsNoResults() = runTest(testDispatcher) {
        val sourceRepository = mockk<SourceRepository>()
        every { sourceRepository.currentPackageInfo } returns MutableStateFlow<SourcePackageInfo?>(null)
        every { sourceRepository.installedSources } returns MutableStateFlow(emptyList())
        every { sourceRepository.activeSourceId } returns MutableStateFlow<String?>(null)
        coEvery { sourceRepository.fetchAllPlatformPlaylists(any()) } returns listOf(
            cn.toside.music.nativeapp.data.repository.PlatformPlaylists(
                cn.toside.music.nativeapp.domain.model.SourceType.KW,
                emptyList(),
                "network offline"
            )
        )
        coEvery { sourceRepository.searchMusicResult(any(), any()) } returns Result.failure(IllegalStateException("network offline"))
        viewModel = PlaybackViewModel(
            queueManager = PlaybackQueueManager(),
            sourceRepository = sourceRepository,
            settingsRepository = SettingsRepository()
        )

        viewModel.onIntent(PlaybackIntent.PerformSearch("test"))
        testDispatcher.scheduler.advanceUntilIdle()
        assertThat(viewModel.uiState.value.searchResults).isEmpty()
        assertThat(viewModel.uiState.value.searchError).isEqualTo("network offline")

        viewModel.onIntent(PlaybackIntent.RefreshLeaderboard)
        testDispatcher.scheduler.advanceUntilIdle()
        assertThat(viewModel.uiState.value.isRefreshingLeaderboard).isFalse()
        assertThat(viewModel.uiState.value.playlistError).contains("没有获取到推荐歌单")
        assertThat(viewModel.uiState.value.platformPlaylists).hasSize(1)
    }

    @Test
    fun testSearchBlankQueryClearsResults() = runTest(testDispatcher) {
        viewModel.onIntent(PlaybackIntent.PerformSearch(""))
        testDispatcher.scheduler.advanceUntilIdle()
        assertThat(viewModel.uiState.value.searchResults).isEmpty()
        assertThat(viewModel.uiState.value.isSearching).isFalse()
    }

    /**
     * 输入框有新词但未回车时切分类，请求词必须取输入框当前值，而不是上一次已提交的关键词。
     * 对应 Issue #IL1ZB0。
     */
    @Test
    fun switchSearchCategoryUsesCurrentInputKeyword() = runTest(testDispatcher) {
        val sourceRepository = mockk<SourceRepository>()
        every { sourceRepository.currentPackageInfo } returns MutableStateFlow<SourcePackageInfo?>(null)
        every { sourceRepository.installedSources } returns MutableStateFlow(emptyList())
        every { sourceRepository.activeSourceId } returns MutableStateFlow<String?>(null)
        coEvery { sourceRepository.fetchAllPlatformPlaylists(any()) } returns emptyList()
        coEvery { sourceRepository.searchMusicResult(any(), any()) } returns Result.success(emptyList())
        coEvery { sourceRepository.searchPlaylistResult(any(), any()) } returns Result.success(emptyList())
        viewModel = PlaybackViewModel(
            queueManager = PlaybackQueueManager(),
            sourceRepository = sourceRepository,
            settingsRepository = SettingsRepository()
        )

        viewModel.onIntent(PlaybackIntent.PerformSearch("晴天"))
        testDispatcher.scheduler.advanceUntilIdle()

        viewModel.onIntent(PlaybackIntent.SwitchSearchCategory(SearchCategory.PLAYLIST, "夜曲"))
        testDispatcher.scheduler.advanceUntilIdle()

        coVerify(exactly = 1) { sourceRepository.searchPlaylistResult("夜曲", any()) }
        coVerify(exactly = 0) { sourceRepository.searchPlaylistResult("晴天", any()) }
        assertThat(viewModel.uiState.value.searchQuery).isEqualTo("夜曲")
        assertThat(viewModel.uiState.value.searchCategory).isEqualTo(SearchCategory.PLAYLIST)
    }
}
