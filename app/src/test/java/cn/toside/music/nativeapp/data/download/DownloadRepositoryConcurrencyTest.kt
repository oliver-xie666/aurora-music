package cn.toside.music.nativeapp.data.download

import cn.toside.music.nativeapp.data.repository.SourceRepository
import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.DownloadStatus
import cn.toside.music.nativeapp.domain.model.SongItem
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 下载状态的并发回归。
 *
 * `MutableStateFlow.value` 的 setter 是线程安全的，但「读 → map → 写」这个复合操作不是：
 * 两个 worker 读到同一份快照再各自写回，后写的会把先写的状态覆盖掉（lost update）。
 * 覆盖一旦发生是**永久性**的——任务实际在下载，界面永远显示等待中，且会被 persist 落库。
 *
 * 这里的三条不变量分别锁定三个失效路径，断言不依赖 sleep 赌时序：
 * 1. 同步点用 CountDownLatch（download 调用发生在 RUNNING 写入之后）；
 * 2. 并发入口用 CyclicBarrier 对齐，让两次状态写入真正重叠；
 * 3. 僵尸名额用 Unconfined 的同步执行特性直接暴露（协程体在 launch 返回前跑完）。
 */
class DownloadRepositoryConcurrencyTest {

    private val sourceRepository = mockk<SourceRepository>(relaxed = true)
    private lateinit var scope: CoroutineScope

    private fun song(id: String) = SongItem(id = id, name = "歌曲$id", singer = "歌手", source = "kg")

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        coEvery { sourceRepository.resolveAudioUrl(any<String>(), any<SongItem>(), any<String>()) } returns null
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    /** 同步执行、音源返回空：任务会立刻落到失败态，便于构造纯状态场景。 */
    private fun repository() = DownloadRepository(
        context = null,
        sourceRepository = sourceRepository,
        scope = scope,
        prefs = null,
        workerDispatcher = Dispatchers.Unconfined,
        retryDelayMillis = 0L
    )

    /**
     * 两个任务同时启动时，两条 RUNNING 都必须对 UI 可见。
     *
     * 同步点选在 downloader.download 被调用处：它排在 RUNNING 写入之后，
     * 所以两个 download 都进入时，两次状态写入一定都已完成，此刻读到的就是最终结果。
     * 列表刻意留长（30 条），让读-改-写的窗口随列表长度变宽，无需人为 sleep 也能稳定命中。
     */
    @Test
    fun concurrentStartsKeepEveryRunningStateVisible() {
        val songs = (1..30).map { song("$it") }
        repeat(20) { round ->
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

            // 不注入 dispatcher：并发必须发生在真实线程上，才是线上路径。
            val repo = DownloadRepository(
                context = null,
                sourceRepository = sourceRepository,
                scope = scope,
                downloader = downloader,
                prefs = null
            )
            repo.enqueue(songs, AudioQuality.HIGH)
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue()

            val counts = repo.tasks.value.groupingBy { it.status }.eachCount()
            assertWithMessage("第 ${round + 1} 轮：两条 RUNNING 只落地了一条，状态写入被覆盖")
                .that(counts[DownloadStatus.RUNNING] ?: 0)
                .isEqualTo(2)
            assertWithMessage("第 ${round + 1} 轮：并发名额之外的任务不该被启动")
                .that(counts[DownloadStatus.WAITING] ?: 0)
                .isEqualTo(songs.size - 2)

            gate.countDown()
            awaitIdle(repo)
        }
    }

    /**
     * 两条任务被同时删除时，任何一条都不能被另一条的旧快照「复活」。
     *
     * 直接触发 `_tasks.value = _tasks.value.filterNot { ... }` 这条路径：
     * 两个线程各自基于同一份快照过滤，后写的一方会把对方已删除的记录写回来。
     */
    @Test
    fun concurrentRemovesDoNotResurrectEachOther() {
        val repo = repository()
        repo.enqueue((1..240).map { song("$it") }, AudioQuality.HIGH)
        val ids = repo.tasks.value.map { it.id }
        assertThat(ids).hasSize(240)

        var cursor = 0
        repeat(120) { round ->
            val first = ids[cursor++]
            val second = ids[cursor++]
            val barrier = CyclicBarrier(2)
            val threads = listOf(first, second).map { id ->
                Thread {
                    barrier.await(5, TimeUnit.SECONDS)
                    repo.remove(id)
                }
            }
            threads.forEach { it.start() }
            threads.forEach { it.join(5_000) }

            val remaining = repo.tasks.value.map { it.id }.toSet()
            assertWithMessage("第 ${round + 1} 轮：$first 已被另一条线程的旧快照写回")
                .that(remaining.contains(first))
                .isFalse()
            assertWithMessage("第 ${round + 1} 轮：$second 已被另一条线程的旧快照写回")
                .that(remaining.contains(second))
                .isFalse()
        }
    }

    /**
     * 任务结束后必须释放并发名额，否则队列会永久堵死。
     *
     * Unconfined 下协程体会在 launch 返回前就跑完：若 activeJobs 的注册发生在 launch 之后，
     * 结束时的 remove 会扑空，随后 put 留下一条已完成的僵尸条目，把名额一直占着。
     */
    @Test
    fun finishedWorkersReleaseTheirConcurrencySlot() {
        val repo = repository()
        // 并发上限 2，入队 4 首：名额若被僵尸占满，后两首会永远停在等待中。
        repo.enqueue((1..4).map { song("$it") }, AudioQuality.HIGH)

        val tasks = repo.tasks.value
        assertThat(tasks).hasSize(4)
        assertWithMessage("有任务永久停在等待中：并发名额被已结束的僵尸任务占住了")
            .that(tasks.none { it.status == DownloadStatus.WAITING })
            .isTrue()
    }

    /** 等队列跑到终态，最长 3 秒；用于单个用例内复用同一个 repo 的场景。 */
    private fun awaitIdle(repo: DownloadRepository) {
        val deadline = System.currentTimeMillis() + 3_000
        while (System.currentTimeMillis() < deadline &&
            repo.tasks.value.any {
                it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.WAITING
            }
        ) {
            Thread.sleep(10)
        }
    }
}
