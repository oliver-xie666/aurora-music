package cn.toside.music.nativeapp.data.repository

import com.google.common.truth.Truth.assertThat
import org.json.JSONObject
import org.junit.Test

/**
 * QQ 音乐官方 vkey 取链的纯解析契约（Issue #IL31K2）。
 *
 * 音源脚本依赖的第三方后端会限流 / 失效；官方 vkey 接口对非付费曲目仍可用，
 * 这里锁住「请求参数」与「响应 → 可播 URL」两段的解析规则。
 */
class QqVkeyResolverTest {

    private val freeSongResponse = """
        {"code":0,"musicu":{"code":0,"data":{"retcode":0,
          "sip":["http://aqqmusic.tc.qq.com/","http://sjy6.stream.qqmusic.qq.com/"],
          "midurlinfo":[{"songmid":"001dZQEk1GKV6U","purl":"C400.m4a?guid=10000&vkey=ABC","result":0,"vkey":"ABC"}]}}}
    """.trimIndent()

    @Test
    fun requestUsesAnonymousGuidAndVkeyModule() {
        val request = JSONObject(QqVkeyResolver.buildRequestJson("001dZQEk1GKV6U"))
        val param = request.getJSONObject("musicu").getJSONObject("param")

        assertThat(request.getJSONObject("musicu").getString("module")).isEqualTo("vkey.GetVkeyServer")
        assertThat(request.getJSONObject("musicu").getString("method")).isEqualTo("CgiGetVkey")
        assertThat(param.getString("guid")).isEqualTo("10000")
        assertThat(param.getJSONArray("songmid").getString(0)).isEqualTo("001dZQEk1GKV6U")
    }

    @Test
    fun freeSongYieldsPlayableUrlFromFirstSip() {
        val result = QqVkeyResolver.parseResponse(freeSongResponse)

        assertThat(result.url).isEqualTo("http://aqqmusic.tc.qq.com/C400.m4a?guid=10000&vkey=ABC")
        assertThat(result.reason).isNull()
    }

    @Test
    fun vipSongIsNotMasqueradedAsPlayable() {
        val vip = freeSongResponse.replace("\"result\":0", "\"result\":104003").replace("\"purl\":\"C400.m4a?guid=10000&vkey=ABC\"", "\"purl\":\"\"")
        val result = QqVkeyResolver.parseResponse(vip)

        assertThat(result.url).isNull()
        assertThat(result.reason).isNotEmpty()
    }

    @Test
    fun missingSipOrPurlDoesNotFabricateUrl() {
        val noSip = freeSongResponse.replace("\"sip\":[\"http://aqqmusic.tc.qq.com/\",\"http://sjy6.stream.qqmusic.qq.com/\"]", "\"sip\":[]")
        val noPurl = freeSongResponse.replace("\"purl\":\"C400.m4a?guid=10000&vkey=ABC\"", "\"purl\":\"\"")

        assertThat(QqVkeyResolver.parseResponse(noSip).url).isNull()
        assertThat(QqVkeyResolver.parseResponse(noPurl).url).isNull()
    }

    @Test
    fun malformedJsonDegradesToReasonInsteadOfThrowing() {
        val result = QqVkeyResolver.parseResponse("not json")

        assertThat(result.url).isNull()
        assertThat(result.reason).isNotEmpty()
    }
}
