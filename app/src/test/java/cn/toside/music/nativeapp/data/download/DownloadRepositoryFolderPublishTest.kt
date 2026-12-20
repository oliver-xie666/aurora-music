package cn.toside.music.nativeapp.data.download

import android.content.Context
import cn.toside.music.nativeapp.data.repository.SourceRepository
import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.SongItem
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Test

/**
 * Issue #IL31JE：同一个下载队列里，不同任务必须写入各自的目录。
 *
 * 这里不碰真机 MediaStore，只验证仓库在发布文件时按任务的 folder 取 AudioFilePublisher，
 * 而不是用设置里的全局目录覆盖歌单目录。
 */
class DownloadRepositoryFolderPublishTest {

    @Test
    fun completionUsesTaskFolderPublisher() {
        val context = mockk<Context>(relaxed = true)
        val sourceRepository = mockk<SourceRepository>(relaxed = true)
        val downloader = mockk<SongDownloader>()
        val publisher = mockk<AudioFilePublisher>(relaxed = true)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val requestedFolders = mutableListOf<String>()
        every { context.filesDir } returns java.io.File(System.getProperty("java.io.tmpdir") ?: ".")

        io.mockk.coEvery {
            sourceRepository.resolveAudioUrl(any<String>(), any<SongItem>(), any<String>())
        } returns "https://example.test/song.mp3"
        io.mockk.coEvery {
            downloader.download(any<String>(), any<java.io.File>(), any())
        } returns Result.success(Unit)
        every { publisher.isNameTaken(any()) } returns false
        every { publisher.publish(any(), any(), any()) } returns AudioFilePublisher.Published(
            uri = "content://media/1",
            location = "Music/Aurora/深夜电台/歌手 - 歌曲.mp3"
        )

        try {
            val repo = DownloadRepository(
                context = context,
                sourceRepository = sourceRepository,
                scope = scope,
                downloader = downloader,
                prefs = null,
                workerDispatcher = Dispatchers.Unconfined,
                retryDelayMillis = 0L,
                folderProvider = { "Music/Aurora" },
                publisherFactory = { _, folder ->
                    requestedFolders += folder
                    publisher
                }
            )

            repo.enqueue(
                listOf(SongItem(id = "1", name = "歌曲", singer = "歌手", source = "kw")),
                AudioQuality.HIGH,
                folder = "Music/Aurora/深夜电台"
            )

            // resolveUrl 内部切到 Dispatchers.IO，等发布动作真正跑完再断言。
            val deadline = System.currentTimeMillis() + 3_000
            while (System.currentTimeMillis() < deadline && requestedFolders.isEmpty()) {
                Thread.sleep(20)
            }

            assertThat(repo.tasks.value.single().error).isNull()
            assertThat(requestedFolders).containsExactly("Music/Aurora/深夜电台")
            verify(exactly = 1) { publisher.publish(any(), any(), any()) }
            assertThat(repo.tasks.value.single().tempPath)
                .isEqualTo("Music/Aurora/深夜电台/歌手 - 歌曲.mp3")
        } finally {
            scope.cancel()
        }
    }
}
