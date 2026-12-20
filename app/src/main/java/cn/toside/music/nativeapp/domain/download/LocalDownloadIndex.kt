package cn.toside.music.nativeapp.domain.download

import cn.toside.music.nativeapp.domain.model.DownloadStatus
import cn.toside.music.nativeapp.domain.model.DownloadTask
import cn.toside.music.nativeapp.domain.model.SongItem

/**
 * 本地已下载且文件仍可读的曲目索引。
 *
 * UI 用它给收藏曲目 / 收藏歌单打「已下载」标记，批量入队也用它跳过这些曲目，
 * 两处必须共用同一份判定，不能各算各的。
 *
 * 纯 Kotlin：文件是否可读由调用方以 [of] 的 available 谓词注入，便于 JVM 单测。
 */
data class LocalDownloadIndex(
    val songKeys: Set<String> = emptySet(),
    /** 目录（相对根目录）→ 该目录下仍可读的已完成任务数。 */
    val folderCounts: Map<String, Int> = emptyMap()
) {
    fun isDownloaded(song: SongItem): Boolean = "${song.source}:${song.id}" in songKeys

    fun withoutDownloaded(songs: List<SongItem>): List<SongItem> = songs.filterNot(::isDownloaded)

    /** 列表里已下载可读的曲目数，用于歌单详情展示「已下载 K 首」。 */
    fun downloadedCount(songs: List<SongItem>): Int = songs.count(::isDownloaded)

    fun countForFolder(folder: String): Int = folderCounts[folder] ?: 0

    companion object {
        fun of(
            tasks: List<DownloadTask>,
            available: (DownloadTask) -> Boolean = { true }
        ): LocalDownloadIndex {
            val keys = mutableSetOf<String>()
            val counts = mutableMapOf<String, Int>()
            tasks.forEach { task ->
                // 文件被用户在文件管理器里删掉时，记录还在但本地副本已不存在，
                // 这时不该再打勾、也不该拦住重新下载。
                if (task.status != DownloadStatus.COMPLETED || !available(task)) return@forEach
                keys += task.songKey
                if (task.folder.isNotBlank()) {
                    counts[task.folder] = (counts[task.folder] ?: 0) + 1
                }
            }
            return LocalDownloadIndex(keys, counts)
        }
    }
}
