package cn.toside.music.nativeapp.domain.media

import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.domain.model.SourceType

/**
 * 一次封面加载的两条可能来源。
 *
 * [localUri] 指向本地音频文件（`content://` 或 `file://`），封面从文件内嵌图读取：
 * 离线可用，且与正在响的声音严格对应；
 * [remoteUrl] 是平台专辑图地址，既是在线曲目的唯一来源，也是本地读不到内嵌图时的回退。
 */
data class CoverSource(
    val localUri: String? = null,
    val remoteUrl: String? = null
) {
    /** 两条路都空，界面应直接渲染占位，不必发起任何 IO。 */
    val isMissing: Boolean get() = localUri == null && remoteUrl == null
}

/**
 * 决定一首歌的封面该从哪儿取。
 *
 * 只有「本地播放」的曲目才会尝试读内嵌封面。判断依据是 `source` 与 `playUrl` 的 scheme 同时成立：
 * 在线播放时 `playUrl` 同样是 http 直链，把它当本地文件交给 MediaMetadataRetriever 只会白跑一趟；
 * 反过来，本地曲目换源失败时 `playUrl` 也可能临时变成 http，此时同样不该读内嵌图。
 */
object CoverSourceResolver {

    private val LOCAL_SCHEMES = listOf("content://", "file://")

    fun resolve(song: SongItem): CoverSource = CoverSource(
        localUri = localArtworkUri(song),
        remoteUrl = song.picUrl?.trim()?.takeIf(String::isNotEmpty)
    )

    private fun localArtworkUri(song: SongItem): String? {
        if (!SourceType.isLocal(song.source)) return null
        val playUrl = song.playUrl?.trim()?.takeIf(String::isNotEmpty) ?: return null
        return playUrl.takeIf { candidate ->
            LOCAL_SCHEMES.any { candidate.startsWith(it, ignoreCase = true) }
        }
    }
}
