package cn.toside.music.nativeapp.domain.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SongItemTest {

    @Test
    fun testDurationFormatting() {
        assertThat(SongItem.formatDuration(0L)).isEqualTo("00:00")
        assertThat(SongItem.formatDuration(-500L)).isEqualTo("00:00")
        assertThat(SongItem.formatDuration(65000L)).isEqualTo("01:05")
        assertThat(SongItem.formatDuration(222000L)).isEqualTo("03:42")
        assertThat(SongItem.formatDuration(3661000L)).isEqualTo("01:01:01")
    }

    @Test
    fun testSongItemImmutabilityAndCopy() {
        val song = SongItem(
            id = "kw_12345",
            name = "海阔天空",
            singer = "Beyond",
            album = "海阔天空",
            durationMs = 324000L,
            source = "kw",
            quality = AudioQuality.LOSSLESS,
            isLiked = false
        )

        val likedSong = song.copy(isLiked = true)
        assertThat(song.isLiked).isFalse()
        assertThat(likedSong.isLiked).isTrue()
        assertThat(likedSong.id).isEqualTo(song.id)
        assertThat(likedSong.formattedDuration).isEqualTo("05:24")
    }

    @Test
    fun testAudioQualityParsing() {
        assertThat(AudioQuality.fromString("128k")).isEqualTo(AudioQuality.STANDARD)
        assertThat(AudioQuality.fromString("320K")).isEqualTo(AudioQuality.HIGH)
        assertThat(AudioQuality.fromString("FLAC")).isEqualTo(AudioQuality.LOSSLESS)
        assertThat(AudioQuality.fromString("hires")).isEqualTo(AudioQuality.HI_RES)
        assertThat(AudioQuality.fromString("unknown")).isEqualTo(AudioQuality.STANDARD)
    }

    @Test
    fun testPlayModeCycling() {
        var mode = PlayMode.LIST_LOOP
        mode = mode.next()
        assertThat(mode).isEqualTo(PlayMode.SINGLE_LOOP)
        mode = mode.next()
        assertThat(mode).isEqualTo(PlayMode.SHUFFLE)
        mode = mode.next()
        assertThat(mode).isEqualTo(PlayMode.LIST_LOOP)
    }

    @Test
    fun testPlayerStatusFlags() {
        assertThat(PlayerStatus.PLAYING.isPlaying).isTrue()
        assertThat(PlayerStatus.PAUSED.isPlaying).isFalse()
        assertThat(PlayerStatus.BUFFERING.isBufferingOrPreparing).isTrue()
        assertThat(PlayerStatus.PREPARING.isBufferingOrPreparing).isTrue()
        assertThat(PlayerStatus.IDLE.isBufferingOrPreparing).isFalse()
    }
}
