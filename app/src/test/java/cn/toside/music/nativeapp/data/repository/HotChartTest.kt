package cn.toside.music.nativeapp.data.repository

import cn.toside.music.nativeapp.data.cache.LruMemoryCache
import cn.toside.music.nativeapp.data.engine.SourceEngine
import cn.toside.music.nativeapp.domain.model.HotChartCatalog
import cn.toside.music.nativeapp.domain.model.SourceType
import com.google.common.truth.Truth.assertThat
import io.mockk.mockk
import org.junit.Test

/**
 * 搜索页「热门榜单」（Issue #IL34ID，docs/features/19-search-hot-charts.md）。
 */
class HotChartTest {

    private val repository = SourceRepository(
        mockk<SourceEngine>(relaxed = true),
        LruMemoryCache(maxEntries = 2)
    )

    @Test
    fun catalogCoversPlatformsAndSkipsCustom() {
        for (source in listOf(SourceType.WY, SourceType.TX, SourceType.KG, SourceType.KW, SourceType.MG)) {
            val charts = HotChartCatalog.forSource(source)
            assertThat(charts).hasSize(3)
            charts.forEach { chart ->
                assertThat(chart.source).isEqualTo(source)
                assertThat(chart.title).isNotEmpty()
                assertThat(chart.subtitle).isNotEmpty()
                assertThat(chart.id).isNotEmpty()
            }
        }
        assertThat(HotChartCatalog.forSource(SourceType.WY).first().id).isEqualTo("3778678")
        assertThat(HotChartCatalog.forSource(SourceType.MG).map { it.id })
            .containsExactly("search:热歌", "search:新歌", "search:飙升").inOrder()
        assertThat(HotChartCatalog.forSource(SourceType.CUSTOM)).isEmpty()
    }

    @Test
    fun qqChartParserMapsSongFields() {
        val songs = repository.parseQqChartResponse(
            """{"code":0,"songlist":[{"data":{"songid":756292102,"songmid":"004QM8Pq3KdCRj","songname":"尘埃","singer":[{"name":"王菲"}],"albumname":"是名王菲","albummid":"002mHNSC3AMxG0","interval":281,"strMediaMid":"004QM8Pq3KdCRj"}}]}"""
        )
        assertThat(songs).hasSize(1)
        assertThat(songs[0].id).isEqualTo("756292102")
        assertThat(songs[0].name).isEqualTo("尘埃")
        assertThat(songs[0].singer).isEqualTo("王菲")
        assertThat(songs[0].album).isEqualTo("是名王菲")
        assertThat(songs[0].durationMs).isEqualTo(281_000L)
        assertThat(songs[0].source).isEqualTo(SourceType.TX.id)
        assertThat(songs[0].meta.songmid).isEqualTo("004QM8Pq3KdCRj")
    }

    @Test
    fun kugouChartParserMapsSongFields() {
        val songs = repository.parseKugouChartResponse(
            """{"status":1,"errcode":0,"data":{"total":500,"info":[{"filename":"金志文 - 小熊 (依然依然)","hash":"1F534AA9C430706E9A7D252FE4CE11D9","remark":"小熊 (依然依然)","duration":228,"album_id":"217907363","album_sizable_cover":"http://imge.kugou.com/stdmusic/{size}/a.jpg","320hash":"C2CF3066454B345D","sqhash":"F58D35DF2583BE4E"}]}}"""
        )
        assertThat(songs).hasSize(1)
        assertThat(songs[0].id).isEqualTo("1F534AA9C430706E9A7D252FE4CE11D9")
        assertThat(songs[0].name).isEqualTo("小熊 (依然依然)")
        assertThat(songs[0].singer).isEqualTo("金志文")
        assertThat(songs[0].durationMs).isEqualTo(228_000L)
        assertThat(songs[0].picUrl).isEqualTo("http://imge.kugou.com/stdmusic/400/a.jpg")
        assertThat(songs[0].meta.qualityHashes).containsKey("flac")
    }

    @Test
    fun kuwoChartParserMapsSongFields() {
        val songs = repository.parseKuwoChartResponse(
            """{"code":200,"data":{"musicList":[{"musicrid":"MUSIC_646859398","rid":646859398,"name":"大梦归","artist":"周深","album":"兰香如故","duration":229,"albumpic":"http://img2.kuwo.cn/a.jpg"}]}}"""
        )
        assertThat(songs).hasSize(1)
        assertThat(songs[0].id).isEqualTo("646859398")
        assertThat(songs[0].name).isEqualTo("大梦归")
        assertThat(songs[0].singer).isEqualTo("周深")
        assertThat(songs[0].album).isEqualTo("兰香如故")
        assertThat(songs[0].durationMs).isEqualTo(229_000L)
        assertThat(songs[0].source).isEqualTo(SourceType.KW.id)
    }

    @Test
    fun malformedChartResponseFailsInsteadOfLookingEmpty() {
        fun assertMalformed(block: () -> Unit) {
            val thrown = runCatching { block() }
            assertThat(thrown.exceptionOrNull()).isInstanceOf(IllegalStateException::class.java)
        }
        assertMalformed { repository.parseQqChartResponse("<html>502</html>") }
        assertMalformed { repository.parseQqChartResponse("""{"code":1000,"songlist":[]}""") }
        assertMalformed { repository.parseKugouChartResponse("""{"status":0,"data":{"info":[]}}""") }
        assertMalformed { repository.parseKugouChartResponse("""{"status":1}""") }
        assertMalformed { repository.parseKuwoChartResponse("""{"code":500,"data":{"musicList":[]}}""") }
        assertMalformed { repository.parseKuwoChartResponse("""{"code":200,"data":{}}""") }
    }
}
