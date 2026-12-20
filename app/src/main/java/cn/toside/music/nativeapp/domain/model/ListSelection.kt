package cn.toside.music.nativeapp.domain.model

/**
 * 列表多选状态（纯 Kotlin，便于 JVM 单测）。
 *
 * 歌单详情页的歌曲列表与「我的」页的收藏曲目 / 收藏歌单共用同一套语义。
 *
 * 选中标识用**列表下标**而不是 `source:id`：同一首歌在歌单里可能出现多次，
 * 按 id 记录会把用户没点的那一行一起选上。
 */
data class ListSelection(
    val isActive: Boolean = false,
    val selectedIndices: Set<Int> = emptySet()
) {
    val count: Int get() = selectedIndices.size

    fun contains(index: Int): Boolean = index in selectedIndices

    /** 长按 / 点击某行：进入多选并切换该行。 */
    fun toggle(index: Int): ListSelection = copy(
        isActive = true,
        selectedIndices = if (index in selectedIndices) selectedIndices - index else selectedIndices + index
    )

    fun selectAll(indices: Collection<Int>): ListSelection =
        copy(isActive = true, selectedIndices = indices.toSet())

    /** 全不选：清空选中但留在多选模式，用户还能继续点。 */
    fun clearAll(): ListSelection = copy(isActive = true, selectedIndices = emptySet())

    /** 全选 / 全不选互斥切换；部分选中时按「全选」补齐。 */
    fun toggleAll(indices: Collection<Int>): ListSelection =
        if (isAllSelected(indices)) clearAll() else selectAll(indices)

    fun isAllSelected(indices: Collection<Int>): Boolean =
        indices.isNotEmpty() && selectedIndices.containsAll(indices)

    fun isPartiallySelected(indices: Collection<Int>): Boolean =
        selectedIndices.isNotEmpty() && !isAllSelected(indices)

    fun exit(): ListSelection = ListSelection()

    /** 按选中下标取歌曲，保持列表顺序；越界下标忽略（选中后歌单可能刷新）。 */
    fun <T> pick(items: List<T>): List<T> =
        items.filterIndexed { index, _ -> index in selectedIndices }
}
