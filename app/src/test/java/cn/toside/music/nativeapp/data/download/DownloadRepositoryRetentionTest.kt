package cn.toside.music.nativeapp.data.download

import android.content.ContentResolver
import android.content.Context
import cn.toside.music.nativeapp.data.repository.SourceRepository
import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.DownloadStatus
import cn.toside.music.nativeapp.domain.model.SongItem
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test

/**
 * 队列保留上限（ADR-0004）：只淘汰已完成记录，且绝不碰文件。
 *
 * 下载队列同时充当三样东西：待办队列、已下载文件索引（`contentUri`）、重复下载的去重标记。
 * 因此「上限」不能像清理缓存那样一刀切，三条护栏必须同时成立：
 *
 * 1. 已完成记录最多 [LIMIT] 条，超出按 `completedAt` 先进先出淘汰；
 * 2. 未完成记录（等待/下载中/暂停/失败）一条都不能被淘汰——那是用户已下达的请求；
 * 3. 淘汰只删记录不删文件：被淘汰的音乐仍在 `Music/Aurora`，不能替用户删掉。
 */
class DownloadRepositoryRetentionTest {

    private val sourceRepository = mockk<SourceRepository>(relaxed = true)

    /** 上限的期望值。刻意写死而不引用生产常量：改上限必须先改这份契约。 */
    private val limit = 1000

    private data class Spec(
        val status: DownloadStatus,
        val completedAt: Long = 0L
    )

    private fun queueJson(specs: List<Spec>): String {
        val array = JSONArray()
        specs.forEachIndexed { index, spec ->
            array.put(
                JSONObject().apply {
                    put("id", "task-$index")
                    put("quality", AudioQuality.HIGH.name)
                    put("status", spec.status.name)
                    put("downloaded", 1024L)
                    put("total", 1024L)
                    put("fileName", "Music/Aurora/歌曲$index.flac")
                    put("contentUri", "content://media/external/audio/media/$index")
                    put("tempPath", "")
                    put("error", "")
                    put("createdAt", 1_000L + index)
                    put("completedAt", spec.completedAt)
                    put(
                        "song",
                        JSONObject().apply {
                            put("id", "song-$index")
                            put("name", "歌曲$index")
                            put("singer", "歌手")
                            put("album", "专辑")
                            put("durationMs", 200_000L)
                            put("picUrl", "")
                            put("source", "kg")
                            put("quality", AudioQuality.HIGH.name)
                            put(
                                "meta",
                                JSONObject().apply {
                                    put("songmid", "")
                                    put("albumId", "")
                                    put("hash", "")
                                    put("strMediaMid", "")
                                    put("copyrightId", "")
                                    put("albumName", "")
                                    put("interval", 0L)
                                    put("qualities", JSONArray())
                                }
                            )
                        }
                    )
                }
            )
        }
        return array.toString()
    }

    private fun completed(count: Int, base: Long = 10_000L): List<Spec> =
        List(count) { Spec(DownloadStatus.COMPLETED, base + it) }

    private fun song(id: String) = SongItem(id = id, name = "歌曲$id", singer = "歌手", source = "kg")

    private fun repository(
        prefs: RecordingPrefs,
        scope: CoroutineScope,
        dispatcher: CoroutineDispatcher,
        context: Context? = null
    ) = DownloadRepository(
        context = context,
        sourceRepository = sourceRepository,
        scope = scope,
        prefs = prefs,
        workerDispatcher = dispatcher,
        retryDelayMillis = 0L,
        concurrencyProvider = { 0 }
    )

    /** 已完成记录必须收敛到上限，被淘汰的是最久远的那批。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun completedHistoryIsCappedAtLimit() = runTest {
        val prefs = RecordingPrefs(restored = queueJson(completed(limit + 5)))
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            val repo = repository(prefs, scope, StandardTestDispatcher(testScheduler))

            advanceUntilIdle()

            val ids = repo.tasks.value.map { it.id }
            assertThat(ids).hasSize(limit)
            // task-0..task-4 的 completedAt 最小，应最先离场。
            assertThat(ids).doesNotContain("task-0")
            assertThat(ids).doesNotContain("task-4")
            assertThat(ids).contains("task-5")
            assertThat(repo.tasks.value.count { it.status == DownloadStatus.COMPLETED }).isEqualTo(limit)
        } finally {
            scope.cancel()
        }
    }

    /**
     * 淘汰口径是 `completedAt`，不是数组位置。
     *
     * 历史数据里数组顺序与完成时间不保证一致（早期版本按入队顺序追加），
     * 按位置淘汰会把刚下完的歌删掉。
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun evictionFollowsCompletedAtNotArrayOrder() = runTest {
        // 最久远的一条刻意摆在数组末尾。
        val specs = completed(limit) + Spec(DownloadStatus.COMPLETED, completedAt = 1L)
        val prefs = RecordingPrefs(restored = queueJson(specs))
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            val repo = repository(prefs, scope, StandardTestDispatcher(testScheduler))

            advanceUntilIdle()

            val ids = repo.tasks.value.map { it.id }
            assertThat(ids).hasSize(limit)
            assertThat(ids).doesNotContain("task-$limit")
            assertThat(ids).contains("task-0")
        } finally {
            scope.cancel()
        }
    }

    /** 未完成任务代表用户已下达的请求，超上限也不能动。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun unfinishedTasksAreNeverEvicted() = runTest {
        val unfinished = List(10) { Spec(DownloadStatus.WAITING) } +
            List(10) { Spec(DownloadStatus.PAUSED) } +
            List(10) { Spec(DownloadStatus.FAILED) } +
            List(10) { Spec(DownloadStatus.RUNNING) }
        val prefs = RecordingPrefs(restored = queueJson(completed(limit) + unfinished))
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            val repo = repository(prefs, scope, StandardTestDispatcher(testScheduler))

            advanceUntilIdle()

            val tasks = repo.tasks.value
            assertThat(tasks).hasSize(limit + 40)
            assertThat(tasks.count { it.status == DownloadStatus.COMPLETED }).isEqualTo(limit)
            assertThat(tasks.count { it.status != DownloadStatus.COMPLETED }).isEqualTo(40)
        } finally {
            scope.cancel()
        }
    }

    /** 未达上限时不得做任何裁剪（今天的真实规模就落在这里）。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun queueBelowLimitIsUntouched() = runTest {
        val prefs = RecordingPrefs(restored = queueJson(completed(111)))
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            val repo = repository(prefs, scope, StandardTestDispatcher(testScheduler))

            advanceUntilIdle()

            assertThat(repo.tasks.value).hasSize(111)
            assertThat(prefs.writeCount).isEqualTo(0)
        } finally {
            scope.cancel()
        }
    }

    /**
     * 淘汰结果必须落到磁盘，否则下次启动又读回全部记录。
     *
     * 用户在下完第 1001 首之后再点一首，落盘的应是裁剪后的快照，
     * 而不是把已经淘汰的旧记录重新写回去。
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun prunedQueueIsWhatGetsPersisted() = runTest {
        val prefs = RecordingPrefs(restored = queueJson(completed(limit + 5)))
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            val repo = repository(prefs, scope, StandardTestDispatcher(testScheduler))

            advanceUntilIdle()
            repo.enqueue(listOf(song("fresh")), AudioQuality.HIGH)

            advanceUntilIdle()

            val persisted = JSONArray(prefs.lastWritten ?: "[]")
            val records = (0 until persisted.length()).map { persisted.getJSONObject(it) }
            assertThat(records.count { it.getString("status") == DownloadStatus.COMPLETED.name })
                .isEqualTo(limit)
            val ids = records.map { it.getString("id") }
            assertThat(ids).doesNotContain("task-0")
            assertThat(ids).doesNotContain("task-4")
        } finally {
            scope.cancel()
        }
    }

    /** 淘汰只删记录，不碰媒体库：文件还在，用户仍能在别的播放器里听到。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun evictionNeverDeletesMediaFiles() = runTest {
        val resolver = mockk<ContentResolver>(relaxed = true)
        val context = mockk<Context>(relaxed = true)
        every { context.contentResolver } returns resolver

        val prefs = RecordingPrefs(restored = queueJson(completed(limit + 5)))
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            repository(prefs, scope, StandardTestDispatcher(testScheduler), context)

            advanceUntilIdle()

            verify(exactly = 0) { resolver.delete(any(), any(), any()) }
            verify(exactly = 0) { resolver.delete(any(), any()) }
        } finally {
            scope.cancel()
        }
    }
}
