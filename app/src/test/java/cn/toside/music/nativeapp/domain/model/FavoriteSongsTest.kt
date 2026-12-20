package cn.toside.music.nativeapp.domain.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 收藏曲目的批量取消：按 source + id 匹配、保持剩余顺序、跨平台同 ID 不互相误删。
 * 对应「我的 → 收藏曲目」的批量态。
 */
class FavoriteSongsTest {

    private fun song(
        id: String,
        source: String = "kw",
        name: String = "歌曲 $id"
    ) = SongItem(id = id, name = name, singer = "歌手", source = source)

    @Test
    fun keyIsScopedBySource() {
        assertThat(FavoriteSongs.keyOf(song("1", "kw"))).isEqualTo("kw:1")
        assertThat(FavoriteSongs.keyOf(song("1", "tx"))).isEqualTo("tx:1")
    }

    @Test
    fun removeAllDropsSelectedSongsAndKeepsOrder() {
        val saved = listOf(song("3"), song("2"), song("1"))

        val afterRemove = FavoriteSongs.removeAll(saved, listOf(song("2")))

        assertThat(afterRemove.map { it.id }).containsExactly("3", "1").inOrder()
    }

    @Test
    fun removeAllKeepsSameIdOnOtherSource() {
        val saved = listOf(song("42", "kw"), song("42", "tx"))

        val afterRemove = FavoriteSongs.removeAll(saved, listOf(song("42", "kw")))

        assertThat(afterRemove.map { it.source }).containsExactly("tx")
    }

    @Test
    fun removeAllMatchesEvenWhenRuntimeFieldsDiffer() {
        // 列表条目带 isLiked=true，调用方手上的副本可能没带，整对象相等会删不掉。
        val saved = listOf(song("5").copy(isLiked = true))

        assertThat(FavoriteSongs.removeAll(saved, listOf(song("5")))).isEmpty()
    }

    @Test
    fun removeAllWithEmptyTargetsKeepsEverything() {
        val saved = listOf(song("1"), song("2"))

        assertThat(FavoriteSongs.removeAll(saved, emptyList())).hasSize(2)
    }

    @Test
    fun removeAllIgnoresUnknownSongs() {
        val saved = listOf(song("1"))

        assertThat(FavoriteSongs.removeAll(saved, listOf(song("404"))).map { it.id })
            .containsExactly("1")
    }
}
