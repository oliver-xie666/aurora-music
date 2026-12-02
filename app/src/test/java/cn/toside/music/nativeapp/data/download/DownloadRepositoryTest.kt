package cn.toside.music.nativeapp.data.download

import cn.toside.music.nativeapp.data.repository.SourceRepository
import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.DownloadStatus
import cn.toside.music.nativeapp.domain.model.SongItem
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class DownloadRepositoryTest {

    private val sourceRepository = mockk<SourceRepository>(relaxed = true)
    private lateinit var scope: CoroutineScope

    private fun song(id: String, name: String = "歌曲$id") =
        SongItem(id = id, name = name, singer = "歌手", source = "kg")

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        // 不触碰真实网络：取链直接返回空，任务会落到失败分支。
        coEvery { sourceRepository.resolveAudioUrl(any<String>(), any<SongItem>(), any<String>()) } returns null
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun repository() = DownloadRepository(
        context = null,
        sourceRepository = sourceRepository,
        scope = scope,
        prefs = null,
        // 同步执行，便于断言任务终态。
        workerDispatcher = Dispatchers.Unconfined,
        retryDelayMillis = 0L
    )

    @Test
    fun enqueueAddsTasksAndReportsCount() {
        val repo = repository()
        val added = repo.enqueue(listOf(song("1"), song("2")), AudioQuality.HIGH)
        assertThat(added).isEqualTo(2)
        assertThat(repo.tasks.value).hasSize(2)
        assertThat(repo.tasks.value.map { it.song.id }).containsExactly("1", "2")
    }

    @Test
    fun enqueueSkipsDuplicatesOfSameQuality() {
        val repo = repository()
        repo.enqueue(listOf(song("1")), AudioQuality.HIGH)
        val second = repo.enqueue(listOf(song("1")), AudioQuality.HIGH)
        assertThat(second).isEqualTo(0)
        assertThat(repo.tasks.value).hasSize(1)
    }

    @Test
    fun enqueueAllowsSameSongWithDifferentQuality() {
        val repo = repository()
        repo.enqueue(listOf(song("1")), AudioQuality.HIGH)
        val second = repo.enqueue(listOf(song("1")), AudioQuality.LOSSLESS)
        assertThat(second).isEqualTo(1)
        assertThat(repo.tasks.value).hasSize(2)
    }

    @Test
    fun enqueueEmptyListIsNoOp() {
        val repo = repository()
        assertThat(repo.enqueue(emptyList(), AudioQuality.HIGH)).isEqualTo(0)
        assertThat(repo.tasks.value).isEmpty()
    }

    @Test
    fun removeDropsTask() {
        val repo = repository()
        repo.enqueue(listOf(song("1"), song("2")), AudioQuality.HIGH)
        val id = repo.tasks.value.first().id
        repo.remove(id)
        assertThat(repo.tasks.value).hasSize(1)
        assertThat(repo.tasks.value.none { it.id == id }).isTrue()
    }

    @Test
    fun pauseAllKeepsTasksAndMarksThemPaused() {
        val repo = repository()
        repo.enqueue(listOf(song("1")), AudioQuality.HIGH)
        repo.pauseAll()
        assertThat(repo.tasks.value).hasSize(1)
        assertThat(repo.tasks.value.first().status).isIn(
            listOf(DownloadStatus.PAUSED, DownloadStatus.FAILED)
        )
    }

    @Test
    fun transientFailureRetriesSameUrlBeforeSwitchingSource() {
        val downloader = mockk<SongDownloader>()
        coEvery { downloader.download(any(), any(), any()) } returnsMany listOf(
            Result.failure(IOException("Connection reset")),
            Result.success(Unit)
        )
        coEvery {
            sourceRepository.resolveAudioUrl(any<String>(), any<SongItem>(), any<String>())
        } returns "https://primary.example/a.flac"

        val repo = DownloadRepository(
            context = null,
            sourceRepository = sourceRepository,
            scope = scope,
            downloader = downloader,
            prefs = null,
            workerDispatcher = Dispatchers.Unconfined,
            retryDelayMillis = 0L
        )
        repo.enqueue(listOf(song("1")), AudioQuality.HIGH)

        coVerify(exactly = 2) { downloader.download("https://primary.example/a.flac", any(), any()) }
        coVerify(exactly = 0) { sourceRepository.resolveFromOtherSource(any(), any(), any()) }
    }

    @Test
    fun failedTransferRetriesWithAnotherSource() {
        val downloader = mockk<SongDownloader>()
        // 同源续传与换源各失败/成功一次，验证「先续传、后换源」的顺序。
        coEvery { downloader.download(any(), any(), any()) } returnsMany listOf(
            Result.failure(IOException("Connection reset")),
            Result.failure(IOException("Connection reset")),
            Result.success(Unit)
        )
        coEvery {
            sourceRepository.resolveAudioUrl(any<String>(), any<SongItem>(), any<String>())
        } returns "https://primary.example/a.flac"
        coEvery {
            sourceRepository.resolveFromOtherSource(any<SongItem>(), any<String>(), any<Set<String>>())
        } returns "https://fallback.example/a.flac"

        val repo = DownloadRepository(
            context = null,
            sourceRepository = sourceRepository,
            scope = scope,
            downloader = downloader,
            prefs = null,
            workerDispatcher = Dispatchers.Unconfined,
            retryDelayMillis = 0L
        )
        repo.enqueue(listOf(song("1")), AudioQuality.HI_RES)

        coVerify(exactly = 3) { downloader.download(any(), any(), any()) }
        coVerify { downloader.download("https://fallback.example/a.flac", any(), any()) }
        coVerify { sourceRepository.resolveFromOtherSource(any(), any(), setOf("kg")) }
    }

    @Test
    fun failedTransferWithoutAlternativeKeepsFailureReason() {
        val downloader = mockk<SongDownloader>()
        coEvery { downloader.download(any(), any(), any()) } returns
            Result.failure(IOException("Connection reset"))
        coEvery {
            sourceRepository.resolveAudioUrl(any<String>(), any<SongItem>(), any<String>())
        } returns "https://primary.example/a.flac"
        coEvery {
            sourceRepository.resolveFromOtherSource(any<SongItem>(), any<String>(), any<Set<String>>())
        } returns null

        val repo = DownloadRepository(
            context = null,
            sourceRepository = sourceRepository,
            scope = scope,
            downloader = downloader,
            prefs = null,
            workerDispatcher = Dispatchers.Unconfined,
            retryDelayMillis = 0L
        )
        repo.enqueue(listOf(song("1")), AudioQuality.HIGH)

        val task = repo.tasks.value.single()
        assertThat(task.status).isEqualTo(DownloadStatus.FAILED)
        assertThat(task.error).isEqualTo("连接被服务器中断，可稍后重试")
        // 同源续传一次 + 初始一次，共两次；换不到其它平台就停在失败态。
        coVerify(exactly = 2) { downloader.download(any(), any(), any()) }
    }

    @Test
    fun extraTasksStayWaitingBeyondConcurrencyLimit() {
        val gate = CountDownLatch(1)
        val started = CountDownLatch(DownloadRepository.DOWNLOAD_CONCURRENCY)
        val downloader = mockk<SongDownloader>()
        coEvery { downloader.download(any(), any(), any()) } coAnswers {
            started.countDown()
            gate.await(5, TimeUnit.SECONDS)
            Result.success(Unit)
        }
        coEvery {
            sourceRepository.resolveAudioUrl(any<String>(), any<SongItem>(), any<String>())
        } returns "https://primary.example/a.mp3"

        val repo = DownloadRepository(
            context = null,
            sourceRepository = sourceRepository,
            scope = scope,
            downloader = downloader,
            prefs = null
        )
        repo.enqueue(listOf(song("1"), song("2"), song("3")), AudioQuality.HIGH)

        // 并发上限内的任务全部进入下载，不会一次性把三个都放出去。
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue()
        val statuses = repo.tasks.value.groupingBy { it.status }.eachCount()
        assertThat(statuses[DownloadStatus.WAITING]).isEqualTo(1)

        gate.countDown()
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline &&
            repo.tasks.value.any { it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.WAITING }
        ) {
            Thread.sleep(20)
        }
        assertThat(repo.tasks.value.none { it.status == DownloadStatus.WAITING }).isTrue()
        coVerify(exactly = 3) { downloader.download(any(), any(), any()) }
    }
}
