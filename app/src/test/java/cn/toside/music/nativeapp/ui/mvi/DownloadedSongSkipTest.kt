package cn.toside.music.nativeapp.ui.mvi

import cn.toside.music.nativeapp.data.download.DownloadRepository
import cn.toside.music.nativeapp.data.repository.AppSettings
import cn.toside.music.nativeapp.data.repository.OpenedPlaylist
import cn.toside.music.nativeapp.data.repository.SettingsRepository
import cn.toside.music.nativeapp.data.repository.SourceRepository
import cn.toside.music.nativeapp.domain.download.DownloadGroup
import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.DownloadStatus
import cn.toside.music.nativeapp.domain.model.DownloadTask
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
 * 收藏列表里「已下载且文件还在」的曲目：界面要能拿到标记，批量入队要跳过它们。
 *
 * 观察用户可感知的结果：不会再把本地已有的歌重复加进下载列表。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DownloadedSongSkipTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var sourceRepository: SourceRepository
    private lateinit var downloadRepository: DownloadRepository
    private lateinit var tasksFlow: MutableStateFlow<List<DownloadTask>>
    private val enqueued = mutableListOf<List<SongItem>>()

    private fun song(id: String) = SongItem(id = id, name = "歌曲$id", singer = "歌手", source = "kw")

    private fun completedTask(id: String, folder: String = "") = DownloadTask(
        id = "task-$id",
        song = song(id),
        quality = AudioQuality.STANDARD,
        status = DownloadStatus.COMPLETED,
        contentUri = "content://media/$id",
        folder = folder
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        sourceRepository = mockk(relaxed = true)
        every { sourceRepository.currentPackageInfo } returns MutableStateFlow(null)
        every { sourceRepository.installedSources } returns MutableStateFlow(emptyList())
        every { sourceRepository.activeSourceId } returns MutableStateFlow(null)
        tasksFlow = MutableStateFlow(emptyList())
        downloadRepository = mockk(relaxed = true)
        every { downloadRepository.tasks } returns tasksFlow
        every { downloadRepository.loaded } returns MutableStateFlow(true)
        every { downloadRepository.enqueue(capture(enqueued), any(), any()) } answers { enqueued.last().size }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(availability: (DownloadTask) -> Boolean = { true }) = PlaybackViewModel(
        queueManager = PlaybackQueueManager(),
        sourceRepository = sourceRepository,
        settingsRepository = SettingsRepository(
            initialSettings = AppSettings(downloadsUnlocked = true, downloadFolder = "Music/Custom")
        ),
        downloadRepositoryOverride = downloadRepository,
        localFileAvailability = availability,
        indexDispatcher = testDispatcher
    )

    @Test
    fun completedTaskIsExposedAsLocalDownloadMark() = runTest(testDispatcher) {
        tasksFlow.value = listOf(completedTask("s1"))
        val vm = viewModel()
        advanceUntilIdle()

        assertThat(vm.uiState.value.localDownloadIndex.isDownloaded(song("s1"))).isTrue()
        assertThat(vm.uiState.value.localDownloadIndex.isDownloaded(song("s2"))).isFalse()
    }

    @Test
    fun batchEnqueueSkipsSongsThatAreAlreadyOnDisk() = runTest(testDispatcher) {
        tasksFlow.value = listOf(completedTask("s1"))
        val vm = viewModel()
        advanceUntilIdle()

        vm.onIntent(
            PlaybackIntent.EnqueueDownload(
                listOf(song("s1"), song("s2"), song("s3")),
                AudioQuality.STANDARD,
                skipDownloaded = true
            )
        )
        advanceUntilIdle()

        assertThat(enqueued).hasSize(1)
        assertThat(enqueued.last().map { it.id }).containsExactly("s2", "s3").inOrder()
    }

    @Test
    fun enqueueWithoutFlagStillAllowsAnotherQualityOrCopy() = runTest(testDispatcher) {
        tasksFlow.value = listOf(completedTask("s1"))
        val vm = viewModel()
        advanceUntilIdle()

        vm.onIntent(
            PlaybackIntent.EnqueueDownload(listOf(song("s1"), song("s2")), AudioQuality.HIGH)
        )
        advanceUntilIdle()

        assertThat(enqueued.last().map { it.id }).containsExactly("s1", "s2").inOrder()
    }

    @Test
    fun deletedFileNoLongerBlocksReDownload() = runTest(testDispatcher) {
        tasksFlow.value = listOf(completedTask("s1"))
        val vm = viewModel(availability = { false })
        advanceUntilIdle()

        assertThat(vm.uiState.value.localDownloadIndex.isDownloaded(song("s1"))).isFalse()
        vm.onIntent(
            PlaybackIntent.EnqueueDownload(
                listOf(song("s1"), song("s2")),
                AudioQuality.STANDARD,
                skipDownloaded = true
            )
        )
        advanceUntilIdle()

        assertThat(enqueued.last().map { it.id }).containsExactly("s1", "s2").inOrder()
    }

    @Test
    fun refreshAfterExternalDeletionClearsMarkAndLetsBatchReDownload() = runTest(testDispatcher) {
        var available = true
        tasksFlow.value = listOf(completedTask("s1"))
        val vm = viewModel(availability = { available })
        advanceUntilIdle()
        assertThat(vm.uiState.value.localDownloadIndex.isDownloaded(song("s1"))).isTrue()

        // 用户在文件管理器里把文件删掉后回到应用：任务表没变，标记也必须撤掉。
        available = false
        vm.onIntent(PlaybackIntent.RefreshLocalDownloads)
        advanceUntilIdle()
        assertThat(vm.uiState.value.localDownloadIndex.isDownloaded(song("s1"))).isFalse()

        vm.onIntent(
            PlaybackIntent.EnqueueDownload(
                listOf(song("s1"), song("s2")),
                AudioQuality.STANDARD,
                skipDownloaded = true
            )
        )
        advanceUntilIdle()
        assertThat(enqueued.last().map { it.id }).containsExactly("s1", "s2").inOrder()
    }

    @Test
    fun favoritePlaylistPreparationSkipsAlreadyDownloadedSongs() = runTest(testDispatcher) {
        tasksFlow.value = listOf(completedTask("s1", folder = "Music/Custom/深夜电台"))
        coEvery { sourceRepository.openPlaylist(any(), any(), any()) } returns Result.success(
            OpenedPlaylist(
                title = "深夜电台",
                source = SourceType.KW,
                id = "p1",
                songs = listOf(song("s1"), song("s2"))
            )
        )
        val vm = viewModel()
        advanceUntilIdle()

        vm.onIntent(
            PlaybackIntent.PrepareFavoritePlaylistDownload(
                listOf(FavoritePlaylist(id = "p1", title = "深夜电台", source = SourceType.KW))
            )
        )
        advanceUntilIdle()

        val batch = vm.uiState.value.pendingPlaylistDownload
        assertThat(batch).isNotNull()
        assertThat(batch!!.songs.map { it.id }).containsExactly("s2")
        assertThat(batch.groups.single().folder).isEqualTo("Music/Custom/深夜电台")
    }

    @Test
    fun confirmingPlaylistBatchFiltersAgainstLatestIndex() = runTest(testDispatcher) {
        val vm = viewModel()
        advanceUntilIdle()
        tasksFlow.value = listOf(completedTask("s1"))
        advanceUntilIdle()
        val group = DownloadGroup(
            key = "kw:p1",
            folder = "Music/Custom/深夜电台",
            songs = listOf(song("s1"), song("s2"))
        )

        vm.onIntent(PlaybackIntent.EnqueueFavoritePlaylistDownload(listOf(group), AudioQuality.STANDARD))
        advanceUntilIdle()

        assertThat(enqueued).hasSize(1)
        assertThat(enqueued.last().map { it.id }).containsExactly("s2")
    }
}
