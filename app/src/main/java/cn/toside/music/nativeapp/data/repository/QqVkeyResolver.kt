package cn.toside.music.nativeapp.data.repository

import org.json.JSONObject

/**
 * QQ 音乐官方 vkey 取链的请求构造与响应解析（Issue #IL31K2）。
 *
 * 音源脚本里的 QQ 后端（vkeys / ChKSz / 星海）依赖第三方服务，会限流或失效；
 * 官方 `vkey.GetVkeyServer` 对非付费曲目仍可返回可播直链，作为脚本失败后的原生兜底。
 *
 * 这里只放纯函数：网络请求由 [SourceRepository] 负责，便于在 JVM 单测里锁住契约。
 * 付费 / 无版权曲目返回空 URL + 原因，绝不伪装成可播，也不继续无意义地重试。
 */
internal object QqVkeyResolver {

    /** QQ 客户端内置的匿名 device id；不需要登录态。 */
    private const val ANONYMOUS_GUID = "10000"

    /** 构造 `musicu.fcg` 的请求体。`data=` 的 URL 编码由调用方完成。 */
    fun buildRequestJson(songmid: String): String = JSONObject().apply {
        put(
            "musicu",
            JSONObject().apply {
                put("module", "vkey.GetVkeyServer")
                put("method", "CgiGetVkey")
                put(
                    "param",
                    JSONObject().apply {
                        put("guid", ANONYMOUS_GUID)
                        put("songmid", org.json.JSONArray().put(songmid))
                        put("songtype", org.json.JSONArray().put(0))
                        put("uin", "0")
                        put("loginflag", 1)
                        put("platform", "20")
                    }
                )
            }
        )
    }.toString()

    /**
     * 解析 vkey 响应。只有 `sip` 非空且 `purl` 非空才拼出可播 URL；
     * 其它情况（result=104003 付费 / 空包 / 非法 JSON）返回原因，不抛异常。
     */
    fun parseResponse(json: String): QqVkeyResult = runCatching {
        val root = JSONObject(json)
        if (root.optInt("code", -1) != 0) {
            return@runCatching QqVkeyResult(null, "QQ vkey 接口返回 code=${root.optInt("code")}")
        }
        val data = root.optJSONObject("musicu")?.optJSONObject("data")
            ?: return@runCatching QqVkeyResult(null, "QQ vkey 响应缺少 musicu.data")
        val code = data.optInt("retcode", -1)
        if (code != 0) {
            return@runCatching QqVkeyResult(null, "QQ vkey retcode=$code")
        }
        val purl = data.optJSONArray("midurlinfo")?.optJSONObject(0)?.optString("purl").orEmpty()
        if (purl.isBlank()) {
            val result = data.optJSONArray("midurlinfo")?.optJSONObject(0)?.optInt("result", 0)
            val hint = if (result == 104003) "版权受限或需付费" else "未返回播放地址"
            return@runCatching QqVkeyResult(null, "QQ vkey $hint（result=$result）")
        }
        val sip = (0 until (data.optJSONArray("sip")?.length() ?: 0))
            .mapNotNull { data.optJSONArray("sip")?.optString(it)?.takeIf(String::isNotBlank) }
            .firstOrNull()
            ?: return@runCatching QqVkeyResult(null, "QQ vkey 未返回可用 CDN")
        QqVkeyResult(sip + purl, null)
    }.getOrDefault(QqVkeyResult(null, "QQ vkey 响应解析失败"))
}

data class QqVkeyResult(val url: String?, val reason: String?)
