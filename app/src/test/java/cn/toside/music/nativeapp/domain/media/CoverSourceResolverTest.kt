package cn.toside.music.nativeapp.domain.media

import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.domain.model.SourceType
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 封面来源解析：决定一次封面加载该先读本地内嵌图还是直接走平台地址。
 *
 * 规则只有两条，但每条都对应真实踩过的坑：
 * - 本地播放的曲目，`playUrl` 是 content:// 或 file://，能读内嵌封面，且离线可用；
 * - 同一字段也可能是 http 直链（在线播放时的音源地址），此时它不是本地文件，
 *   交给 MediaMetadataRetriever 只会白跑一趟。
 */
class CoverSourceResolverTest {

    @Test
    fun `online song falls back to platform cover url`() {
        val song = SongItem(
            id = "kw:1",
            name = "红豆",
            singer = "王菲",
            picUrl = "https://img1.kuwo.cn/star/albumcover/120/s4s15/47/939624580.jpg",
            source = SourceType.KW.id,
            playUrl = "https://m701.music.126.net/song.mp3"
        )

        val source = CoverSourceResolver.resolve(song)

        assertThat(source.localUri).isNull()
        assertThat(source.remoteUrl).isEqualTo(song.picUrl)
        assertThat(source.isMissing).isFalse()
    }

    @Test
    fun `online song without cover url is missing`() {
        val song = SongItem(id = "wy:2", name = "寓言", singer = "王菲", picUrl = null, source = SourceType.WY.id)

        val source = CoverSourceResolver.resolve(song)

        assertThat(source.isMissing).isTrue()
    }

    @Test
    fun `blank cover url counts as missing`() {
        val song = SongItem(id = "wy:3", name = "寓言", singer = "王菲", picUrl = "   ", source = SourceType.WY.id)

        assertThat(CoverSourceResolver.resolve(song).isMissing).isTrue()
    }

    @Test
    fun `local song prefers embedded artwork from content uri`() {
        val song = SongItem(
            id = "kw:4",
            name = "红豆",
            singer = "王菲",
            picUrl = "https://img1.kuwo.cn/star/albumcover/500/s4s15/47/939624580.jpg",
            source = SourceType.LOCAL_ID,
            playUrl = "content://media/external/audio/media/42"
        )

        val source = CoverSourceResolver.resolve(song)

        assertThat(source.localUri).isEqualTo("content://media/external/audio/media/42")
        // 内嵌封面读不到时仍要能回退到平台地址，两条路都留着。
        assertThat(source.remoteUrl).isEqualTo(song.picUrl)
    }

    @Test
    fun `local song with file uri still reads embedded artwork`() {
        val song = SongItem(
            id = "kw:5",
            name = "红豆",
            singer = "王菲",
            source = SourceType.LOCAL_ID,
            playUrl = "file:///storage/emulated/0/Music/Aurora/红豆.mp3"
        )

        assertThat(CoverSourceResolver.resolve(song).localUri)
            .isEqualTo("file:///storage/emulated/0/Music/Aurora/红豆.mp3")
    }

    @Test
    fun `http play url is not treated as local artwork source`() {
        val song = SongItem(
            id = "kw:6",
            name = "红豆",
            singer = "王菲",
            source = SourceType.LOCAL_ID,
            playUrl = "https://m701.music.126.net/song.mp3"
        )

        val source = CoverSourceResolver.resolve(song)

        assertThat(source.localUri).isNull()
        assertThat(source.isMissing).isTrue()
    }

    @Test
    fun `online song never reads artwork from its play url`() {
        val song = SongItem(
            id = "kw:7",
            name = "红豆",
            singer = "王菲",
            source = SourceType.KW.id,
            playUrl = "file:///storage/emulated/0/Music/Aurora/红豆.mp3"
        )

        assertThat(CoverSourceResolver.resolve(song).localUri).isNull()
    }
}
