package cn.toside.music.nativeapp.domain.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class DownloadTaskTest {

    private fun task(
        status: DownloadStatus = DownloadStatus.WAITING,
        downloaded: Long = 0L,
        total: Long = 0L,
        speed: Long = 0L,
        error: String? = null
    ) = DownloadTask(
        id = "t1",
        song = SongItem(id = "1", name = "晴天", singer = "周杰伦", source = "kg"),
        quality = AudioQuality.HIGH,
        status = status,
        downloadedBytes = downloaded,
        totalBytes = total,
        speedBytesPerSec = speed,
        error = error
    )

    @Test
    fun formatBytesUsesReadableUnits() {
        assertThat(DownloadText.formatBytes(0)).isEqualTo("0 B")
        assertThat(DownloadText.formatBytes(900)).isEqualTo("900 B")
        assertThat(DownloadText.formatBytes(2048)).isEqualTo("2 KB")
        assertThat(DownloadText.formatBytes(5 * 1024 * 1024)).isEqualTo("5.0 MB")
        assertThat(DownloadText.formatBytes(3L * 1024 * 1024 * 1024)).isEqualTo("3.00 GB")
    }

    @Test
    fun formatSpeedIsEmptyWhenIdle() {
        assertThat(DownloadText.formatSpeed(0)).isEmpty()
        assertThat(DownloadText.formatSpeed(1024 * 1024)).isEqualTo("1.0 MB/s")
    }

    @Test
    fun progressRatioIsClamped() {
        assertThat(task(downloaded = 50, total = 100).progressRatio).isEqualTo(0.5f)
        assertThat(task(downloaded = 200, total = 100).progressRatio).isEqualTo(1f)
        assertThat(task().progressRatio).isEqualTo(0f)
        assertThat(task(status = DownloadStatus.COMPLETED).progressRatio).isEqualTo(1f)
    }

    @Test
    fun subtitleDescribesEachStatus() {
        assertThat(DownloadText.subtitle(task(status = DownloadStatus.WAITING))).isEqualTo("等待下载")
        assertThat(
            DownloadText.subtitle(task(status = DownloadStatus.RUNNING, downloaded = 512, total = 1024, speed = 2048))
        ).contains("50%")
        assertThat(
            DownloadText.subtitle(task(status = DownloadStatus.COMPLETED, downloaded = 1024, total = 1024))
        ).contains("320K")
        assertThat(DownloadText.subtitle(task(status = DownloadStatus.FAILED, error = "网络不可用")))
            .isEqualTo("网络不可用")
        assertThat(DownloadText.subtitle(task(status = DownloadStatus.FAILED)))
            .isEqualTo("下载失败")
    }

    @Test
    fun onlyCompletedCountsAsFinished() {
        assertThat(DownloadStatus.COMPLETED.isFinished).isTrue()
        assertThat(DownloadStatus.FAILED.isFinished).isFalse()
        assertThat(DownloadStatus.RUNNING.isActive).isTrue()
        assertThat(DownloadStatus.PAUSED.isActive).isFalse()
    }

    @Test
    fun filterMatchesExpectedStatuses() {
        assertThat(DownloadFilter.ALL.matches(task(status = DownloadStatus.FAILED))).isTrue()
        assertThat(DownloadFilter.ACTIVE.matches(task(status = DownloadStatus.PAUSED))).isTrue()
        assertThat(DownloadFilter.ACTIVE.matches(task(status = DownloadStatus.COMPLETED))).isFalse()
        assertThat(DownloadFilter.COMPLETED.matches(task(status = DownloadStatus.COMPLETED))).isTrue()
        assertThat(DownloadFilter.FAILED.matches(task(status = DownloadStatus.FAILED))).isTrue()
    }

    @Test
    fun songKeyCombinesSourceAndId() {
        assertThat(task().songKey).isEqualTo("kg:1")
    }

    @Test
    fun completedSubtitleUsesReadableQualityTag() {
        assertThat(DownloadText.subtitle(task(status = DownloadStatus.COMPLETED, total = 10_066_741L)))
            .startsWith("320K")
        val hiRes = task(status = DownloadStatus.COMPLETED, total = 51_843_528L)
            .copy(quality = AudioQuality.HI_RES)
        assertThat(DownloadText.subtitle(hiRes)).startsWith("Hi-Res")
    }
}
