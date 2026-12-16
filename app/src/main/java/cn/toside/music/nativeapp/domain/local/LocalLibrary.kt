package cn.toside.music.nativeapp.domain.local

import cn.toside.music.nativeapp.domain.model.DownloadStatus
import cn.toside.music.nativeapp.domain.model.DownloadTask

/**
 * 本地歌单：一组落在同一个专属目录里的已完成下载任务（Issue #IL33LT）。
 *
 * [folder] 是相对下载根目录的子目录路径（与 [DownloadTask.folder] 一致），
 * [name] 取目录最后一段，即下载时按歌单名清洗出来的名字。
 */
data class LocalPlaylist(
    val folder: String,
    val name: String,
    val songs: List<DownloadTask>,
    val latestCompletedAt: Long
) {
    val songCount: Int get() = songs.size

    /** 封面取歌单里第一首有封面的曲目；本地播放时仍从该曲目原有的在线封面地址加载。 */
    val coverUrl: String? get() = songs.firstOrNull { !it.song.picUrl.isNullOrBlank() }?.song?.picUrl
}

/**
 * 「本地」页的数据视图：上面是本地下载的歌单，下面是没有归入歌单的散曲。
 *
 * 纯 Kotlin，文件是否仍可读由调用方注入 [from] 的 available 谓词，
 * 与 [cn.toside.music.nativeapp.domain.download.LocalDownloadIndex] 共用同一套可读判定。
 */
data class LocalLibrary(
    val playlists: List<LocalPlaylist> = emptyList(),
    val looseSongs: List<DownloadTask> = emptyList()
) {
    val isEmpty: Boolean get() = playlists.isEmpty() && looseSongs.isEmpty()

    companion object {
        fun from(
            tasks: List<DownloadTask>,
            available: (DownloadTask) -> Boolean = { true }
        ): LocalLibrary {
            val readable = tasks.filter { it.status == DownloadStatus.COMPLETED && available(it) }
            val playlists = readable
                .filter { it.folder.isNotBlank() }
                .groupBy { it.folder }
                .map { (folder, items) ->
                    LocalPlaylist(
                        folder = folder,
                        name = folder.substringAfterLast('/').ifBlank { folder },
                        // 歌单内保持下载入队顺序（同一时间入队时按歌名兜底），不按完成时间打乱。
                        songs = items.sortedWith(
                            compareBy<DownloadTask> { it.createdAt }.thenBy { it.song.name }
                        ),
                        latestCompletedAt = items.maxOf { it.completedAt }
                    )
                }
                // 最近下载完成的歌单排在前面，方便回头找刚下完的那张。
                .sortedWith(
                    compareByDescending<LocalPlaylist> { it.latestCompletedAt }.thenBy { it.name }
                )
            val loose = readable
                .filter { it.folder.isBlank() }
                .sortedWith(
                    compareByDescending<DownloadTask> { it.completedAt }.thenBy { it.song.name }
                )
            return LocalLibrary(playlists = playlists, looseSongs = loose)
        }
    }
}
