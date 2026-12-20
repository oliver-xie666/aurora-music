package cn.toside.music.nativeapp.data.repository

import cn.toside.music.nativeapp.data.cache.LruMemoryCache
import cn.toside.music.nativeapp.data.engine.SourceEngine
import cn.toside.music.nativeapp.domain.model.SourceType
import com.google.common.truth.Truth.assertThat
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * 搜索页「歌手」分类（Issue #IL33MG，docs/features/18-artist-search.md）。
 * 单独成文件，避免与其他并行改动共用 SourceRepositoryTest.kt 造成冲突。
 */
class ArtistSearchTest {

    private val repository = SourceRepository(
        mockk<SourceEngine>(relaxed = true),
        LruMemoryCache(maxEntries = 2)
    )

    @Test
    fun artistSearchUrlsMatchProviders() {
        val wy = repository.buildArtistSearchUrl("周杰伦", SourceType.WY)
        assertThat(wy?.queryParameter("type")).isEqualTo("100")
        assertThat(wy?.queryParameter("s")).isEqualTo("周杰伦")

        val kw = repository.buildArtistSearchUrl("周杰伦", SourceType.KW)
        assertThat(kw?.queryParameter("ft")).isEqualTo("artist")
        assertThat(kw?.queryParameter("all")).isEqualTo("周杰伦")

        val kg = repository.buildArtistSearchUrl("周杰伦", SourceType.KG)
        assertThat(kg?.host).isEqualTo("mobilecdn.kugou.com")
        assertThat(kg?.encodedPath).isEqualTo("/api/v3/search/singer")
        assertThat(kg?.queryParameter("keyword")).isEqualTo("周杰伦")

        assertThat(repository.buildArtistSearchUrl("周杰伦", SourceType.TX)?.toString())
            .contains("musics.fcg")

        val mg = repository.buildArtistSearchUrl("周杰伦", SourceType.MG)
        assertThat(mg?.queryParameter("searchSwitch")).contains("\"singer\":1")
        assertThat(mg?.queryParameter("text")).isEqualTo("周杰伦")

        assertThat(repository.buildArtistSearchUrl("周杰伦", SourceType.CUSTOM)).isNull()
    }

    @Test
    fun artistSearchRequestsMatchProviders() {
        val tx = repository.buildArtistSearchRequest("周杰伦", SourceType.TX)!!
        assertThat(tx.method).isEqualTo("POST")
        assertThat(tx.url.queryParameter("sign")).startsWith("zzc")
        val txBody = okio.Buffer().also { tx.body?.writeTo(it) }.readUtf8()
        assertThat(txBody).contains("\"search_type\":1")

        val mg = repository.buildArtistSearchRequest("周杰伦", SourceType.MG)!!
        assertThat(mg.header("sign")).isNotEmpty()
        assertThat(mg.header("deviceId")).isEqualTo("963B7AA0D21511ED807EE5846EC87D20")

        assertThat(repository.buildArtistSearchRequest("周杰伦", SourceType.CUSTOM)).isNull()
    }

    @Test
    fun artistSearchParsersMatchProviderFields() {
        val wy = repository.parseArtistSearchResponse(
            """{"code":200,"result":{"artists":[{"id":6452,"name":"周杰伦","picUrl":"https://p1.example.com/a.jpg","alias":["Jay Chou","周董"],"albumSize":46,"musicSize":591}]}}""",
            SourceType.WY
        )
        assertThat(wy).hasSize(1)
        assertThat(wy[0].id).isEqualTo("6452")
        assertThat(wy[0].name).isEqualTo("周杰伦")
        assertThat(wy[0].picUrl).isEqualTo("https://p1.example.com/a.jpg")
        assertThat(wy[0].songCount).isEqualTo(591)
        assertThat(wy[0].albumCount).isEqualTo(46)
        assertThat(wy[0].alias).isEqualTo("Jay Chou / 周董")

        val kw = repository.parseArtistSearchResponse(
            """{'BASEPICPATH':'http://img1.kuwo.cn/star/starheads/','abslist':[{'ARTISTID':'336','ARTIST':'周杰伦','PICPATH':'240/s4s56/58/a.jpg','SONGNUM':'1705','ALBUMNUM':'45','desc':'华语歌手'}]}""",
            SourceType.KW
        )
        assertThat(kw).hasSize(1)
        assertThat(kw[0].id).isEqualTo("336")
        assertThat(kw[0].picUrl).isEqualTo("https://img1.kuwo.cn/star/starheads/240/s4s56/58/a.jpg")
        assertThat(kw[0].songCount).isEqualTo(1705)
        assertThat(kw[0].albumCount).isEqualTo(45)

        val kg = repository.parseArtistSearchResponse(
            """{"status":1,"errcode":0,"data":[{"singername":"周杰伦","singerid":3520}]}""",
            SourceType.KG
        )
        assertThat(kg).hasSize(1)
        assertThat(kg[0].id).isEqualTo("3520")
        assertThat(kg[0].name).isEqualTo("周杰伦")

        val tx = repository.parseArtistSearchResponse(
            """{"code":0,"music.search.SearchCgiService":{"code":0,"data":{"body":{"singer":{"list":[{"singerID":4558,"singerMID":"0025NhlN2yWrP4","singerName":"周杰伦","singerPic":"http://y.gtimg.cn/a.jpg","songNum":1012,"albumNum":43}]}}}}}""",
            SourceType.TX
        )
        assertThat(tx).hasSize(1)
        assertThat(tx[0].id).isEqualTo("4558")
        assertThat(tx[0].picUrl).startsWith("https://")
        assertThat(tx[0].songCount).isEqualTo(1012)
        assertThat(tx[0].albumCount).isEqualTo(43)

        val mg = repository.parseArtistSearchResponse(
            """{"code":"000000","singerResultData":{"result":[{"id":"112","name":"周杰伦","songCount":"407","albumCount":"41","singerPicUrl":[{"img":"https://d.example.com/02.webp","imgSizeType":"02"},{"img":"https://d.example.com/01.webp","imgSizeType":"01"}]}]}}""",
            SourceType.MG
        )
        assertThat(mg).hasSize(1)
        assertThat(mg[0].id).isEqualTo("112")
        assertThat(mg[0].picUrl).isEqualTo("https://d.example.com/01.webp")
        assertThat(mg[0].songCount).isEqualTo(407)
        assertThat(mg[0].albumCount).isEqualTo(41)
    }

    @Test
    fun artistResultsSortBySongCountDescending() {
        val sorted = repository.parseArtistSearchResponse(
            """{"code":200,"result":{"artists":[
                {"id":1,"name":"A","musicSize":20,"albumSize":2},
                {"id":2,"name":"B","musicSize":591,"albumSize":46},
                {"id":3,"name":"C","musicSize":71,"albumSize":8}
            ]}}""",
            SourceType.WY
        )
        assertThat(sorted.map { it.name }).containsExactly("B", "C", "A").inOrder()
    }

    @Test
    fun malformedArtistSearchResponseFailsInsteadOfLookingEmpty() {
        fun assertMalformed(json: String, source: SourceType) {
            val thrown = runCatching { repository.parseArtistSearchResponse(json, source) }
            assertThat(thrown.exceptionOrNull()).isInstanceOf(IllegalStateException::class.java)
        }
        assertMalformed("<html>502 Bad Gateway</html>", SourceType.KW)
        assertMalformed("""{"code":200,"result":{}}""", SourceType.WY)
        assertMalformed("""{"status":0,"data":[]}""", SourceType.KG)
        assertMalformed("""{"code":1000,"msg":"invalid"}""", SourceType.TX)
        assertMalformed("""{"code":"100001","info":"forbidden"}""", SourceType.MG)
    }

    @Test
    fun emptyArtistSearchEnvelopeReturnsNoResults() {
        assertThat(
            repository.parseArtistSearchResponse("""{"code":200,"result":{"artists":[]}}""", SourceType.WY)
        ).isEmpty()
        assertThat(
            repository.parseArtistSearchResponse("""{"status":1,"data":[]}""", SourceType.KG)
        ).isEmpty()
        assertThat(
            repository.parseArtistSearchResponse(
                """{"code":0,"music.search.SearchCgiService":{"code":0,"data":{"body":{"singer":{"list":[]}}}}}""",
                SourceType.TX
            )
        ).isEmpty()
        assertThat(
            repository.parseArtistSearchResponse(
                """{"code":"000000","singerResultData":{"result":[]}}""",
                SourceType.MG
            )
        ).isEmpty()
    }

    @Test
    fun blankArtistSearchReturnsEmptySuccess() = runTest {
        val result = repository.searchArtistResult("  ", SourceType.WY)
        assertThat(result.isSuccess).isTrue()
        assertThat(result.getOrNull()).isEmpty()
    }
}
