package cn.toside.music.nativeapp.ui.mvi

import cn.toside.music.nativeapp.data.repository.AppSettings
import cn.toside.music.nativeapp.data.repository.OpenedPlaylist
import cn.toside.music.nativeapp.data.repository.SettingsRepository
import cn.toside.music.nativeapp.data.repository.SourceRepository
import cn.toside.music.nativeapp.domain.model.AudioQuality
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

/**
 * Issue #IL31JE：收藏歌单长按「下载」必须回源取曲目，并给每张歌单单独建目录。
 *
 * 本用例观察 ViewModel 暴露的状态与下载任务，验证用户可观察的结果：
 * 音质面板拿到所有曲目，确认后每首任务带上所属歌单目录。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FavoritePlaylistDownloadTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var sourceRepository: SourceRepository

    private fun song(id: String) = SongItem(
        id = id,
        name = "歌曲$id",
        singer = "歌手",
        source = "kw"
    )

    private fun playlist(id: String, title: String) = FavoritePlaylist(
        id = id,
        title = title,
        source = SourceType.KW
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

    private fun viewModel(downloadsUnlocked: Boolean = true): PlaybackViewModel {
        val settings = SettingsRepository(
            initialSettings = AppSettings(
                downloadsUnlocked = downloadsUnlocked,
                downloadFolder = "Music/Custom"
            )
        )
        return PlaybackViewModel(
            queueManager = PlaybackQueueManager(),
            sourceRepository = sourceRepository,
            settingsRepository = settings
        )
    }

    @Test
    fun preparingFavoritePlaylistsBuildsPerPlaylistFolders() = runTest(testDispatcher) {
        coEvery {
            sourceRepository.openPlaylist(SourceType.KW, "p1", any())
        } returns Result.success(
            OpenedPlaylist(
                title = "深夜电台",
                source = SourceType.KW,
                id = "p1",
                songs = listOf(song("1"))
            )
        )
        coEvery {
            sourceRepository.openPlaylist(SourceType.KW, "p2", any())
        } returns Result.success(
            OpenedPlaylist(
                title = "清晨循环",
                source = SourceType.KW,
                id = "p2",
                songs = listOf(song("2"))
            )
        )
        val vm = viewModel()
        // ViewModel 的设置收集在构造后异步执行，先让 downloadsUnlocked 同步到 UI state。
        advanceUntilIdle()

        vm.onIntent(
            PlaybackIntent.PrepareFavoritePlaylistDownload(
                listOf(playlist("p1", "深夜电台"), playlist("p2", "清晨循环"))
            )
        )
        advanceUntilIdle()

        val batch = vm.uiState.value.pendingPlaylistDownload
        assertThat(batch).isNotNull()
        assertThat(batch!!.groups.map { it.folder })
            .containsExactly("Music/Custom/深夜电台", "Music/Custom/清晨循环").inOrder()
        assertThat(batch.songs.map { it.id }).containsExactly("1", "2").inOrder()
        assertThat(vm.uiState.value.isPreparingPlaylistDownload).isFalse()
    }

    @Test
    fun confirmingPlaylistDownloadEnqueuesTasksIntoTheirOwnFolders() = runTest(testDispatcher) {
        coEvery {
            sourceRepository.openPlaylist(SourceType.KW, "p1", any())
        } returns Result.success(
            OpenedPlaylist(
                title = "深夜电台",
                source = SourceType.KW,
                id = "p1",
                songs = listOf(song("1"), song("2"))
            )
        )
        val vm = viewModel()
        advanceUntilIdle()
        vm.onIntent(PlaybackIntent.PrepareFavoritePlaylistDownload(listOf(playlist("p1", "深夜电台"))))
        advanceUntilIdle()
        val batch = vm.uiState.value.pendingPlaylistDownload!!

        vm.onIntent(PlaybackIntent.EnqueueFavoritePlaylistDownload(batch.groups, AudioQuality.HIGH))
        advanceUntilIdle()

        assertThat(vm.downloadRepository.tasks.value.map { it.folder })
            .containsExactly("Music/Custom/深夜电台", "Music/Custom/深夜电台")
        assertThat(vm.uiState.value.pendingPlaylistDownload).isNull()
    }

    @Test
    fun lockedDownloadDoesNotPreparePlaylistBatch() = runTest(testDispatcher) {
        val vm = viewModel(downloadsUnlocked = false)

        vm.onIntent(PlaybackIntent.PrepareFavoritePlaylistDownload(listOf(playlist("p1", "深夜电台"))))
        advanceUntilIdle()

        assertThat(vm.uiState.value.pendingPlaylistDownload).isNull()
    }
}
