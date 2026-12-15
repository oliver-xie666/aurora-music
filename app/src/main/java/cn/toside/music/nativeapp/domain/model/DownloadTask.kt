package cn.toside.music.nativeapp.domain.model

/**
 * 下载任务状态机。
 *
 * WAITING（排队）→ RUNNING（下载中）→ COMPLETED（已完成）
 *                        ↘ PAUSED（已暂停，保留临时文件可续传）
 *                        ↘ FAILED（失败，可重试）
 */
enum class DownloadStatus(val label: String) {
    WAITING("等待中"),
    RUNNING("下载中"),
    PAUSED("已暂停"),
    COMPLETED("已完成"),
    FAILED("失败");

    val isFinished: Boolean
        get() = this == COMPLETED

    val isActive: Boolean
        get() = this == RUNNING || this == WAITING
}

/**
 * 一条下载记录。进度字段只在运行期变化，状态与文件信息需要持久化。
 */
data class DownloadTask(
    val id: String,
    val song: SongItem,
    val quality: AudioQuality,
    val status: DownloadStatus = DownloadStatus.WAITING,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val fileName: String = "",
    val contentUri: String = "",
    val tempPath: String = "",
    val error: String? = null,
    val createdAt: Long = 0L,
    val completedAt: Long = 0L,
    /** 任务专属落盘目录；空串表示沿用设置里的全局目录。 */
    val folder: String = ""
) {
    val progressRatio: Float
        get() = when {
            status == DownloadStatus.COMPLETED -> 1f
            totalBytes > 0L -> (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }

    val songKey: String
        get() = "${song.source}:${song.id}"

    /** 已下载但尚未拿到 content-length 时，用体积文案兜底。 */
    val sizeLabel: String
        get() = if (totalBytes > 0L) DownloadText.formatBytes(totalBytes) else DownloadText.formatBytes(downloadedBytes)
}

/**
 * 下载相关的纯展示逻辑，独立于 Android 以便单元测试。
 */
object DownloadText {
    private const val KB = 1024.0
    private const val MB = KB * 1024
    private const val GB = MB * 1024

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        return when {
            bytes >= GB -> String.format("%.2f GB", bytes / GB)
            bytes >= MB -> String.format("%.1f MB", bytes / MB)
            bytes >= KB -> String.format("%.0f KB", bytes / KB)
            else -> "$bytes B"
        }
    }

    fun formatSpeed(bytesPerSecond: Long): String =
        if (bytesPerSecond <= 0L) "" else "${formatBytes(bytesPerSecond)}/s"

    /**
     * 下载列表里的副标题：运行中显示进度与速度，完成后显示体积与音质。
     */
    fun subtitle(task: DownloadTask): String = when (task.status) {
        DownloadStatus.RUNNING -> buildString {
            append("${(task.progressRatio * 100).toInt()}%")
            if (task.totalBytes > 0L) append(" · ${formatBytes(task.downloadedBytes)} / ${formatBytes(task.totalBytes)}")
            val speed = formatSpeed(task.speedBytesPerSec)
            if (speed.isNotEmpty()) append(" · $speed")
        }
        DownloadStatus.WAITING -> "等待下载"
        DownloadStatus.PAUSED -> buildString {
            append("已暂停")
            if (task.downloadedBytes > 0L) append(" · ${formatBytes(task.downloadedBytes)} / ${formatBytes(task.totalBytes)}")
        }
        // 音质是入队时的选择，列表不再重复，只留体积这类完成态才关心的事实。
        DownloadStatus.COMPLETED -> task.sizeLabel
        DownloadStatus.FAILED -> task.error?.takeIf(String::isNotBlank) ?: "下载失败"
    }
}
