package cn.toside.music.nativeapp.domain.lyric

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LyricSyncEngineTest {

    private val sampleLrc = """
        [ti:海阔天空]
        [ar:Beyond]
        [00:18.50]今天我 寒夜里看雪飘过
        [00:25.10]怀着冷却了的心窝飘远方
        [00:32.40]风雨里追赶 雾里分不清影踪
        [00:39.80]天空海阔你与我 可会变 (谁没在变)
        [01:00.00]原谅我这一生不羁放纵爱自由
    """.trimIndent()

    private val sampleTlrc = """
        [00:18.60]Today I watch snowflakes drifting in the cold night
        [00:25.00]With a chilled heart drifting into the distance
        [00:32.45]Chasing in the wind and rain, lost in the mist
        [00:39.75]The vast sky and ocean, will you and I change?
        [01:00.05]Forgive me for being wild and free all my life
    """.trimIndent()

    @Test
    fun testParseStandardLrc() {
        val lines = LyricParser.parse(sampleLrc)
        assertThat(lines).hasSize(5)
        assertThat(lines[0].timeMs).isEqualTo(18_500L)
        assertThat(lines[0].text).isEqualTo("今天我 寒夜里看雪飘过")
        assertThat(lines[4].timeMs).isEqualTo(60_000L)
        assertThat(lines[4].text).isEqualTo("原谅我这一生不羁放纵爱自由")
    }

    @Test
    fun testParseBilingualLrc() {
        val lines = LyricParser.parse(sampleLrc, sampleTlrc)
        assertThat(lines).hasSize(5)
        assertThat(lines[0].translation).isEqualTo("Today I watch snowflakes drifting in the cold night")
        assertThat(lines[4].translation).isEqualTo("Forgive me for being wild and free all my life")
    }

    @Test
    fun testParseMultipleTimestampsPerLine() {
        val multiLrc = "[00:10.00][00:20.00]重复段落\n[00:30.00]结尾"
        val lines = LyricParser.parse(multiLrc)
        assertThat(lines).hasSize(3)
        assertThat(lines[0].timeMs).isEqualTo(10_000L)
        assertThat(lines[0].text).isEqualTo("重复段落")
        assertThat(lines[1].timeMs).isEqualTo(20_000L)
        assertThat(lines[1].text).isEqualTo("重复段落")
        assertThat(lines[2].timeMs).isEqualTo(30_000L)
    }

    @Test
    fun testBinarySearchFindActiveLyricIndex() {
        val lyrics = LyricParser.parse(sampleLrc)

        // Before first line
        assertThat(LyricSyncEngine.findActiveLyricIndex(lyrics, 0L)).isEqualTo(-1)
        assertThat(LyricSyncEngine.findActiveLyricIndex(lyrics, 18_499L)).isEqualTo(-1)

        // Exactly at first line
        assertThat(LyricSyncEngine.findActiveLyricIndex(lyrics, 18_500L)).isEqualTo(0)

        // Between line 0 and line 1
        assertThat(LyricSyncEngine.findActiveLyricIndex(lyrics, 20_000L)).isEqualTo(0)
        assertThat(LyricSyncEngine.findActiveLyricIndex(lyrics, 25_099L)).isEqualTo(0)

        // Line 1
        assertThat(LyricSyncEngine.findActiveLyricIndex(lyrics, 25_100L)).isEqualTo(1)

        // Between line 2 and line 3
        assertThat(LyricSyncEngine.findActiveLyricIndex(lyrics, 35_000L)).isEqualTo(2)

        // Exactly at last line
        assertThat(LyricSyncEngine.findActiveLyricIndex(lyrics, 60_000L)).isEqualTo(4)

        // Well beyond last line
        assertThat(LyricSyncEngine.findActiveLyricIndex(lyrics, 120_000L)).isEqualTo(4)

        // Empty lyrics
        assertThat(LyricSyncEngine.findActiveLyricIndex(emptyList(), 1000L)).isEqualTo(-1)
    }

    @Test
    fun testCalculateLineProgress() {
        val lyrics = LyricParser.parse(sampleLrc)

        // Line 0 is from 18,500ms to 25,100ms (duration: 6,600ms)
        val pStart = LyricSyncEngine.calculateLineProgress(lyrics, 0, 18_500L)
        assertThat(pStart).isEqualTo(0f)

        val pHalf = LyricSyncEngine.calculateLineProgress(lyrics, 0, 21_800L)
        assertThat(pHalf).isWithin(0.01f).of(0.5f)

        val pEnd = LyricSyncEngine.calculateLineProgress(lyrics, 0, 25_100L)
        assertThat(pEnd).isEqualTo(1.0f)
    }
}
