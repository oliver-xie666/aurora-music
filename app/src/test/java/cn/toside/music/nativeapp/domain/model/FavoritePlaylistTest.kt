package cn.toside.music.nativeapp.domain.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 收藏歌单的纯逻辑：同一张歌单只保留一条、新收藏排在最前、跨平台同 ID 不互相覆盖。
 * 对应 docs/features/15-favorite-playlist.md。
 */
class FavoritePlaylistTest {

    private fun playlist(
        id: String,
        source: SourceType = SourceType.KW,
        title: String = "歌单 $id"
    ) = FavoritePlaylist(id = id, title = title, source = source)

    @Test
    fun keyIsScopedBySource() {
        assertThat(playlist("42", SourceType.KW).key).isEqualTo("kw:42")
        assertThat(playlist("42", SourceType.TX).key).isEqualTo("tx:42")
    }

    @Test
    fun togglingNewPlaylistAddsItToTheFront() {
        val first = playlist("1")
        val second = playlist("2")

        val afterFirst = FavoritePlaylist.toggle(emptyList(), first)
        assertThat(afterFirst).containsExactly(first)

        val afterSecond = FavoritePlaylist.toggle(afterFirst, second)
        // 最近收藏的排在最前，与「我的」页列表顺序一致。
        assertThat(afterSecond.map { it.id }).containsExactly("2", "1").inOrder()
    }

    @Test
    fun togglingSavedPlaylistRemovesIt() {
        val saved = FavoritePlaylist.toggle(emptyList(), playlist("1"))

        val afterToggle = FavoritePlaylist.toggle(saved, playlist("1"))

        assertThat(afterToggle).isEmpty()
    }

    @Test
    fun sameIdOnDifferentSourcesAreDistinct() {
        val kw = playlist("42", SourceType.KW, "酷我歌单")
        val tx = playlist("42", SourceType.TX, "QQ 歌单")

        val saved = FavoritePlaylist.toggle(FavoritePlaylist.toggle(emptyList(), kw), tx)

        assertThat(saved).hasSize(2)
        assertThat(saved.map { it.key }).containsExactly("tx:42", "kw:42")
    }

    @Test
    fun removingOneSourceKeepsTheOther() {
        val kw = playlist("42", SourceType.KW)
        val tx = playlist("42", SourceType.TX)
        val saved = FavoritePlaylist.toggle(FavoritePlaylist.toggle(emptyList(), kw), tx)

        val afterRemove = FavoritePlaylist.toggle(saved, kw)

        assertThat(afterRemove.map { it.key }).containsExactly("tx:42")
    }
}
