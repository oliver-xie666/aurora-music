package cn.toside.music.nativeapp.domain.model

/**
 * Immutable Timestamped Lyric Line supporting Bilingual subtitles
 */
data class LyricLine(
    val timeMs: Long,
    val text: String,
    val translation: String? = null
) : Comparable<LyricLine> {
    override fun compareTo(other: LyricLine): Int = this.timeMs.compareTo(other.timeMs)
}
