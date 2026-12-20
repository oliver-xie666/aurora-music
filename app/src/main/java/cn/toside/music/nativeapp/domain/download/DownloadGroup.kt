package cn.toside.music.nativeapp.domain.download

import cn.toside.music.nativeapp.domain.model.FavoritePlaylist
import cn.toside.music.nativeapp.domain.model.SongItem

/**
 * 一次批量下载里的落盘分组：同一分组下的歌曲写入同一个目录。
 *
 * 收藏歌单下载用歌单标题建独立文件夹，每张歌单对应一个 [DownloadGroup]；
 * 普通歌曲批量下载不分组，沿用设置里的全局目录。
 */
data class DownloadGroup(
    val key: String,
    val folder: String,
    val songs: List<SongItem>
) {
    companion object {
        /** 歌单没有可用曲目时不产生分组，避免空文件夹和空音质面板。 */
        fun forPlaylist(
            playlist: FavoritePlaylist,
            songs: List<SongItem>,
            baseFolder: String
        ): DownloadGroup? {
            if (songs.isEmpty()) return null
            return DownloadGroup(
                key = playlist.key,
                folder = DownloadFolder.forPlaylist(baseFolder, playlist.title),
                songs = songs
            )
        }
    }
}

/** 待确认音质的多歌单下载批次；[songs] 是音质面板与各分组入队共用的扁平视图。 */
data class PlaylistDownloadBatch(
    val title: String,
    val groups: List<DownloadGroup>
) {
    val songs: List<SongItem> get() = groups.flatMap { it.songs }

    companion object {
        fun of(groups: List<DownloadGroup>, title: String): PlaylistDownloadBatch? =
            if (groups.isEmpty()) null else PlaylistDownloadBatch(title, groups)
    }
}
