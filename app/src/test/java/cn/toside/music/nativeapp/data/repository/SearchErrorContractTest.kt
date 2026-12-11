package cn.toside.music.nativeapp.data.repository

import cn.toside.music.nativeapp.data.cache.LruMemoryCache
import cn.toside.music.nativeapp.data.engine.SourceEngine
import cn.toside.music.nativeapp.domain.model.SourceType
import com.google.common.truth.Truth.assertThat
import io.mockk.mockk
import org.junit.Test

/**
 * 单曲搜索的解析契约（Issue #IL1Z89）：与歌单搜索一致，
 * 非法 JSON / 缺容器 / 平台错误码抛 [IllegalStateException]，
 * 只有「结构正确且确实无结果」才返回空列表。
 */
class SearchErrorContractTest {

    private val repository = SourceRepository(
        mockk<SourceEngine>(relaxed = true),
        LruMemoryCache(maxEntries = 2)
    )

    private fun assertMalformed(json: String, source: SourceType) {
        val thrown = runCatching { repository.parseSearchResponse(json, source) }
        assertThat(thrown.exceptionOrNull()).isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun kuwoShapedParseIsNotTreatedAsEmptyResult() {
        // 酷我风控页/改版：不是 abslist 结构，不能被当成「没有搜到」。
        assertMalformed("""{"code":200,"msg":"request blocked","data":[]}""", SourceType.KW)
    }

    @Test
    fun kugouErrorCodeThrows() {
        assertMalformed("""{"error_code":20010,"errmsg":"risk control"}""", SourceType.KG)
    }

    @Test
    fun qqErrorCodeThrows() {
        assertMalformed("""{"code":1000,"msg":"invalid referer"}""", SourceType.TX)
    }

    @Test
    fun miguErrorCodeThrows() {
        assertMalformed("""{"code":"100001","info":"forbidden"}""", SourceType.MG)
    }

    @Test
    fun neteaseMissingSongsContainerThrows() {
        assertMalformed("""{"code":200,"result":{}}""", SourceType.WY)
    }

    @Test
    fun invalidJsonThrows() {
        assertMalformed("<html>502 Bad Gateway</html>", SourceType.KW)
    }

    @Test
    fun validButEmptyResponseStillReturnsEmptyList() {
        // 结构正确、平台确实没有命中：必须仍是空列表，不能抛异常。
        assertThat(
            repository.parseSearchResponse("""{"error_code":0,"data":{"lists":[]}}""", SourceType.KG)
        ).isEmpty()
        assertThat(
            repository.parseSearchResponse(
                """{"code":0,"music.search.SearchCgiService":{"code":0,"data":{"body":{"song":{"list":[]}}}}}""",
                SourceType.TX
            )
        ).isEmpty()
        assertThat(
            repository.parseSearchResponse("""{"code":"000000","songResultData":{"resultList":[]}}""", SourceType.MG)
        ).isEmpty()
        assertThat(
            repository.parseSearchResponse("""{"code":200,"result":{"songs":[]}}""", SourceType.WY)
        ).isEmpty()
    }
}
