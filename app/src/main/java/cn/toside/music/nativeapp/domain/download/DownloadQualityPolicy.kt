package cn.toside.music.nativeapp.domain.download

import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.SongItem

/**
 * 决定下载时能选哪些音质。
 *
 * 单曲按平台为该曲目声明的能力给选项；批量下载取交集，
 * 因为一个音质只要有一首没有，整批就会有一半任务注定失败。
 * 平台完全没声明能力时回退到全部四档：宁可让用户试，也不要凭空砍掉能用的档位。
 */
object DownloadQualityPolicy {

    private val all: List<AudioQuality> = AudioQuality.entries

    fun forSong(song: SongItem): List<AudioQuality> =
        song.availableQualities.ifEmpty { all }

    fun forSongs(songs: List<SongItem>): List<AudioQuality> {
        if (songs.isEmpty()) return all
        // 任何一首没有声明能力，就认为整批无法据此收窄。
        if (songs.any { it.availableQualities.isEmpty() }) return all
        val intersection = songs.map { it.availableQualities.toSet() }
            .reduce { acc, set -> acc intersect set }
        return all.filter { it in intersection }.ifEmpty { all }
    }

    /** 默认选中档：优先用户偏好，不在可选范围内时退到最高可用档。 */
    fun defaultOf(qualities: List<AudioQuality>, preferred: AudioQuality): AudioQuality =
        if (qualities.isEmpty() || preferred in qualities) preferred else qualities.last()
}
