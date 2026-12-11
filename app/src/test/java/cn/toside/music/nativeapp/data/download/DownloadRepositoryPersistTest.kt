package cn.toside.music.nativeapp.data.download

import android.content.SharedPreferences
import cn.toside.music.nativeapp.data.repository.SourceRepository
import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.DownloadStatus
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
 * 队列持久化的行为约束。
 *
 * 现场事故（2026-12-11，OPPO PKJ110 / Android 16）：队列累积到 2268 条后点「全部继续」，
 * `resumeAll()` 逐个 `resume()`，每次都在调用线程把整个队列序列化两遍；主线程被 JSON
 * 序列化占满 → ANR → 进程被杀 → 待启动的下载前台服务抛
 * `ForegroundServiceDidNotStartInTimeException`。
 *
 * 因此这里锁死两条契约：
 * 1. 持久化不得占用调用线程（调用方多为 Compose 点击回调，跑在主线程）。
 * 2. 一次批量操作的落盘次数与队列长度无关。
 */
class DownloadRepositoryPersistTest {

    private val sourceRepository = mockk<SourceRepository>(relaxed = true)

    /** 与 [DownloadRepository] 的私有常量 KEY_TASKS 保持一致。 */
    private val keyTasks = "download_tasks"

    /** 恢复出来的 WAITING/RUNNING 会被降级为 PAUSED，所以这里造「已暂停」快照。 */
    private fun pausedTasksJson(count: Int): String {
        val array = JSONArray()
        repeat(count) { index ->
            array.put(
                JSONObject().apply {
                    put("id", "task-$index")
                    put("quality", AudioQuality.HIGH.name)
                    put("status", DownloadStatus.PAUSED.name)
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
        // 并发置 0：本组用例只验持久化，不让下载作业插进来产生额外写盘。
        concurrencyProvider = { 0 }
    )

    /**
     * 调用线程上不得出现序列化：未推进调度器时，一次写入都不该发生。
     * 当前实现在 `resumeAll()` 里同步落盘，本用例会失败。
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun bulkResumeDoesNotSerializeQueueOnCallerThread() = runTest {
        val prefs = FakePrefs(restored = pausedTasksJson(TASK_COUNT))
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            val repo = repository(prefs, scope, StandardTestDispatcher(testScheduler))
            assertThat(repo.tasks.value).hasSize(TASK_COUNT)

            repo.resumeAll()

            assertThat(prefs.writeCount).isEqualTo(0)
            assertThat(repo.tasks.value.all { it.status == DownloadStatus.WAITING }).isTrue()
        } finally {
            scope.cancel()
        }
    }

    /** 落盘必须在后台完成：调用线程上不得发生任何序列化。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun bulkResumeWritesQueueOnceRegardlessOfTaskCount() = runTest {
        val prefs = FakePrefs(restored = pausedTasksJson(TASK_COUNT))
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            val repo = repository(prefs, scope, StandardTestDispatcher(testScheduler))

            repo.resumeAll()

            assertThat(prefs.writeCount).isEqualTo(0)
        } finally {
            scope.cancel()
        }
    }

    /** 暂停同样不得在调用线程落盘（原实现 120 条任务会同步写 240 次）。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun bulkPauseWritesQueueOnceRegardlessOfTaskCount() = runTest {
        val prefs = FakePrefs(restored = pausedTasksJson(TASK_COUNT))
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            val repo = repository(prefs, scope, StandardTestDispatcher(testScheduler))

            // 先整体恢复成等待态，再整体暂停：两步都在调用线程完成，写入次数必须为 0。
            repo.resumeAll()
            repo.pauseAll()

            assertThat(prefs.writeCount).isEqualTo(0)
            assertThat(repo.tasks.value.none { it.status.isActive }).isTrue()
        } finally {
            scope.cancel()
        }
    }

    /** 单条操作同样不得同步落盘（原实现 `updateTask` 与显式 `persist()` 各写一次）。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun singleResumeWritesQueueOnce() = runTest {
        val prefs = FakePrefs(restored = pausedTasksJson(1))
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            val repo = repository(prefs, scope, StandardTestDispatcher(testScheduler))
            repo.resume("task-0")

            assertThat(prefs.writeCount).isEqualTo(0)
        } finally {
            scope.cancel()
        }
    }

    /**
     * 连打 20 次状态变更只允许一次落盘。
     *
     * 批量下载时每条任务的状态迁移都会请求持久化；若每次都真写一遍，
     * 1.28 MB 的队列会被反复序列化，主线程迟早被拖垮。
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun repeatedPersistRequestsCollapseIntoOneWrite() = runTest {
        val prefs = FakePrefs(restored = pausedTasksJson(20))
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            val repo = repository(prefs, scope, StandardTestDispatcher(testScheduler))

            repeat(20) { index -> repo.remove("task-$index") }
            advanceUntilIdle()

            assertThat(repo.tasks.value).isEmpty()
            assertThat(prefs.writeCount).isEqualTo(1)
        } finally {
            scope.cancel()
        }
    }

    /** 落盘内容必须反映落盘那一刻的队列状态，而不是某次更早的快照。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun persistedSnapshotCarriesLatestStatus() = runTest {
        val prefs = FakePrefs(restored = pausedTasksJson(3))
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            val repo = repository(prefs, scope, StandardTestDispatcher(testScheduler))

            repo.resumeAll()
            advanceUntilIdle()

            val persisted = JSONArray(prefs.lastWritten ?: "")
            val persistedStatuses =
                List(persisted.length()) { persisted.getJSONObject(it).getString("status") }
            assertThat(persistedStatuses)
                .containsExactlyElementsIn(repo.tasks.value.map { it.status.name })
                .inOrder()
        } finally {
            scope.cancel()
        }
    }

    private companion object {
        const val TASK_COUNT = 120
    }
}

/** 只记录「写了几次、最后写成什么」，比 mockk 更适合断言批量落盘次数。 */
private class FakePrefs(restored: String?) : SharedPreferences {

    private val values = mutableMapOf<String, String?>()
    private val writes = mutableListOf<String?>()

    init {
        if (restored != null) values["download_tasks"] = restored
    }

    val writeCount: Int get() = writes.size
    val lastWritten: String? get() = writes.lastOrNull()

    override fun getString(key: String, defValue: String?): String? = values[key] ?: defValue

    override fun edit(): SharedPreferences.Editor = Editor()

    private inner class Editor : SharedPreferences.Editor {
        private val pending = mutableMapOf<String, String?>()
        private var cleared = false

        override fun putString(key: String, value: String?): SharedPreferences.Editor = apply {
            if (cleared) pending.clear()
            pending[key] = value
        }

        override fun commit(): Boolean {
            flush()
            return true
        }

        override fun apply() = flush()

        private fun flush() {
            pending.forEach { (key, value) -> values[key] = value }
            writes += pending["download_tasks"]
            pending.clear()
            cleared = false
        }

        override fun clear(): SharedPreferences.Editor = apply {
            cleared = true
            pending.clear()
        }

        override fun remove(key: String): SharedPreferences.Editor = apply {
            if (cleared) pending.clear()
            pending[key] = null
        }

        override fun putStringSet(key: String, values: MutableSet<String>?) = this
        override fun putInt(key: String, value: Int) = this
        override fun putLong(key: String, value: Long) = this
        override fun putFloat(key: String, value: Float) = this
        override fun putBoolean(key: String, value: Boolean) = this
    }

    override fun getAll(): MutableMap<String, *> = values.toMutableMap()
    override fun getStringSet(key: String, defValues: MutableSet<String>?) = defValues
    override fun getInt(key: String, defValue: Int) = defValue
    override fun getLong(key: String, defValue: Long) = defValue
    override fun getFloat(key: String, defValue: Float) = defValue
    override fun getBoolean(key: String, defValue: Boolean) = defValue
    override fun contains(key: String) = values.containsKey(key)
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
}
