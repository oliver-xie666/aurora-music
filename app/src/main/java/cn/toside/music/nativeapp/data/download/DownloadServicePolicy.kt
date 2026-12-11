package cn.toside.music.nativeapp.data.download

/**
 * 下载前台服务的启动闸门。
 *
 * 队列每发生一次变化（下载进度也算）都会走到这里。若不加判断地对每次变化都下发
 * `startForegroundService()`，一次下载就会产生成百上千次跨进程调用，且服务被停掉后
 * 重建时会多开一个前台服务启动窗口——正是
 * `ForegroundServiceDidNotStartInTimeException` 容易冒出来的地方。
 *
 * 规则：只有「确实有活跃任务」且「服务当前没在跑」时才需要下发启动请求。
 */
internal object DownloadServicePolicy {

    fun needsStart(hasActiveTasks: Boolean, serviceRunning: Boolean): Boolean =
        hasActiveTasks && !serviceRunning
}
