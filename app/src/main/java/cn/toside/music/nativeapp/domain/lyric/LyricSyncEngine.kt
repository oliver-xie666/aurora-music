package cn.toside.music.nativeapp.domain.lyric

import cn.toside.music.nativeapp.domain.model.LyricLine

/**
 * High-performance O(log n) Lyric Synchronization Engine using Binary Search.
 * Ensures zero stuttering and minimal CPU overhead during 60/120fps UI render loops.
 */
object LyricSyncEngine {

    /**
     * Finds the index of the active lyric line at [positionMs] via O(log n) Binary Search.
     * @return -1 if [lyrics] is empty or [positionMs] is before the first lyric line timestamp.
     */
    fun findActiveLyricIndex(lyrics: List<LyricLine>, positionMs: Long): Int {
        if (lyrics.isEmpty() || positionMs < lyrics.first().timeMs) {
            return -1
        }
        if (positionMs >= lyrics.last().timeMs) {
            return lyrics.lastIndex
        }

        var low = 0
        var high = lyrics.size - 1
        var candidate = -1

        while (low <= high) {
            val mid = (low + high) ushr 1
            val midTime = lyrics[mid].timeMs

            if (midTime <= positionMs) {
                candidate = mid
                low = mid + 1 // try to find a later line that also satisfies condition
            } else {
                high = mid - 1
            }
        }
        return candidate
    }

    /**
     * Calculates line progress ratio (0.0f..1.0f) for karaoke/wave animations.
     */
    fun calculateLineProgress(lyrics: List<LyricLine>, activeIndex: Int, positionMs: Long): Float {
        if (activeIndex !in lyrics.indices) return 0f
        val currentLineTime = lyrics[activeIndex].timeMs
        val nextLineTime = if (activeIndex + 1 < lyrics.size) {
            lyrics[activeIndex + 1].timeMs
        } else {
            currentLineTime + 4_000L // Default 4s span for last line
        }

        val duration = (nextLineTime - currentLineTime).coerceAtLeast(1L)
        val elapsed = (positionMs - currentLineTime).coerceAtLeast(0L)
        return (elapsed.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    }
}
