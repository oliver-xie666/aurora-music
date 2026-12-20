package cn.toside.music.nativeapp.domain.local

import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.DownloadStatus
import cn.toside.music.nativeapp.domain.model.DownloadTask
import cn.toside.music.nativeapp.domain.model.SongItem
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Issue #IL33LT：「本地」页把已下载任务分成歌单目录与散曲两组。 */
class LocalLibraryTest {

    private fun task(
        id: String,
        folder: String = "",
        status: DownloadStatus = DownloadStatus.COMPLETED,
        createdAt: Long = 0L,
        completedAt: Long = createdAt,
        name: String = "歌曲$id"
    ) = DownloadTask(
        id = "task-$id",
        song = SongItem(id = id, name = name, singer = "歌手$id", source = "kw", picUrl = "https://pic/$id.jpg"),
        quality = AudioQuality.STANDARD,
        status = status,
        createdAt = createdAt,
        completedAt = completedAt,
        folder = folder
    )

    @Test
    fun groupsCompletedTasksByFolderAndKeepsLooseSongsSeparate() {
        val library = LocalLibrary.from(
            listOf(
                task("1", folder = "Music/Aurora/深夜电台", completedAt = 100, createdAt = 1),
                task("2", folder = "Music/Aurora/深夜电台", completedAt = 100, createdAt = 2),
                task("3", folder = "Music/Aurora/跑步歌单", completedAt = 200, createdAt = 3),
                task("4", completedAt = 50)
            )
        )

        assertThat(library.playlists.map { it.name }).containsExactly("跑步歌单", "深夜电台").inOrder()
        assertThat(library.playlists.first { it.name == "深夜电台" }.songs.map { it.song.id })
            .containsExactly("1", "2").inOrder()
        assertThat(library.looseSongs.map { it.song.id }).containsExactly("4")
        assertThat(library.isEmpty).isFalse()
    }

    @Test
    fun ignoresUnfinishedOrMissingFiles() {
        val library = LocalLibrary.from(
            listOf(
                task("1", folder = "Music/Aurora/歌单", status = DownloadStatus.RUNNING),
                task("2", folder = "Music/Aurora/歌单", status = DownloadStatus.FAILED),
                task("3", folder = "Music/Aurora/歌单", status = DownloadStatus.COMPLETED),
                task("4", status = DownloadStatus.COMPLETED)
            ),
            available = { it.song.id == "3" || it.song.id == "4" }
        )

        assertThat(library.playlists.single().songs.map { it.song.id }).containsExactly("3")
        assertThat(library.looseSongs.map { it.song.id }).containsExactly("4")
    }

    @Test
    fun emptyTaskListProducesEmptyLibrary() {
        val library = LocalLibrary.from(emptyList())
        assertThat(library.isEmpty).isTrue()
    }

    @Test
    fun playlistNameFallsBackToWholeFolderWhenItHasNoSlash() {
        val library = LocalLibrary.from(listOf(task("1", folder = "整张歌单")))
        assertThat(library.playlists.single().name).isEqualTo("整张歌单")
    }
}
