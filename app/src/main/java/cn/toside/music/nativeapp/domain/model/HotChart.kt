package cn.toside.music.nativeapp.domain.model

/**
 * 搜索页空关键词时展示的热门榜单（docs/features/19-search-hot-charts.md）。
 *
 * [id] 是平台榜单标识：网易 / QQ / 酷我 / 酷狗为平台榜单 ID；
 * 咪咕暂无已核实的榜单接口，使用 `search:<关键词>` 走站内搜索兜底。
 */
data class HotChart(
    val id: String,
    val title: String,
    val subtitle: String,
    val source: SourceType
)

/** 各平台热门榜单目录：顺序即界面展示顺序。 */
object HotChartCatalog {
    fun forSource(source: SourceType): List<HotChart> = when (source) {
        SourceType.WY -> listOf(
            HotChart("3778678", "热歌榜", "最多人听", source),
            HotChart("3779629", "新歌榜", "本周新歌", source),
            HotChart("19723756", "飙升榜", "热度飙升", source)
        )
        SourceType.TX -> listOf(
            HotChart("26", "热歌榜", "最多人听", source),
            HotChart("27", "新歌榜", "本周新歌", source),
            HotChart("62", "飙升榜", "热度飙升", source)
        )
        SourceType.KG -> listOf(
            HotChart("8888", "TOP500", "最多人听", source),
            HotChart("6666", "飙升榜", "热度飙升", source),
            HotChart("31308", "内地榜", "华语热门", source)
        )
        SourceType.KW -> listOf(
            HotChart("93", "热歌榜", "最多人听", source),
            HotChart("17", "新歌榜", "本周新歌", source),
            HotChart("16", "飙升榜", "热度飙升", source)
        )
        SourceType.MG -> listOf(
            HotChart("search:热歌", "热歌榜", "最多人听", source),
            HotChart("search:新歌", "新歌榜", "本周新歌", source),
            HotChart("search:飙升", "飙升榜", "热度飙升", source)
        )
        SourceType.CUSTOM -> emptyList()
    }
}
