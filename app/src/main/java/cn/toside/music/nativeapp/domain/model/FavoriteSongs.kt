package cn.toside.music.nativeapp.domain.model

/**
 * 收藏曲目列表的批量操作（纯 Kotlin，便于 JVM 单测）。
 *
 * 与 [FavoritePlaylist] 一样，只做「给定当前列表 + 目标集合，返回新列表」的纯函数，
 * 持久化与状态广播留给 `SettingsRepository`。
 *
 * @author AI-Generated
 */
object FavoriteSongs {

    /** 唯一键：跨平台同 ID 的两首歌是两条记录。[SongItem.source] 是平台标识字符串（如 `kw`）。 */
    fun keyOf(song: SongItem): String = "${song.source}:${song.id}"

    /**
     * 批量取消收藏：移除 [targets] 覆盖的全部曲目，保持剩余项原有顺序。
     *
     * 按 `source + id` 匹配而不是整对象相等：列表里的条目可能带着 `isLiked`、`meta`
     * 等运行时字段，与调用方手上的副本并不完全一致。
     */
    fun removeAll(existing: List<SongItem>, targets: Collection<SongItem>): List<SongItem> {
        if (targets.isEmpty()) return existing
        val doomed = targets.mapTo(mutableSetOf()) { keyOf(it) }
        return existing.filterNot { keyOf(it) in doomed }
    }
}
