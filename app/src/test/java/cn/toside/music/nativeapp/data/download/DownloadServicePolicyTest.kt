package cn.toside.music.nativeapp.data.download

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 前台服务启动闸门的契约。
 *
 * 回归背景见 [DownloadServicePolicy]：每次队列变化都下发 `startForegroundService()`，
 * 会让服务反复重建前台启动窗口，超时窗口一过就抛
 * `ForegroundServiceDidNotStartInTimeException`。
 */
class DownloadServicePolicyTest {

    @Test
    fun startsOnlyWhenActiveTasksExistAndServiceIsNotRunning() {
        assertThat(DownloadServicePolicy.needsStart(hasActiveTasks = true, serviceRunning = false)).isTrue()
    }

    @Test
    fun doesNotStartWhenServiceAlreadyRunning() {
        assertThat(DownloadServicePolicy.needsStart(hasActiveTasks = true, serviceRunning = true)).isFalse()
    }

    @Test
    fun doesNotStartWhenQueueHasNoActiveTask() {
        assertThat(DownloadServicePolicy.needsStart(hasActiveTasks = false, serviceRunning = false)).isFalse()
        assertThat(DownloadServicePolicy.needsStart(hasActiveTasks = false, serviceRunning = true)).isFalse()
    }
}
