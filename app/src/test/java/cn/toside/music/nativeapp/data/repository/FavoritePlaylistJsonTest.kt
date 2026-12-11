package cn.toside.music.nativeapp.data.repository

import cn.toside.music.nativeapp.domain.model.FavoritePlaylist
import cn.toside.music.nativeapp.domain.model.SourceType
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 收藏歌单的本地持久化：JSON 编解码必须自成闭环（写出再读回等值），
 * 且旧数据 / 损坏数据不能让收藏整体丢失或崩溃。
 */
class FavoritePlaylistJsonTest {

    private val sample = listOf(
        FavoritePlaylist(
            id = "10086",
            title = "夜跑低音",
            source = SourceType.TX,
            coverUrl = "https://example.com/cover.jpg",
            description = "适合夜跑",
            playCount = 120_000L,
            songCount = 30,
            savedAtMillis = 1_700_000_000_000L
        ),
        FavoritePlaylist(id = "42", title = "酷我热歌", source = SourceType.KW)
    )

    @Test
    fun encodeThenDecodeRoundTrips() {
        val restored = decodeFavoritePlaylists(encodeFavoritePlaylists(sample))

        assertThat(restored).isEqualTo(sample)
    }

    @Test
    fun emptyListEncodesToEmptyArrayAndBack() {
        val encoded = encodeFavoritePlaylists(emptyList())

        assertThat(encoded).isEqualTo("[]")
        assertThat(decodeFavoritePlaylists(encoded)).isEmpty()
    }

    @Test
    fun brokenJsonDegradesToEmptyInsteadOfCrashing() {
        assertThat(decodeFavoritePlaylists("不是 JSON")).isEmpty()
        assertThat(decodeFavoritePlaylists(null)).isEmpty()
        assertThat(decodeFavoritePlaylists("")).isEmpty()
    }

    @Test
    fun entryWithoutIdentityIsSkippedAndOthersSurvive() {
        val json = """
            [
              {"title":"没有 id 的脏数据","source":"kw"},
              {"id":"42","title":"酷我热歌","source":"kw","songCount":18}
            ]
        """.trimIndent()

        val restored = decodeFavoritePlaylists(json)

        assertThat(restored).hasSize(1)
        assertThat(restored.single().id).isEqualTo("42")
        assertThat(restored.single().songCount).isEqualTo(18)
    }

    @Test
    fun unknownSourceFallsBackToKwSoEntryIsNotLost() {
        val restored = decodeFavoritePlaylists("""[{"id":"7","title":"旧数据","source":"网易"}]""")

        assertThat(restored).hasSize(1)
        assertThat(restored.single().source).isEqualTo(SourceType.KW)
        assertThat(restored.single().title).isEqualTo("旧数据")
    }
}
