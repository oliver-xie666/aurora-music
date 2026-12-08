package cn.toside.music.nativeapp.data.repository

import cn.toside.music.nativeapp.data.cache.LruMemoryCache
import cn.toside.music.nativeapp.data.engine.SourceEngine
import cn.toside.music.nativeapp.domain.model.SourceType
import com.google.common.truth.Truth.assertThat
import io.mockk.mockk
import org.junit.Test

/** 独立测试文件，避免与其他并行改动共用 SourceRepositoryTest.kt 造成冲突。 */
class SearchArtistDecodeTest {

    private val repository = SourceRepository(
        mockk<SourceEngine>(relaxed = true),
        LruMemoryCache(maxEntries = 2)
    )

    @Test
    fun searchArtistNamesDecodeUnicodeEscapes() {
        // JSON 文本中的 \\uXXXX 解析后是字面量 \uXXXX，业务层需解码为真实字符。
        val kw = repository.parseSearchResponse(
            "{\"abslist\":[{\"DC_TARGETID\":\"1\",\"SONGNAME\":\"夜曲\"," +
                "\"ARTIST\":\"\\\\u5468\\\\u6770\\\\u4f26&amp;\\\\u674e\\\\u5b97\"," +
                "\"ALBUM\":\"十一月的萧邦\",\"DURATION\":\"263\"}]}",
            SourceType.KW
        )
        assertThat(kw).hasSize(1)
        assertThat(kw[0].singer).isEqualTo("周杰伦&李宗")

        val tx = repository.parseSearchResponse(
            "{\"code\":0,\"music.search.SearchCgiService\":{\"code\":0,\"data\":{\"body\":{\"song\":{\"list\":" +
                "[{\"id\":2,\"title\":\"晴天\",\"singer\":[{\"name\":\"\\\\u5468\\\\u6770\\\\u4f26\"}]," +
                "\"album\":{\"name\":\"叶惠美\"},\"interval\":269}]}}}}}}",
            SourceType.TX
        )
        assertThat(tx).hasSize(1)
        assertThat(tx[0].singer).isEqualTo("周杰伦")

        val kg = repository.parseSearchResponse(
            "{\"error_code\":0,\"data\":{\"lists\":[{\"Audioid\":\"3\",\"OriSongName\":\"测试\"," +
                "\"Singers\":[{\"name\":\"\\\\U0001F3B5\"}],\"AlbumName\":\"专辑\",\"Duration\":200}]}}",
            SourceType.KG
        )
        assertThat(kg).hasSize(1)
        assertThat(kg[0].singer).isEqualTo(String(Character.toChars(0x1F3B5)))

        // 非法转义序列必须原样保留，避免误伤正常文本中的反斜杠。
        val literal = repository.parseSearchResponse(
            "{\"abslist\":[{\"DC_TARGETID\":\"4\",\"SONGNAME\":\"歌\",\"ARTIST\":\"A\\\\u12ZZB\"," +
                "\"ALBUM\":\"\",\"DURATION\":\"200\"}]}",
            SourceType.KW
        )
        assertThat(literal).hasSize(1)
        assertThat(literal[0].singer).isEqualTo("A\\u12ZZB")
    }

    @Test
    fun searchArtistNamesDecodeDoubleEscapedUnicode() {
        // 酷我对 & 额外转义一次：JSON 文本中的 \\\\u0026 解析后是字面量 \\u0026，
        // 必须折叠多余反斜杠再解码，否则用户会看到残留的 \&（真机取证确认）。
        val kw = repository.parseSearchResponse(
            "{\"abslist\":[{\"DC_TARGETID\":\"1\",\"SONGNAME\":\"晴天\"," +
                "\"ARTIST\":\"\\\\u5468\\\\u6770\\\\u4f26\\\\\\\\u0026\\\\u4e94\\\\u6708\\\\u5929\"," +
                "\"ALBUM\":\"\",\"DURATION\":\"269\"}]}",
            SourceType.KW
        )
        assertThat(kw).hasSize(1)
        assertThat(kw[0].singer).isEqualTo("周杰伦&五月天")

        // 同一歌手名内多处双重转义。
        val dj = repository.parseSearchResponse(
            "{\"abslist\":[{\"DC_TARGETID\":\"2\",\"SONGNAME\":\"晴天\"," +
                "\"ARTIST\":\"DJ\\\\u6768\\\\u6d0b\\\\\\\\u0026\\\\u4f55\\\\u53cb\\\\\\\\u0026DJ\"," +
                "\"ALBUM\":\"\",\"DURATION\":\"200\"}]}",
            SourceType.KW
        )
        assertThat(dj).hasSize(1)
        assertThat(dj[0].singer).isEqualTo("DJ杨洋&何友&DJ")

        // 8 位 \UXXXXXXXX 同样支持折叠。
        val kg = repository.parseSearchResponse(
            "{\"error_code\":0,\"data\":{\"lists\":[{\"Audioid\":\"3\",\"OriSongName\":\"测试\"," +
                "\"Singers\":[{\"name\":\"A\\\\\\\\U0001F3B5B\"}],\"AlbumName\":\"\",\"Duration\":200}]}}",
            SourceType.KG
        )
        assertThat(kg).hasSize(1)
        assertThat(kg[0].singer).isEqualTo("A" + String(Character.toChars(0x1F3B5)) + "B")

        // 普通反斜杠文本（非 u/U 转义）必须原样保留。
        val literal = repository.parseSearchResponse(
            "{\"abslist\":[{\"DC_TARGETID\":\"4\",\"SONGNAME\":\"歌\",\"ARTIST\":\"A\\\\DCB\"," +
                "\"ALBUM\":\"\",\"DURATION\":\"200\"}]}",
            SourceType.KW
        )
        assertThat(literal).hasSize(1)
        assertThat(literal[0].singer).isEqualTo("A\\DCB")
    }

    @Test
    fun doubleEscapedUnicodeDecodedForWyAndMg() {
        // 搜索页无咪咕筛选按钮，真机无法覆盖，用单测补齐五平台解析路径。
        val wy = repository.parseSearchResponse(
            "{\"result\":{\"songs\":[{\"id\":\"5\",\"name\":\"晴天\"," +
                "\"artists\":[{\"name\":\"\\\\u5468\\\\u6770\\\\u4f26\\\\\\\\u0026\\\\u4e94\\\\u6708\\\\u5929\"}]," +
                "\"duration\":269000}]}}",
            SourceType.WY
        )
        assertThat(wy).hasSize(1)
        assertThat(wy[0].singer).isEqualTo("周杰伦&五月天")

        val mg = repository.parseSearchResponse(
            "{\"code\":\"000000\",\"songResultData\":{\"resultList\":[[" +
                "{\"songId\":\"6\",\"copyrightId\":\"c6\",\"name\":\"晴天\"," +
                "\"singerList\":[{\"name\":\"A\\\\\\\\u0026B\"}],\"album\":\"\",\"duration\":200}]]}}",
            SourceType.MG
        )
        assertThat(mg).hasSize(1)
        assertThat(mg[0].singer).isEqualTo("A&B")
    }
}
