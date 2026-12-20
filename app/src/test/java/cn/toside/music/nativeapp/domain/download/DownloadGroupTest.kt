package cn.toside.music.nativeapp.domain.download

import cn.toside.music.nativeapp.domain.model.FavoritePlaylist
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.domain.model.SourceType
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Issue #IL31JE：收藏歌单下载必须按歌单拆成独立落盘分组。
 *
 * 这里只锁纯逻辑：文件夹名来自歌单标题、非法字符被清洗、空歌单不成组。
 * 真正写盘位置由 DownloadRepository 按任务 folder 派发。
 */
class DownloadGroupTest {

    private fun song(id: String) = SongItem(id = id, name = "歌曲$id", singer = "歌手", source = "kw")

    private fun playlist(title: String) = FavoritePlaylist(
        id = "p-1",
        title = title,
        source = SourceType.KW
    )

    @Test
    fun playlistGroupUsesSanitizedTitleUnderCurrentFolder() {
        val group = DownloadGroup.forPlaylist(
            playlist = playlist("周杰伦 / 精选:"),
            songs = listOf(song("1"), song("2")),
            baseFolder = "Music/Aurora"
        )

        assertThat(group).isNotNull()
        assertThat(group!!.folder).isEqualTo("Music/Aurora/周杰伦 精选")
        assertThat(group.key).isEqualTo("kw:p-1")
        assertThat(group.songs.map { it.id }).containsExactly("1", "2").inOrder()
    }

    @Test
    fun blankPlaylistTitleGetsFallbackFolderName() {
        val group = DownloadGroup.forPlaylist(
            playlist = playlist("   "),
            songs = listOf(song("1")),
            baseFolder = "Music/Aurora"
        )

        assertThat(group?.folder).isEqualTo("Music/Aurora/未命名歌单")
    }

    @Test
    fun emptyPlaylistDoesNotProduceDownloadGroup() {
        val group = DownloadGroup.forPlaylist(
            playlist = playlist("周末循环"),
            songs = emptyList(),
            baseFolder = "Music/Aurora"
        )

        assertThat(group).isNull()
    }

    @Test
    fun batchFlattensSongsButKeepsGroupFolders() {
        val first = DownloadGroup("kw:p-1", "Music/Aurora/歌单 A", listOf(song("1")))
        val second = DownloadGroup("tx:p-2", "Music/Aurora/歌单 B", listOf(song("2")))
        val batch = PlaylistDownloadBatch("下载 2 张歌单", listOf(first, second))

        assertThat(batch.groups.map { it.folder })
            .containsExactly("Music/Aurora/歌单 A", "Music/Aurora/歌单 B").inOrder()
        assertThat(batch.songs.map { it.id }).containsExactly("1", "2").inOrder()
    }
}
