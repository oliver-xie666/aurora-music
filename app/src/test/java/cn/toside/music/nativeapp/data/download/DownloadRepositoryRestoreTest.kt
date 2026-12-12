package cn.toside.music.nativeapp.data.download

import android.content.SharedPreferences
import cn.toside.music.nativeapp.data.repository.SourceRepository
import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.DownloadStatus
import cn.toside.music.nativeapp.domain.model.SongItem
import com.google.common.truth.Truth.assertThat
import io.mockk.mockk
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
 * 队列恢复的启动代价约束。
 *
 * 现场队列已累积到 2268 条、持久化 1.28 MB。原实现把 `JSONArray` 解析放在构造函数的
 * `init` 里，而构造函数由 `PlaybackViewModel.init` 在主线程调用——冷启动的每一帧都要
 * 陪着走一遍全量解析。这条路径不会直接崩溃，但它把主线程预算提前吃掉，
 * 与「点一下就 ANR」的下载批量操作叠加时更难定位。
 *
 * 这里锁死两条契约：
 * 1. 队列解析不得发生在调用（主）线程。
 * 2. 恢复完成前不得落盘，否则会把尚未读出的队列覆盖成空表——那是真丢数据。
 */
class DownloadRepositoryRestoreTest {

    private val sourceRepository = mockk<SourceRepository>(relaxed = true)

    private fun song(id: String) = SongItem(id = id, name = "歌曲$id", singer = "歌手", source = "kg")

    private fun tasksJson(count: Int, status: DownloadStatus = DownloadStatus.PAUSED): String {
        val array = JSONArray()
        repeat(count) { index ->
            array.put(
                JSONObject().apply {
                    put("id", "task-$index")
                    put("quality", AudioQuality.HIGH.name)
                    put("status", status.name)
                    put("downloaded", 0L)
                    put("total", 0L)
                    put("fileName", "")
                    put("contentUri", "")
                    put("tempPath", "")
                    put("error", "")
                    put("createdAt", 0L)
                    put("completedAt", 0L)
                    put(
                        "song",
                        JSONObject().apply {
                            put("id", "song-$index")
                            put("name", "歌曲$index")
                            put("singer", "歌手")
                            put("album", "")
                            put("durationMs", 0L)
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

    private fun repository(
        prefs: SharedPreferences,
        scope: CoroutineScope,
        dispatcher: CoroutineDispatcher
    ) = DownloadRepository(
        context = null,
        sourceRepository = sourceRepository,
        scope = scope,
        prefs = prefs,
        workerDispatcher = dispatcher,
        retryDelayMillis = 0L,
        concurrencyProvider = { 0 }
    )

    /** ViewModel 在主线程构造仓库，此刻不得已经完成一次全量 JSON 解析。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun queueIsRestoredOffTheCallerThread() = runTest {
        val prefs = RecordingPrefs(restored = tasksJson(3))
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            val repo = repository(prefs, scope, StandardTestDispatcher(testScheduler))

            // 还没让出线程：磁盘队列尚未读出。
            assertThat(repo.tasks.value).isEmpty()

            advanceUntilIdle()

            assertThat(repo.tasks.value).hasSize(3)
        } finally {
            scope.cancel()
        }
    }

    /**
     * 界面靠 [DownloadRepository.loaded] 区分「还在载入」与「确实一条都没有」。
     *
     * 信号必须严格在队列可读之后才翻转：早翻会让界面先显示空态再跳出记录，
     * 晚翻则会让一次正常的空队列永远停在载入中。
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun loadedFlipsOnlyAfterQueueBecomesReadable() = runTest {
        val prefs = RecordingPrefs(restored = tasksJson(3))
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            val repo = repository(prefs, scope, StandardTestDispatcher(testScheduler))

            assertThat(repo.loaded.value).isFalse()

            advanceUntilIdle()

            assertThat(repo.loaded.value).isTrue()
            assertThat(repo.tasks.value).isNotEmpty()
        } finally {
            scope.cancel()
        }
    }

    /** 没有历史记录时也必须翻到「已读」，否则下载页会一直停在载入中。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun emptyQueueStillReportsLoaded() = runTest {
        val prefs = RecordingPrefs(restored = null)
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            val repo = repository(prefs, scope, StandardTestDispatcher(testScheduler))

            advanceUntilIdle()

            assertThat(repo.loaded.value).isTrue()
            assertThat(repo.tasks.value).isEmpty()
        } finally {
            scope.cancel()
        }
    }

    /**
     * 恢复完成前的落盘请求必须延后。
     *
     * 用户在冷启动瞬间点下载，`enqueue` 会带着「只有这一条」的内存队列请求落盘；
     * 若此时真写下去，磁盘上 1.28 MB 的历史队列就被一张单条记录覆盖掉了。
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun enqueueBeforeRestoreDoesNotOverwriteStoredQueue() = runTest {
        val prefs = RecordingPrefs(restored = tasksJson(3))
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            val repo = repository(prefs, scope, StandardTestDispatcher(testScheduler))

            assertThat(repo.enqueue(listOf(song("new")), AudioQuality.HIGH)).isEqualTo(1)
            assertThat(prefs.writeCount).isEqualTo(0)

            advanceUntilIdle()

            val persisted = JSONArray(prefs.lastWritten ?: "[]")
            assertThat(persisted.length()).isEqualTo(4)
            assertThat(repo.tasks.value).hasSize(4)
            assertThat(repo.tasks.value.map { it.song.id }).contains("new")
        } finally {
            scope.cancel()
        }
    }

    /**
     * 恢复出来的排队任务改为暂停。
     *
     * 进程被系统回收时队列里可能有 RUNNING；冷启动若原样恢复，会未经用户同意就开始跑流量。
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun restoredActiveTasksArePaused() = runTest {
        val prefs = RecordingPrefs(restored = tasksJson(2, status = DownloadStatus.RUNNING))
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            val repo = repository(prefs, scope, StandardTestDispatcher(testScheduler))

            advanceUntilIdle()

            assertThat(repo.tasks.value.map { it.status })
                .containsExactly(DownloadStatus.PAUSED, DownloadStatus.PAUSED)
            // 恢复本身不产生写盘，也不该自动开跑。
            assertThat(prefs.writeCount).isEqualTo(0)
        } finally {
            scope.cancel()
        }
    }
}
