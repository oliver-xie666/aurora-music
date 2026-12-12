package cn.toside.music.nativeapp.data.download

import cn.toside.music.nativeapp.domain.model.DownloadTask

/**
 * 下载队列的保留策略（ADR-0004）。
 *
 * 队列同时承担三个角色：待办队列、已下载文件索引（`contentUri`）、重复下载的去重标记。
 * 因此这里只做一件事：**把过量的已完成记录挑出来**，其它一律不碰。
 *
 * 三条硬边界：
 * - 只淘汰 `COMPLETED`。等待/下载中/暂停/失败代表用户已下达的请求，一条都不能少。
 * - 淘汰顺序按 `completedAt` 升序（最久远的先走），同刻完成的按原数组顺序，保证结果可复现。
 * - **纯函数**：不删文件、不写盘、不改入参。淘汰掉的记录通过 [Outcome.evicted] 交回调用方，
 *   由调用方决定是否记日志。删除媒体文件是用户主动操作（删单条 / 清空已完成）才有的行为。
 */
internal object DownloadQueueRetention {

    /** 已完成记录的上限（ADR-0004）。约 1.1 MB，与当前整表体积相当。 */
    const val COMPLETED_LIMIT = 1000

    data class Outcome(
        /** 保留的队列，保持原有顺序。 */
        val kept: List<DownloadTask>,
        /** 被淘汰的记录；仅用于记录日志，**不得**据此删除文件。 */
        val evicted: List<DownloadTask>
    )

    fun apply(tasks: List<DownloadTask>, limit: Int = COMPLETED_LIMIT): Outcome {
        if (limit <= 0) return Outcome(tasks, emptyList())
        val finished = tasks.count { it.status.isFinished }
        if (finished <= limit) return Outcome(tasks, emptyList())

        val overflow = finished - limit
        // 稳定排序：completedAt 相同时按数组位置，避免同一份数据两次淘汰结果不同。
        val evictedIds = tasks.withIndex()
            .filter { it.value.status.isFinished }
            .sortedWith(compareBy({ it.value.completedAt }, { it.index }))
            .take(overflow)
            .mapTo(HashSet()) { it.value.id }

        return Outcome(
            kept = tasks.filterNot { it.id in evictedIds },
            evicted = tasks.filter { it.id in evictedIds }
        )
    }
}
