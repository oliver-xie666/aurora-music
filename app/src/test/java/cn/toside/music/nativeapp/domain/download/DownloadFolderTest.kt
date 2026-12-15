package cn.toside.music.nativeapp.domain.download

import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.domain.model.SongMeta
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class DownloadFolderTest {

    @Test
    fun keepsValidRelativePathAsIs() {
        assertThat(DownloadFolder.normalize("Music/Aurora")).isEqualTo("Music/Aurora")
    }

    @Test
    fun trimsSlashesAndSpaces() {
        assertThat(DownloadFolder.normalize("  /Music/Aurora/  ")).isEqualTo("Music/Aurora")
    }

    @Test
    fun collapsesDuplicateSeparatorsAndBackslashes() {
        assertThat(DownloadFolder.normalize("Music//Aurora\\\\2026")).isEqualTo("Music/Aurora/2026")
    }

    @Test
    fun rejectsEmptyAndBlank() {
        assertThat(DownloadFolder.normalize("")).isNull()
        assertThat(DownloadFolder.normalize("   ")).isNull()
        assertThat(DownloadFolder.normalize("/")).isNull()
        assertThat(DownloadFolder.normalize(null)).isNull()
    }

    @Test
    fun rejectsParentTraversal() {
        // 绝对路径与 .. 段都会把文件写到用户预期之外，直接判非法而不是悄悄改写。
        assertThat(DownloadFolder.normalize("Music/../Aurora")).isNull()
        assertThat(DownloadFolder.normalize("Music/./Aurora")).isNull()
    }

    @Test
    fun splitsTopSegmentAndChildPath() {
        assertThat(DownloadFolder.topSegment("Music/Aurora")).isEqualTo("Music")
        assertThat(DownloadFolder.childPath("Music/Aurora")).isEqualTo("Aurora")
        assertThat(DownloadFolder.childPath("Music")).isEmpty()
    }

    @Test
    fun defaultIsFirstPreset() {
        assertThat(DownloadFolder.presets.first()).isEqualTo(DownloadFolder.DEFAULT)
        assertThat(DownloadFolder.presets).contains(DownloadFolder.DEFAULT)
    }

    @Test
    fun playlistFolderAppendsSanitizedTitleToConfiguredRoot() {
        assertThat(DownloadFolder.forPlaylist("Music/Aurora", "周杰伦 / 精选:"))
            .isEqualTo("Music/Aurora/周杰伦 精选")
    }

    @Test
    fun playlistFolderUsesDefaultRootForInvalidConfiguredRoot() {
        assertThat(DownloadFolder.forPlaylist("", "周末循环"))
            .isEqualTo("${DownloadFolder.DEFAULT}/周末循环")
        assertThat(DownloadFolder.forPlaylist("Music/../Aurora", "周末循环"))
            .isEqualTo("${DownloadFolder.DEFAULT}/周末循环")
    }

    @Test
    fun playlistFolderFallsBackWhenTitleHasNoUsableCharacters() {
        assertThat(DownloadFolder.forPlaylist("Music/Aurora", " / \\ : *? "))
            .isEqualTo("Music/Aurora/未命名歌单")
    }
}

class DownloadQualityPolicyTest {

    private fun song(qualities: List<String> = emptyList(), hashes: Map<String, String> = emptyMap()) =
        SongItem(
            id = "1",
            name = "晴天",
            singer = "周杰伦",
            source = "kw",
            meta = SongMeta(qualityHashes = hashes, declaredQualities = qualities)
        )

    @Test
    fun fallsBackToAllQualitiesWhenSourceSaysNothing() {
        assertThat(DownloadQualityPolicy.forSong(song())).containsExactlyElementsIn(AudioQuality.entries)
    }

    @Test
    fun mapsPlatformTokensToQualities() {
        val result = DownloadQualityPolicy.forSong(song(qualities = listOf("MP3128", "MP3H", "ALFLAC")))
        // 歌单 formats 里的 MP3128/MP3H/ALFLAC 分别对应三档；无损存在时同时保留 Hi-Res 通道。
        assertThat(result).containsExactly(
            AudioQuality.STANDARD,
            AudioQuality.HIGH,
            AudioQuality.LOSSLESS,
            AudioQuality.HI_RES
        ).inOrder()
    }

    @Test
    fun hidesLosslessWhenPlatformDeclaresOnlyMp3() {
        val result = DownloadQualityPolicy.forSong(song(qualities = listOf("MP3128", "MP3H")))
        assertThat(result).containsExactly(AudioQuality.STANDARD, AudioQuality.HIGH).inOrder()
    }

    @Test
    fun batchUsesIntersectionOfSupportedQualities() {
        val lossless = song(qualities = listOf("MP3128", "MP3H", "ALFLAC")).copy(id = "1")
        val mp3Only = song(qualities = listOf("MP3128", "MP3H")).copy(id = "2")
        val result = DownloadQualityPolicy.forSongs(listOf(lossless, mp3Only))
        assertThat(result).containsExactly(AudioQuality.STANDARD, AudioQuality.HIGH).inOrder()
    }

    @Test
    fun batchFallsBackToAllWhenAnySongIsUnknown() {
        val known = song(qualities = listOf("MP3128")).copy(id = "1")
        val unknown = song().copy(id = "2")
        assertThat(DownloadQualityPolicy.forSongs(listOf(known, unknown)))
            .containsExactlyElementsIn(AudioQuality.entries)
    }

    @Test
    fun defaultQualityFallsBackToHighestAvailable() {
        val options = listOf(AudioQuality.STANDARD, AudioQuality.HIGH)
        assertThat(DownloadQualityPolicy.defaultOf(options, AudioQuality.HI_RES)).isEqualTo(AudioQuality.HIGH)
        assertThat(DownloadQualityPolicy.defaultOf(options, AudioQuality.STANDARD)).isEqualTo(AudioQuality.STANDARD)
    }
}
