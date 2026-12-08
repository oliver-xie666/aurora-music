package cn.toside.music.nativeapp.domain.media

/**
 * 封面地址升清：平台列表接口给的多是 120px 缩略图，直接铺满 310dp 的唱片会糊成色块。
 *
 * 各平台改尺寸的方式完全不同，所以收敛成一个纯函数，让「该请求多大」与「怎么请求」两件事
 * 与网络层解耦，也便于在 JVM 单测里穷举：
 * - 酷我：尺寸是路径里独立的一段数字（`/albumcover/120/...`）；
 * - 网易云：靠 query 参数 `?param=200y200`；
 * - QQ 音乐：文件名里带 `T002R300x300M000`；
 * - 音源脚本：约定俗成的 `{size}` 占位符。
 *
 * 认不出的域名原样返回——宁可拿小图，也不编造一个可能不存在的地址。
 */
object CoverUrlScaler {

    /** 平台普遍支持的尺寸档位，向上吸附，避免请求平台没有的尺寸。 */
    private val TIERS = listOf(120, 300, 500, 800)

    /**
     * 各平台实际能稳定供应的最大档位。
     *
     * 酷我只稳定给到 500：请求 `/albumcover/800/` 会 404，加载层回退原地址后反而拿到 120 的糊图，
     * 所以在这里就削平，不要指望下游兜底。QQ 的 `T002R800x800M000` 是官方存在的尺寸。
     */
    private const val KUWO_MAX_TIER = 500
    private const val QQ_MAX_TIER = 800

    private val KUWO_SIZE_SEGMENT = Regex("(albumcover/)(\\d+)(/)")
    private val QQ_SIZE_TOKEN = Regex("T002R(\\d+)x(\\d+)M000")

    fun tierFor(size: Int): Int = TIERS.firstOrNull { it >= size } ?: TIERS.last()

    fun scale(url: String?, size: Int): String? {
        val candidate = url?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val tier = tierFor(size)
        val expanded = candidate.replace("{size}", tier.toString())
        val host = hostOf(expanded)
        return when {
            host.contains("kuwo") -> scaleKuwo(expanded, minOf(tier, KUWO_MAX_TIER))
            host.contains("126.net") || host.contains("163.com") -> scaleNetease(expanded, tier)
            host.contains("qq.com") -> scaleQq(expanded, minOf(tier, QQ_MAX_TIER))
            else -> expanded
        }
    }

    private fun scaleKuwo(url: String, tier: Int): String =
        KUWO_SIZE_SEGMENT.replace(url) { match ->
            // 已经是目标档位就别改写，保证同一个地址反复升清结果稳定。
            if (match.groupValues[2] == tier.toString()) {
                match.value
            } else {
                "${match.groupValues[1]}$tier${match.groupValues[3]}"
            }
        }

    /** 改写而非追加 `param`：重复追加会得到 `?param=200y200&param=800y800`，取哪个由 CDN 决定。 */
    private fun scaleNetease(url: String, tier: Int): String {
        val base = url.substringBefore("?")
        val kept = url.substringAfter("?", "")
            .split("&")
            .filter { it.isNotBlank() && !it.startsWith("param=") }
        val query = (kept + "param=${tier}y$tier").joinToString("&")
        return "$base?$query"
    }

    private fun scaleQq(url: String, tier: Int): String =
        QQ_SIZE_TOKEN.replace(url) { match ->
            if (match.groupValues[1] == tier.toString()) {
                match.value
            } else {
                "T002R${tier}x${tier}M000"
            }
        }

    private fun hostOf(url: String): String =
        runCatching { java.net.URI(url).host.orEmpty().lowercase() }.getOrDefault("")
}
