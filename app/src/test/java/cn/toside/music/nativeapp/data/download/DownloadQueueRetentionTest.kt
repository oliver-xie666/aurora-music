package cn.toside.music.nativeapp.data.download

import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.DownloadStatus
import cn.toside.music.nativeapp.domain.model.DownloadTask
import cn.toside.music.nativeapp.domain.model.SongItem
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 保留策略的纯函数边界（ADR-0004）。
 *
 * 与 [DownloadRepositoryRetentionTest] 的分工：那边验证「恢复/落盘时会裁剪」，
 * 这里验证裁剪函数自身在边界输入下的行为——尤其是同一时刻完成的一批记录，
 * 淘汰结果必须可复现，否则同一份磁盘数据两次启动可能裁掉不同的歌。
 */
class DownloadQueueRetentionTest {

    private fun task(
        index: Int,
        status: DownloadStatus = DownloadStatus.COMPLETED,
        completedAt: Long = index.toLong()
    ) = DownloadTask(
        id = "task-$index",
        song = SongItem(id = "song-$index", name = "歌曲$index", singer = "歌手", source = "kg"),
        quality = AudioQuality.HIGH,
        status = status,
        contentUri = "content://media/external/audio/media/$index",
        completedAt = completedAt
    )

    /** 同刻完成时按数组顺序淘汰，结果稳定可复现。 */
    @Test
    fun tiesAreBrokenByArrayOrder() {
        val tasks = List(5) { task(it, completedAt = 100L) }

        val outcome = DownloadQueueRetention.apply(tasks, limit = 3)

        assertThat(outcome.evicted.map { it.id }).containsExactly("task-0", "task-1")
        assertThat(outcome.kept.map { it.id }).containsExactly("task-2", "task-3", "task-4").inOrder()
    }

    /** 未超限时原样返回，连列表实例都不重建，避免无谓的界面刷新。 */
    @Test
    fun queueAtOrBelowLimitIsReturnedAsIs() {
        val tasks = List(3) { task(it) }

        val outcome = DownloadQueueRetention.apply(tasks, limit = 3)

        assertThat(outcome.evicted).isEmpty()
        assertThat(outcome.kept).isSameInstanceAs(tasks)
    }

    /** 非法上限视为「不淘汰」，不能因为配置写错就把队列清空。 */
    @Test
    fun nonPositiveLimitDisablesPruning() {
        val tasks = List(5) { task(it) }

        val outcome = DownloadQueueRetention.apply(tasks, limit = 0)

        assertThat(outcome.evicted).isEmpty()
        assertThat(outcome.kept).hasSize(5)
    }

    /** 未完成任务不计入上限，也不会被选为淘汰对象。 */
    @Test
    fun onlyCompletedRecordsCountTowardLimit() {
        val tasks = List(4) { task(it, status = DownloadStatus.PAUSED) } +
            List(3) { task(100 + it) }

        val outcome = DownloadQueueRetention.apply(tasks, limit = 2)

        assertThat(outcome.evicted.map { it.id }).containsExactly("task-100")
        assertThat(outcome.kept.count { it.status != DownloadStatus.COMPLETED }).isEqualTo(4)
    }
}
