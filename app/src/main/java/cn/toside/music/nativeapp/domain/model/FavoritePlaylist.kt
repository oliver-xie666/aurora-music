package cn.toside.music.nativeapp.domain.model

/**
 * 收藏的歌单本体（不是歌单里的歌）。
 *
 * 只保存「能重新打开这张歌单」所需的元信息：平台 + 平台歌单 ID 定位，标题/封面/曲目数用于离线展示。
 * 曲目列表不落盘——歌单内容会变，重新打开时由平台详情接口拉最新一份。
 *
 * @author AI-Generated
 */
data class FavoritePlaylist(
    /** 平台侧歌单 ID，与 [source] 一起构成唯一标识。 */
    val id: String,
    val title: String,
    val source: SourceType,
    val coverUrl: String = "",
    val description: String = "",
    val playCount: Long = 0L,
    /** 收藏时的曲目数，仅用于卡片展示；不随平台变化实时刷新。 */
    val songCount: Int = 0,
    /** 收藏时间戳，用于排序与排查，不参与业务判断。 */
    val savedAtMillis: Long = 0L
) {
    /** 唯一键：跨平台同 ID 的两张歌单是两条记录。 */
    val key: String get() = "${source.id}:$id"

    companion object {
        /**
         * 收藏 / 取消收藏。已存在则移除，不存在则插到最前（最近收藏在前）。
         * 返回新列表，不修改入参，便于在 StateFlow 上做纯函数式更新。
         */
        fun toggle(existing: List<FavoritePlaylist>, target: FavoritePlaylist): List<FavoritePlaylist> {
            val remaining = existing.filterNot { it.key == target.key }
            return if (remaining.size != existing.size) remaining else listOf(target) + existing
        }

        /** 判断某张歌单是否已收藏；[existing] 一般直接来自 StateFlow 当前值。 */
        fun contains(existing: List<FavoritePlaylist>, source: SourceType, id: String): Boolean =
            existing.any { it.source == source && it.id == id }

        /**
         * 批量取消收藏：从 [existing] 中移除 [targets] 覆盖的全部歌单，保持剩余项原有顺序。
         *
         * 按 `key`（平台 + 平台歌单 ID）匹配而不是整对象相等：批量操作时手上的副本可能
         * 缺 `songCount`、`savedAtMillis` 之类的展示字段，用 data class 相等会一条都删不掉。
         */
        fun removeAll(
            existing: List<FavoritePlaylist>,
            targets: Collection<FavoritePlaylist>
        ): List<FavoritePlaylist> {
            if (targets.isEmpty()) return existing
            val doomed = targets.mapTo(mutableSetOf()) { it.key }
            return existing.filterNot { it.key in doomed }
        }
    }
}
