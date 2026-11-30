package cn.toside.music.nativeapp.domain.lyric

import cn.toside.music.nativeapp.domain.model.LyricLine
import java.util.regex.Pattern
import kotlin.math.abs

/**
 * High-performance LRC and Bilingual Translation parser.
 * Supports standard format [mm:ss.xx] / [mm:ss.xxx] and multi-timestamp lines.
 */
object LyricParser {

    private val TIME_TAG_PATTERN = Pattern.compile("\\[(\\d{1,2}):(\\d{2})(?:\\.(\\d{2,3}))?\\]")

    fun parse(lrcText: String?, tlrcText: String? = null): List<LyricLine> {
        if (lrcText.isNullOrBlank()) return emptyList()

        val rawLines = parseRawLines(lrcText)
        if (rawLines.isEmpty()) return emptyList()

        if (tlrcText.isNullOrBlank()) {
            return rawLines.sorted()
        }

        val translationLines = parseRawLines(tlrcText).sorted()
        return mergeTranslations(rawLines.sorted(), translationLines)
    }

    private fun parseRawLines(text: String): List<LyricLine> {
        val result = mutableListOf<LyricLine>()
        val lines = text.lineSequence()

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            val matcher = TIME_TAG_PATTERN.matcher(trimmed)
            val timeList = mutableListOf<Long>()
            var lastMatchEnd = 0

            while (matcher.find()) {
                val min = matcher.group(1)?.toLongOrNull() ?: 0L
                val sec = matcher.group(2)?.toLongOrNull() ?: 0L
                val msStr = matcher.group(3)
                val ms = when (msStr?.length) {
                    2 -> (msStr.toLongOrNull() ?: 0L) * 10
                    3 -> msStr.toLongOrNull() ?: 0L
                    else -> 0L
                }
                val totalMs = min * 60_000L + sec * 1_000L + ms
                timeList.add(totalMs)
                lastMatchEnd = matcher.end()
            }

            if (timeList.isNotEmpty()) {
                val content = trimmed.substring(lastMatchEnd).trim()
                for (time in timeList) {
                    result.add(LyricLine(timeMs = time, text = content))
                }
            }
        }
        return result
    }

    private fun mergeTranslations(
        original: List<LyricLine>,
        translations: List<LyricLine>
    ): List<LyricLine> {
        if (translations.isEmpty()) return original

        return original.map { orig ->
            // Match closest translation within 300ms tolerance
            val match = translations.minByOrNull { abs(it.timeMs - orig.timeMs) }
            if (match != null && abs(match.timeMs - orig.timeMs) <= 300L && match.text.isNotBlank()) {
                orig.copy(translation = match.text)
            } else {
                orig
            }
        }
    }
}
