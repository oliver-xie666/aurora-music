package cn.toside.music.nativeapp.data.download

import android.content.SharedPreferences
import cn.toside.music.nativeapp.data.repository.SourceRepository
import cn.toside.music.nativeapp.domain.model.AudioQuality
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
import org.junit.Test

/**
 * Issue #IL31JE：下载任务的 folder 必须跟任务一起持久化。
 *
 * 歌单下载冻结的是「入队时的歌单文件夹」，不受后续设置里全局目录变化影响；
 * 旧版任务没有 folder 字段时回落到空串，继续沿用全局目录。
 */
class DownloadTaskFolderTest {

    private val sourceRepository = mockk<SourceRepository>(relaxed = true)

    private fun song(id: String) = SongItem(id = id, name = "歌曲$id", singer = "歌手", source = "kw")

    private fun repository(
        prefs: SharedPreferences? = null,
        scope: CoroutineScope,
        dispatcher: CoroutineDispatcher,
        folderProvider: () -> String = { "Music/Aurora" }
    ) = DownloadRepository(
        context = null,
        sourceRepository = sourceRepository,
        scope = scope,
        prefs = prefs,
        workerDispatcher = dispatcher,
        retryDelayMillis = 0L,
        concurrencyProvider = { 0 },
        folderProvider = folderProvider
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun enqueueStoresDedicatedFolderOnTask() = runTest {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            val repo = repository(scope = scope, dispatcher = StandardTestDispatcher(testScheduler))
            repo.enqueue(
                listOf(song("1")),
                AudioQuality.HIGH,
                folder = "Music/Aurora/周杰伦 精选"
            )
            advanceUntilIdle()

            assertThat(repo.tasks.value.single().folder).isEqualTo("Music/Aurora/周杰伦 精选")
        } finally {
            scope.cancel()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun folderSurvivesPersistAndRestore() = runTest {
        val prefs = RecordingPrefs(restored = null)
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            val first = repository(prefs, scope, StandardTestDispatcher(testScheduler))
            first.enqueue(
                listOf(song("1")),
                AudioQuality.HIGH,
                folder = "Music/Aurora/深夜电台"
            )
            advanceUntilIdle()

            val persisted = JSONArray(prefs.lastWritten ?: "[]")
            assertThat(persisted.getJSONObject(0).getString("folder")).isEqualTo("Music/Aurora/深夜电台")

            val second = repository(prefs, scope, StandardTestDispatcher(testScheduler))
            advanceUntilIdle()
            assertThat(second.tasks.value.single().folder).isEqualTo("Music/Aurora/深夜电台")
        } finally {
            scope.cancel()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun legacyTaskWithoutFolderUsesGlobalFolderAtRestore() = runTest {
        val legacy = JSONArray().put(
            org.json.JSONObject().apply {
                put("id", "legacy-1")
                put("quality", AudioQuality.HIGH.name)
                put("status", "PAUSED")
                put("song", org.json.JSONObject().apply {
                    put("id", "song-1")
                    put("name", "旧任务")
                    put("source", "kw")
                    put("quality", AudioQuality.HIGH.name)
                })
            }
        ).toString()
        val prefs = RecordingPrefs(restored = legacy)
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            val repo = repository(prefs, scope, StandardTestDispatcher(testScheduler))
            advanceUntilIdle()

            assertThat(repo.tasks.value.single().folder).isEmpty()
        } finally {
            scope.cancel()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun dedupeSeparatesSameSongInDifferentFolders() = runTest {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            val repo = repository(scope = scope, dispatcher = StandardTestDispatcher(testScheduler))
            assertThat(repo.enqueue(listOf(song("1")), AudioQuality.HIGH)).isEqualTo(1)
            assertThat(
                repo.enqueue(
                    listOf(song("1")),
                    AudioQuality.HIGH,
                    folder = "Music/Aurora/歌单 A"
                )
            ).isEqualTo(1)
            assertThat(
                repo.enqueue(
                    listOf(song("1")),
                    AudioQuality.HIGH,
                    folder = "Music/Aurora/歌单 A"
                )
            ).isEqualTo(0)
            assertThat(repo.tasks.value).hasSize(2)
        } finally {
            scope.cancel()
        }
    }
}
