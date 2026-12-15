package cn.toside.music.nativeapp.data.repository

import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.domain.model.SongMeta
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 收藏曲目的取链关键字段必须随持久化保留（Issue #IL31K2 / #IL31JS）。
 *
 * QQ 音乐取链只认 songmid；旧实现落盘时把它丢了，重启后从收藏播放 QQ 曲目
 * 会用纯数字 id 去取链，音源脚本因此报「音源未能解析播放链接」。
 */
class FavoriteSongMetaJsonTest {

    private val qqSong = SongItem(
        id = "97773",
        name = "晴天",
        singer = "周杰伦",
        album = "叶惠美",
        durationMs = 269_000L,
        picUrl = "https://example.com/cover.jpg",
        source = "tx",
        quality = AudioQuality.HIGH,
        isLiked = true,
        meta = SongMeta(
            songmid = "0039MnYb0qxYhV",
            strMediaMid = "003Qui1q2u1Zho",
            albumId = "000MkMni19ClKG",
            albumName = "叶惠美",
            qualityHashes = mapOf("320k" to "hash320", "flac" to "hashflac"),
            declaredQualities = listOf("320k", "flac")
        )
    )

    @Test
    fun qqSongMidSurvivesEncodeDecodeRoundTrip() {
        val restored = decodeFavoriteSongs(encodeFavoriteSongs(listOf(qqSong))).single()

        assertThat(restored.meta.songmid).isEqualTo("0039MnYb0qxYhV")
        assertThat(restored.source).isEqualTo("tx")
        assertThat(restored.id).isEqualTo("97773")
    }

    @Test
    fun allResolveRelevantMetaFieldsSurviveRoundTrip() {
        val restored = decodeFavoriteSongs(encodeFavoriteSongs(listOf(qqSong))).single()

        assertThat(restored.meta.strMediaMid).isEqualTo("003Qui1q2u1Zho")
        assertThat(restored.meta.albumId).isEqualTo("000MkMni19ClKG")
        assertThat(restored.meta.albumName).isEqualTo("叶惠美")
        assertThat(restored.meta.qualityHashes).hasSize(2)
        assertThat(restored.meta.qualityHashes["320k"]).isEqualTo("hash320")
        assertThat(restored.meta.qualityHashes["flac"]).isEqualTo("hashflac")
        assertThat(restored.meta.declaredQualities).containsExactly("320k", "flac").inOrder()
    }

    @Test
    fun legacyFavoriteDataWithoutMetaStillLoads() {
        val legacy = """[{"id":"97773","name":"晴天","singer":"周杰伦","source":"tx","qualities":["128k","320k"]}]"""

        val restored = decodeFavoriteSongs(legacy).single()

        assertThat(restored.id).isEqualTo("97773")
        assertThat(restored.meta.songmid).isEmpty()
        assertThat(restored.meta.declaredQualities).containsExactly("128k", "320k").inOrder()
    }

    @Test
    fun brokenJsonDegradesToEmptyInsteadOfCrashing() {
        assertThat(decodeFavoriteSongs(null)).isEmpty()
        assertThat(decodeFavoriteSongs("不是 JSON")).isEmpty()
        assertThat(encodeFavoriteSongs(emptyList())).isEqualTo("[]")
    }
}
