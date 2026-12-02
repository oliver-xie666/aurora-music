package cn.toside.music.nativeapp.data.network

import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

/**
 * 各平台 CDN 会校验来源：缺少 Referer / UA 时直链直接返回 403。
 * 播放与下载共用同一套规则，避免两处逻辑漂移。
 */
object AudioRequestHeaders {

    /** 与 LX 一致的桌面浏览器 UA，平台 CDN 按客户端分流时不会拒绝。 */
    const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/69.0.3497.100 Safari/537.36"

    fun refererFor(url: String): String? {
        val host = runCatching { java.net.URI(url).host.orEmpty().lowercase() }.getOrDefault("")
        return when {
            host.contains("qq.com") || host.contains("qqmusic") -> "https://y.qq.com/"
            host.contains("kugou") -> "https://www.kugou.com/"
            host.contains("kuwo") -> "https://www.kuwo.cn/"
            host.contains("163.com") || host.contains("126.net") -> "https://music.163.com/"
            host.contains("migu") -> "https://music.migu.cn/"
            else -> null
        }
    }

    fun apply(request: Request): Request {
        val builder = request.newBuilder()
        if (request.header("User-Agent") == null) builder.header("User-Agent", DESKTOP_UA)
        val referer = refererFor(request.url.toString())
        if (referer != null && request.header("Referer") == null) builder.header("Referer", referer)
        return builder.build()
    }

    val interceptor: Interceptor = Interceptor { chain: Interceptor.Chain ->
        val response: Response = chain.proceed(apply(chain.request()))
        response
    }
}
