package cn.toside.music.nativeapp.domain.download

import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.SongItem
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class DownloadNamingTest {

    private fun song(name: String = "晴天", singer: String = "周杰伦") =
        SongItem(id = "1", name = name, singer = singer, source = "kg")

    @Test
    fun sanitizeReplacesIllegalFileChars() {
        assertThat(DownloadNaming.sanitize("a/b\\c:d*e?f\"g<h>i|j")).isEqualTo("a b c d e f g h i j")
    }

    @Test
    fun sanitizeTrimsAndLimitsLength() {
        val long = "长".repeat(200)
        val result = DownloadNaming.sanitize(long)
        assertThat(result).hasLength(80)
        assertThat(DownloadNaming.sanitize("  ..名字..  ")).isEqualTo("名字")
    }

    @Test
    fun buildFileNameJoinsSingerAndName() {
        assertThat(DownloadNaming.buildFileName(song(), "mp3")).isEqualTo("周杰伦 - 晴天.mp3")
    }

    @Test
    fun buildFileNameFallsBackWhenSingerBlank() {
        assertThat(DownloadNaming.buildFileName(song(singer = "  "), "flac")).isEqualTo("晴天.flac")
    }

    @Test
    fun buildFileNameFallsBackWhenNameBlank() {
        assertThat(DownloadNaming.buildFileName(song(name = ""), "mp3")).contains("未命名歌曲")
    }

    @Test
    fun resolveExtensionPrefersUrlSuffix() {
        assertThat(
            DownloadNaming.resolveExtension("https://cdn.example.com/a/b/song.m4a?token=1", AudioQuality.HIGH)
        ).isEqualTo("m4a")
        assertThat(
            DownloadNaming.resolveExtension("http://fs.example.com/x/song.FLAC", AudioQuality.HIGH)
        ).isEqualTo("flac")
    }

    @Test
    fun resolveExtensionFallsBackToQuality() {
        assertThat(
            DownloadNaming.resolveExtension("https://cdn.example.com/stream?id=1", AudioQuality.LOSSLESS)
        ).isEqualTo("flac")
        assertThat(
            DownloadNaming.resolveExtension("https://cdn.example.com/stream?id=1", AudioQuality.STANDARD)
        ).isEqualTo("mp3")
        // 未知后缀（如 m3u8）不猜容器，按音质兜底。
        assertThat(
            DownloadNaming.resolveExtension("https://cdn.example.com/live.m3u8", AudioQuality.HIGH)
        ).isEqualTo("mp3")
    }

    @Test
    fun mimeTypeMatchesExtension() {
        assertThat(DownloadNaming.mimeType("flac")).isEqualTo("audio/flac")
        assertThat(DownloadNaming.mimeType("m4a")).isEqualTo("audio/mp4")
        assertThat(DownloadNaming.mimeType("mp3")).isEqualTo("audio/mpeg")
    }

    @Test
    fun dedupeAppendsIndexWhenNameTaken() {
        val taken = mutableSetOf("周杰伦 - 晴天.mp3")
        val first = DownloadNaming.dedupe("周杰伦 - 晴天.mp3") { it in taken }
        assertThat(first).isEqualTo("周杰伦 - 晴天 (1).mp3")
        taken += first
        assertThat(DownloadNaming.dedupe("周杰伦 - 晴天.mp3") { it in taken })
            .isEqualTo("周杰伦 - 晴天 (2).mp3")
    }

    @Test
    fun dedupeKeepsOriginalWhenFree() {
        assertThat(DownloadNaming.dedupe("歌.mp3") { false }).isEqualTo("歌.mp3")
    }
}
