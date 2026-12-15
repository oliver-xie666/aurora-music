package cn.toside.music.nativeapp.data.download

import cn.toside.music.nativeapp.data.repository.SourceRepository
import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.DownloadStatus
import cn.toside.music.nativeapp.domain.model.DownloadTask
import cn.toside.music.nativeapp.domain.model.SongItem
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 本地文件被移走 / 删除后，重新入队不应被旧的「已完成」记录挡住。
 *
 * 现场复现：把已下载歌曲的文件从文件夹删掉后重启，绿勾会消失、下载全部面板也会把这首歌
 * 算进「共 N 首」，但确认后仓库按「同歌同音质同目录已有任务」直接跳过它，导致面板数量
 * 与实际入队数量对不上，这首歌永远下不回来。
 */
class DownloadRepositoryRemovedFileTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val sourceRepository = mockk<SourceRepository>(relaxed = true)
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        coEvery { sourceRepository.resolveAudioUrl(any<String>(), any<SongItem>(), any<String>()) } returns null
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun song(id: String) = SongItem(id = id, name = "歌曲$id", singer = "歌手", source = "kg")

    private fun completedTaskJson(
        id: String,
        tempPath: String,
        songId: String = "1",
        folder: String = "",
        quality: AudioQuality = AudioQuality.HIGH
    ): String = JSONObject().apply {
        put("id", id)
        put("quality", quality.name)
        put("status", DownloadStatus.COMPLETED.name)
        put("downloaded", 1024L)
        put("total", 1024L)
        put("fileName", "歌曲$songId.mp3")
        put("contentUri", "")
        put("tempPath", tempPath)
        put("error", "")
        put("createdAt", 1L)
        put("completedAt", 2L)
        put("folder", folder)
        put(
            "song",
            JSONObject().apply {
                put("id", songId)
                put("name", "歌曲$songId")
                put("singer", "歌手")
                put("album", "")
                put("durationMs", 0L)
                put("picUrl", "")
                put("source", "kg")
                put("quality", quality.name)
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
    }.toString()

    private fun repository(
        prefs: RecordingPrefs,
        available: (DownloadTask) -> Boolean = { task -> File(task.tempPath).let { it.isFile && it.length() > 0L } }
    ) = DownloadRepository(
        context = null,
        sourceRepository = sourceRepository,
        scope = scope,
        prefs = prefs,
        workerDispatcher = Dispatchers.Unconfined,
        retryDelayMillis = 0L,
        localFileAvailability = available
    )

    @Test
    fun enqueueReplacesCompletedTaskWhoseFileWasRemoved() {
        val missing = File(tempFolder.root, "gone.mp3")
        val prefs = RecordingPrefs(restored = "[${completedTaskJson("old-task", missing.absolutePath)}]")
        val repo = repository(prefs)
        assertThat(repo.tasks.value.map { it.id }).containsExactly("old-task")

        val added = repo.enqueue(listOf(song("1")), AudioQuality.HIGH)

        assertThat(added).isEqualTo(1)
        assertThat(repo.tasks.value).hasSize(1)
        assertThat(repo.tasks.value.single().id).isNotEqualTo("old-task")
    }

    @Test
    fun enqueueReplacesRemovedTaskInTheSameFolder() {
        val missing = File(tempFolder.root, "gone-in-folder.mp3")
        val folder = "Music/Aurora/深夜电台"
        val prefs = RecordingPrefs(
            restored = "[${completedTaskJson("old-task", missing.absolutePath, folder = folder)}]"
        )
        val repo = repository(prefs)

        val added = repo.enqueue(listOf(song("1")), AudioQuality.HIGH, folder = folder)

        assertThat(added).isEqualTo(1)
        assertThat(repo.tasks.value).hasSize(1)
        assertThat(repo.tasks.value.single().id).isNotEqualTo("old-task")
    }

    @Test
    fun enqueueStillSkipsCompletedTaskWhoseFileIsStillThere() {
        val kept = tempFolder.newFile("kept.mp3").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val prefs = RecordingPrefs(restored = "[${completedTaskJson("old-task", kept.absolutePath)}]")
        val repo = repository(prefs)

        val added = repo.enqueue(listOf(song("1")), AudioQuality.HIGH)

        assertThat(added).isEqualTo(0)
        assertThat(repo.tasks.value.map { it.id }).containsExactly("old-task")
    }
}
