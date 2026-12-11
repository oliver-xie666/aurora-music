package cn.toside.music.nativeapp.domain.download

import cn.toside.music.nativeapp.domain.model.DownloadStatus
import cn.toside.music.nativeapp.domain.model.DownloadTask

/**
 * 批量操作的作用范围判定。
 *
 * 抽成纯函数而不是散在界面里：批量「下载」到底该动哪些任务，属于业务规则，
 * 和按钮画在哪儿无关；写在这里才能在 JVM 单测里穷举五种状态。
 */
object DownloadBatchPolicy {

    /**
     * 批量「下载」只对暂停和失败的任务有意义。
     *
     * 已完成的任务再点没有意义；正在下载与排队中的任务已经在队列里，
     * 重复入队只会让它们重新排队、丢掉已下好的分片。
     */
    fun startable(tasks: List<DownloadTask>): List<DownloadTask> =
        tasks.filter { it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED }

    /**
     * 批量「删除」对全部选中项生效。
     *
     * 已完成的会连文件一起删掉，所以调用方必须先弹确认，这里不替界面做取舍。
     */
    fun removable(tasks: List<DownloadTask>): List<DownloadTask> = tasks
}
