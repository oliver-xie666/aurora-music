package cn.toside.music.nativeapp.domain.download

import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.DownloadStatus
import cn.toside.music.nativeapp.domain.model.DownloadTask
import cn.toside.music.nativeapp.domain.model.SongItem
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class DownloadBatchPolicyTest {

    private fun task(id: String, status: DownloadStatus) = DownloadTask(
        id = id,
        song = SongItem(id = "s$id", name = "歌$id", singer = "歌手", source = "kg"),
        quality = AudioQuality.LOSSLESS,
        status = status
    )

    @Test
    fun startableKeepsPausedAndFailed() {
        val tasks = listOf(
            task("a", DownloadStatus.PAUSED),
            task("b", DownloadStatus.FAILED),
            task("c", DownloadStatus.RUNNING),
            task("d", DownloadStatus.WAITING),
            task("e", DownloadStatus.COMPLETED)
        )

        assertThat(DownloadBatchPolicy.startable(tasks).map { it.id }).containsExactly("a", "b").inOrder()
    }

    @Test
    fun startableExcludesCompletedToAvoidRewritingFiles() {
        val tasks = listOf(task("a", DownloadStatus.COMPLETED))

        assertThat(DownloadBatchPolicy.startable(tasks)).isEmpty()
    }

    @Test
    fun removableCoversEveryStatus() {
        val tasks = DownloadStatus.entries.mapIndexed { index, status -> task("t$index", status) }

        assertThat(DownloadBatchPolicy.removable(tasks)).hasSize(tasks.size)
    }

    @Test
    fun startableIsEmptyWhenNothingSelected() {
        assertThat(DownloadBatchPolicy.startable(emptyList())).isEmpty()
    }
}
