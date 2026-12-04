package cn.toside.music.nativeapp.domain.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 歌单详情页多选状态的纯逻辑用例。
 *
 * 断言的是用户可观察的行为：长按进入多选、点谁选谁、全选/全不选、退出后清空。
 */
class SongSelectionTest {

    private val allIndices = listOf(0, 1, 2, 3)

    @Test
    fun testInitialStateIsInactiveAndEmpty() {
        val selection = SongSelection()

        assertThat(selection.isActive).isFalse()
        assertThat(selection.count).isEqualTo(0)
        assertThat(selection.contains(0)).isFalse()
    }

    @Test
    fun testLongPressStartsSelectionAndSelectsRow() {
        val selection = SongSelection().toggle(2)

        assertThat(selection.isActive).isTrue()
        assertThat(selection.contains(2)).isTrue()
        assertThat(selection.count).isEqualTo(1)
    }

    @Test
    fun testToggleDeselectsOnlyTheTappedRow() {
        val selection = SongSelection().toggle(1).toggle(3).toggle(1)

        assertThat(selection.isActive).isTrue()
        assertThat(selection.contains(1)).isFalse()
        assertThat(selection.contains(3)).isTrue()
        assertThat(selection.count).isEqualTo(1)
    }

    @Test
    fun testSelectAllThenClearAllStaysInSelectionMode() {
        val selected = SongSelection().selectAll(allIndices)
        assertThat(selected.isActive).isTrue()
        assertThat(selected.isAllSelected(allIndices)).isTrue()
        assertThat(selected.count).isEqualTo(4)

        val cleared = selected.clearAll()
        assertThat(cleared.isActive).isTrue()
        assertThat(cleared.count).isEqualTo(0)
        assertThat(cleared.isAllSelected(allIndices)).isFalse()
    }

    @Test
    fun testToggleAllAlternatesBetweenAllAndNone() {
        val all = SongSelection().toggleAll(allIndices)
        assertThat(all.isAllSelected(allIndices)).isTrue()

        val none = all.toggleAll(allIndices)
        assertThat(none.count).isEqualTo(0)
        assertThat(none.isActive).isTrue()

        val partial = none.toggle(0)
        assertThat(partial.isPartiallySelected(allIndices)).isTrue()

        // 部分选中时点「全选」直接补齐，而不是清空。
        assertThat(partial.toggleAll(allIndices).isAllSelected(allIndices)).isTrue()
    }

    @Test
    fun testEmptyListIsNeverAllSelected() {
        assertThat(SongSelection().selectAll(emptyList()).isAllSelected(emptyList())).isFalse()
        assertThat(SongSelection().isPartiallySelected(emptyList())).isFalse()
    }

    @Test
    fun testExitClearsEverything() {
        val selection = SongSelection().selectAll(allIndices).exit()

        assertThat(selection.isActive).isFalse()
        assertThat(selection.count).isEqualTo(0)
    }

    @Test
    fun testPickReturnsOnlySelectedRowsInListOrder() {
        val songs = listOf("a", "b", "c", "d")
        val selection = SongSelection().toggle(3).toggle(1)

        assertThat(selection.pick(songs)).containsExactly("b", "d").inOrder()
        assertThat(SongSelection().pick(songs)).isEmpty()

        // 下标越界不应崩溃：歌单可能在选中后刷新。
        assertThat(SongSelection(selectedIndices = setOf(99)).pick(songs)).isEmpty()
    }
}
