package cn.toside.music.nativeapp.ui.screens.download

import cn.toside.music.nativeapp.domain.model.SongItem
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 「下载全部 / 下载选择」共用的批次构造规则。
 *
 * 关键约束是空批次必须构造不出实例：歌单页与收藏页都会出现空列表
 * （空歌单、多选一首没勾、收藏被清空），此时点按钮不能弹出音质面板。
 */
class DownloadBatchTest {

    private fun song(id: String, name: String) =
        SongItem(id = id, name = name, singer = "周杰伦", source = "kw")

    @Test
    fun ofReturnsNullForEmptySongs() {
        assertThat(DownloadBatch.of(emptyList())).isNull()
    }

    @Test
    fun ofDefaultsTitleToDownloadAll() {
        val batch = DownloadBatch.of(listOf(song("1", "晴天")))

        assertThat(batch).isNotNull()
        assertThat(batch!!.title).isEqualTo("下载全部")
    }

    @Test
    fun ofKeepsSongOrderAndCount() {
        val songs = listOf(song("1", "晴天"), song("2", "夜曲"), song("3", "稻香"))

        val batch = DownloadBatch.of(songs)

        assertThat(batch).isNotNull()
        assertThat(batch!!.songs).containsExactly(songs[0], songs[1], songs[2]).inOrder()
        assertThat(batch.songs).hasSize(3)
    }

    @Test
    fun ofPassesCustomTitleThrough() {
        val batch = DownloadBatch.of(listOf(song("1", "晴天")), title = "下载选择")

        assertThat(batch).isNotNull()
        assertThat(batch!!.title).isEqualTo("下载选择")
    }

    @Test
    fun ofReturnsNullForEmptySongsEvenWithCustomTitle() {
        assertThat(DownloadBatch.of(emptyList(), title = "下载选择")).isNull()
    }
}
