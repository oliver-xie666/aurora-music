package cn.toside.music.nativeapp.ui.screens.download

import cn.toside.music.nativeapp.domain.model.SongItem

/**
 * 一次批量下载的目标集合：要下哪些歌 + 音质面板标题。
 *
 * 歌单页的「下载全部 / 下载选择」与「我的」页收藏列表的「下载全部」共用同一个模型与面板，
 * 避免两处各自维护「空列表不弹面板」这类边界判断。
 */
data class DownloadBatch(val songs: List<SongItem>, val title: String = TITLE_ALL) {

    companion object {
        const val TITLE_ALL = "下载全部"

        /** 批量态下只下勾选的那几首，标题与「下载全部」区分开。 */
        const val TITLE_SELECTED = "下载选择"

        fun of(songs: List<SongItem>, title: String = TITLE_ALL): DownloadBatch? =
            if (songs.isEmpty()) null else DownloadBatch(songs, title)
    }
}
