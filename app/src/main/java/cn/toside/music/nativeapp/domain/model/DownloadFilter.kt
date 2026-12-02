package cn.toside.music.nativeapp.domain.model

/** 下载管理页的筛选维度。 */
enum class DownloadFilter(val label: String) {
    ALL("全部"),
    ACTIVE("下载中"),
    COMPLETED("已完成"),
    FAILED("失败");

    fun matches(task: DownloadTask): Boolean = when (this) {
        ALL -> true
        ACTIVE -> task.status == DownloadStatus.RUNNING || task.status == DownloadStatus.WAITING ||
            task.status == DownloadStatus.PAUSED
        COMPLETED -> task.status == DownloadStatus.COMPLETED
        FAILED -> task.status == DownloadStatus.FAILED
    }
}
