package cn.toside.music.nativeapp.data.repository

import org.json.JSONObject

/**
 * 非官方搜索接口所需的固定凭据与设备指纹。
 *
 * QQ 音乐与咪咕的搜索接口都不是公开 API：请求里必须带客户端写死的匿名设备标识，
 * 咪咕还要用「关键词 + 固定盐 + deviceId + 毫秒时间戳」拼串算 md5 签名。
 * 这些值原先在歌曲搜索与歌单搜索里各抄了一份，改一处漏一处就会有一半搜索静默失效，
 * 因此统一收敛到这里；失效时的表现是接口返回错误码或空包，由解析层抛成
 * 「歌单搜索解析失败（平台）：…」，不再伪装成「没有结果」。
 *
 * 取值来源：LX Music Mobile 的移动端请求实现（2026-12 验收时对齐）。
 */
internal object UnofficialSearchAuth {

    /** QQ 音乐桌面端搜索：guid / wid 是客户端内置的匿名设备标识，与登录态无关。 */
    private const val QQ_GUID = "1F70E520B2EAA7D25E11760783C53CA9"
    private const val QQ_WID = "7223299733393904640"

    /** QQ 音乐搜索请求的 User-Agent，版本号需与 cgi 参数保持同一档。 */
    const val QQ_USER_AGENT = "QQMusic 14090508(android 12)"

    /** 咪咕音乐 APP 侧固定 deviceId 与渠道号。 */
    const val MG_DEVICE_ID = "963B7AA0D21511ED807EE5846EC87D20"
    const val MG_CHANNEL = "0146921"

    /** 咪咕签名盐：拼串顺序为 关键词 + HEAD + TAIL + deviceId + 时间戳。 */
    const val MG_SIGN_SALT_HEAD = "6cdc72a439cef99a3418d2a78aa28c73"
    const val MG_SIGN_SALT_TAIL = "yyapp2d16148780a1dcc7408e06336b98cfd50"

    const val MG_UI_VERSION = "A_music_3.6.1"

    /** 咪咕接口只认移动端 UA，桌面 UA 会被判成非法客户端。 */
    const val MG_USER_AGENT =
        "Mozilla/5.0 (Linux; U; Android 11.0.0; zh-cn; MI 11 Build/OPR1.170623.032) " +
            "AppleWebKit/534.30 Mobile Safari/534.30"

    /**
     * QQ 音乐搜索的公共参数块。
     *
     * 两个搜索入口（单曲 / 歌单）只有 `search_type` 与分页参数不同，
     * comm 段完全一致，因此单独构造，避免两处各改一半导致签名与参数不同步。
     */
    fun qqComm(): JSONObject = JSONObject().apply {
        put("_channelid", "0")
        put("_os_version", "6.2.9200-2")
        put("ct", "19")
        put("cv", "2151")
        put("guid", QQ_GUID)
        put("patch", "118")
        put("psrf_access_token_expiresAt", 0)
        put("psrf_qqaccess_token", "")
        put("psrf_qqopenid", "")
        put("psrf_qqunionid", "")
        put("tmeAppID", "qqmusic")
        put("tmeLoginType", 0)
        put("uin", "0")
        put("wid", QQ_WID)
    }
}
