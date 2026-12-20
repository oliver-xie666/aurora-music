package cn.toside.music.nativeapp.ui.mvi

import cn.toside.music.nativeapp.data.repository.AppSettings
import cn.toside.music.nativeapp.data.repository.OpenedPlaylist
import cn.toside.music.nativeapp.data.repository.SettingsRepository
import cn.toside.music.nativeapp.data.repository.SourceRepository
import cn.toside.music.nativeapp.domain.model.FavoritePlaylist
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.domain.model.SourceType
import cn.toside.music.nativeapp.domain.player.PlaybackQueueManager
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * 收藏歌单批量下载：选择十几二十张歌单时，准备阶段必须并发回源、并把进度暴露给 UI。
 *
 * 观察的是用户可感知的结果：等待时间不再随歌单数线性增长、等待期间有进度、
 * 取消后不再弹出音质面板、已解析成功的歌单按选择顺序成组。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FavoritePlaylistDownloadProgressTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var sourceRepository: SourceRepository

    private fun song(id: String) = SongItem(id = id, name = "歌曲$id", singer = "歌手", source = "kw")

    private fun playlist(id: String) = FavoritePlaylist(id = id, title = "歌单$id", source = SourceType.KW)

    private fun detail(id: String) = OpenedPlaylist(
        title = "歌单$id",
        source = SourceType.KW,
        id = id,
        songs = listOf(song(id))
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        sourceRepository = mockk(relaxed = true)
        every { sourceRepository.currentPackageInfo } returns MutableStateFlow(null)
        every { sourceRepository.installedSources } returns MutableStateFlow(emptyList())
        every { sourceRepository.activeSourceId } returns MutableStateFlow(null)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(): PlaybackViewModel = PlaybackViewModel(
        queueManager = PlaybackQueueManager(),
        sourceRepository = sourceRepository,
        settingsRepository = SettingsRepository(
            initialSettings = AppSettings(downloadsUnlocked = true, downloadFolder = "Music/Custom")
        )
    )

    /** 每张歌单模拟一次 100ms 的网络请求，并记录同时在途的最大数量。 */
    private fun stubOpenPlaylist(delayMs: Long = 100L, onCall: (String) -> Unit = {}): AtomicInteger {
        val inFlight = AtomicInteger(0)
        val peak = AtomicInteger(0)
        coEvery { sourceRepository.openPlaylist(any(), any(), any()) } coAnswers {
            val id = arg<String>(1)
            onCall(id)
            peak.updateAndGet { maxOf(it, inFlight.incrementAndGet()) }
            delay(delayMs)
            inFlight.decrementAndGet()
            Result.success(detail(id))
        }
        return peak
    }

    @Test
    fun preparingManyPlaylistsResolvesConcurrently() = runTest(testDispatcher) {
        val peak = stubOpenPlaylist()
        val vm = viewModel()
        advanceUntilIdle()

        vm.onIntent(PlaybackIntent.PrepareFavoritePlaylistDownload((1..8).map { playlist("p$it") }))
        runCurrent()
        // 串行实现只有一张歌单在途，且 8 张要累计 800ms；并发实现应明显更快。
        assertThat(peak.get()).isAtLeast(2)
        advanceUntilIdle()

        assertThat(testScheduler.currentTime).isLessThan(800L)
        val batch = vm.uiState.value.pendingPlaylistDownload
        assertThat(batch).isNotNull()
        assertThat(batch!!.groups.map { it.key }).containsExactlyElementsIn((1..8).map { "kw:p$it" }).inOrder()
        assertThat(peak.get()).isAtMost(4)
    }

    @Test
    fun preparingReportsProgressAndClearsItWhenDone() = runTest(testDispatcher) {
        stubOpenPlaylist(delayMs = 50L)
        val vm = viewModel()
        advanceUntilIdle()
        val observedDone = mutableListOf<Int>()
        val collector = launch { vm.uiState.collect { it.playlistDownloadProgress?.let { p -> observedDone += p.done } } }

        vm.onIntent(PlaybackIntent.PrepareFavoritePlaylistDownload((1..5).map { playlist("p$it") }))
        runCurrent()
        assertThat(vm.uiState.value.playlistDownloadProgress).isNotNull()
        assertThat(vm.uiState.value.playlistDownloadProgress!!.total).isEqualTo(5)
        assertThat(vm.uiState.value.isPreparingPlaylistDownload).isTrue()

        advanceTimeBy(50L)
        runCurrent()
        advanceUntilIdle()

        assertThat(observedDone).isNotEmpty()
        assertThat(observedDone.last()).isEqualTo(5)
        assertThat(observedDone).isInOrder()
        assertThat(vm.uiState.value.playlistDownloadProgress).isNull()
        assertThat(vm.uiState.value.isPreparingPlaylistDownload).isFalse()
        collector.cancel()
    }

    @Test
    fun cancelPreparationDropsLateResultsAndPanel() = runTest(testDispatcher) {
        stubOpenPlaylist(delayMs = 10_000L)
        val vm = viewModel()
        advanceUntilIdle()

        vm.onIntent(PlaybackIntent.PrepareFavoritePlaylistDownload((1..3).map { playlist("p$it") }))
        runCurrent()
        assertThat(vm.uiState.value.playlistDownloadProgress!!.total).isEqualTo(3)

        vm.onIntent(PlaybackIntent.CancelFavoritePlaylistDownload)
        advanceUntilIdle()

        assertThat(vm.uiState.value.playlistDownloadProgress).isNull()
        assertThat(vm.uiState.value.isPreparingPlaylistDownload).isFalse()
        assertThat(vm.uiState.value.pendingPlaylistDownload).isNull()
    }

    @Test
    fun partialFailureKeepsSuccessfulPlaylistsInSelectionOrder() = runTest(testDispatcher) {
        coEvery { sourceRepository.openPlaylist(any(), any(), any()) } coAnswers {
            val id = arg<String>(1)
            delay(20L)
            if (id == "p2") Result.failure(IllegalStateException("平台未返回歌曲"))
            else Result.success(detail(id))
        }
        val vm = viewModel()
        advanceUntilIdle()

        vm.onIntent(PlaybackIntent.PrepareFavoritePlaylistDownload((1..3).map { playlist("p$it") }))
        advanceUntilIdle()

        val batch = vm.uiState.value.pendingPlaylistDownload
        assertThat(batch).isNotNull()
        assertThat(batch!!.groups.map { it.key }).containsExactly("kw:p1", "kw:p3").inOrder()
        assertThat(vm.uiState.value.playlistDownloadProgress).isNull()
    }
}
