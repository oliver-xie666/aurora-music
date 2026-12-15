package cn.toside.music.nativeapp.domain.download

import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.DownloadStatus
import cn.toside.music.nativeapp.domain.model.DownloadTask
import cn.toside.music.nativeapp.domain.model.SongItem
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** 已下载标记与重复入队过滤的共同依据：只认「完成且文件还在」的任务。 */
class LocalDownloadIndexTest {

    private fun song(id: String) = SongItem(id = id, name = "歌曲$id", singer = "歌手", source = "kw")

    private fun task(
        id: String,
        status: DownloadStatus = DownloadStatus.COMPLETED,
        folder: String = "",
        uri: String = "content://media/1"
    ) = DownloadTask(
        id = id,
        song = song(id),
        quality = AudioQuality.STANDARD,
        status = status,
        contentUri = uri,
        folder = folder
    )

    @Test
    fun onlyCompletedAndAvailableTasksAreIndexed() {
        val tasks = listOf(
            task("s1"),
            task("s2", uri = ""),
            task("s3", status = DownloadStatus.FAILED),
            task("s4", status = DownloadStatus.RUNNING)
        )
        val index = LocalDownloadIndex.of(tasks) { it.contentUri.isNotBlank() }

        assertThat(index.songKeys).containsExactly("kw:s1")
        assertThat(index.isDownloaded(song("s1"))).isTrue()
        assertThat(index.isDownloaded(song("s2"))).isFalse()
        assertThat(index.isDownloaded(song("s3"))).isFalse()
    }

    @Test
    fun folderCountsOnlyCompletedAvailableTasksWithExplicitFolder() {
        val tasks = listOf(
            task("a", folder = "Music/Aurora/深夜电台"),
            task("b", folder = "Music/Aurora/深夜电台"),
            task("c", folder = "Music/Aurora/深夜电台", uri = ""),
            task("d", folder = "Music/Aurora/深夜电台", status = DownloadStatus.FAILED),
            task("e", folder = "")
        )
        val index = LocalDownloadIndex.of(tasks) { it.contentUri.isNotBlank() }

        assertThat(index.folderCounts).containsExactly("Music/Aurora/深夜电台", 2)
        assertThat(index.countForFolder("Music/Aurora/深夜电台")).isEqualTo(2)
        assertThat(index.countForFolder("Music/Aurora/未下载")).isEqualTo(0)
        assertThat(index.countForFolder("")).isEqualTo(0)
    }

    @Test
    fun duplicateCopiesCountOncePerSongButEachFolderKeepsItsOwnCount() {
        val tasks = listOf(
            task("s1", folder = "Music/Aurora/A", uri = "content://media/1"),
            task("s1", folder = "Music/Aurora/B", uri = "content://media/2")
        )
        val index = LocalDownloadIndex.of(tasks) { true }

        assertThat(index.songKeys).containsExactly("kw:s1")
        assertThat(index.folderCounts).containsExactly("Music/Aurora/A", 1, "Music/Aurora/B", 1)
    }

    @Test
    fun downloadedCountMatchesSongsPresentInTheList() {
        val index = LocalDownloadIndex(songKeys = setOf("kw:s1", "kw:s2"))
        val songs = listOf(song("s1"), song("s2"), song("s3"))

        assertThat(index.downloadedCount(songs)).isEqualTo(2)
        assertThat(index.downloadedCount(listOf(song("s3")))).isEqualTo(0)
        assertThat(index.downloadedCount(emptyList())).isEqualTo(0)
    }

    @Test
    fun withoutDownloadedKeepsSelectionOrderAndSkipsOnlyLocalSongs() {
        val index = LocalDownloadIndex(songKeys = setOf("kw:s2", "kw:s4"))
        val songs = listOf(song("s1"), song("s2"), song("s3"), song("s4"), song("s5"))

        assertThat(index.withoutDownloaded(songs).map { it.id })
            .containsExactly("s1", "s3", "s5").inOrder()
    }

    @Test
    fun missingFileMakesCompletedTaskLoseItsMark() {
        val task = task("s1", folder = "Music/Aurora/A")
        val present = LocalDownloadIndex.of(listOf(task)) { true }
        val missing = LocalDownloadIndex.of(listOf(task)) { false }

        assertThat(present.isDownloaded(song("s1"))).isTrue()
        assertThat(missing.isDownloaded(song("s1"))).isFalse()
        assertThat(missing.folderCounts).isEmpty()
    }
}
