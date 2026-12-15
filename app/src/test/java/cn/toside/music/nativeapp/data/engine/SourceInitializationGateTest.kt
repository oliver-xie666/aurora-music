package cn.toside.music.nativeapp.data.engine

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SourceInitializationGateTest {

    @Test
    fun initedSignalCompletesAsSuccess() = runTest(StandardTestDispatcher()) {
        val gate = SourceInitializationGate()
        var outcome: SourceInitializationGate.Outcome? = null
        launch { outcome = gate.await(10_000L) }
        gate.inited()
        advanceUntilIdle()
        assertThat(outcome).isEqualTo(SourceInitializationGate.Outcome.Success)
    }

    @Test
    fun httpFailureWakesWaiterWithoutWaitingForFullTimeout() = runTest(StandardTestDispatcher()) {
        val gate = SourceInitializationGate()
        var outcome: SourceInitializationGate.Outcome? = null
        launch { outcome = gate.await(10_000L) }
        advanceTimeBy(200L)
        gate.fail("音源初始化请求失败：api.example.org 返回 HTTP 429（后端限流或不可用）")
        advanceUntilIdle()
        assertThat(outcome).isInstanceOf(SourceInitializationGate.Outcome.Failure::class.java)
        assertThat((outcome as SourceInitializationGate.Outcome.Failure).reason)
            .contains("HTTP 429")
        // 快速失败：没有等满 10s 超时窗口。
        assertThat(testScheduler.currentTime).isLessThan(10_000L)
    }

    @Test
    fun missingInitedAndNoHttpFailureReturnsTimeout() = runTest(StandardTestDispatcher()) {
        val gate = SourceInitializationGate()
        var outcome: SourceInitializationGate.Outcome? = null
        launch { outcome = gate.await(1_000L) }
        advanceTimeBy(1_001L)
        advanceUntilIdle()
        assertThat(outcome).isEqualTo(SourceInitializationGate.Outcome.Timeout)
    }

    @Test
    fun firstSignalWinsSoLateHttpFailureCannotOverrideInited() = runTest(StandardTestDispatcher()) {
        val gate = SourceInitializationGate()
        var outcome: SourceInitializationGate.Outcome? = null
        launch { outcome = gate.await(10_000L) }
        gate.inited()
        gate.fail("迟到的 HTTP 失败")
        advanceUntilIdle()
        assertThat(outcome).isEqualTo(SourceInitializationGate.Outcome.Success)
    }

    @Test
    fun httpFailureReasonNamesHostAndStatus() {
        assertThat(SourceInitializationGate.httpFailureReason("api.music.lerd.dpdns.org", 429))
            .isEqualTo("音源初始化请求失败：api.music.lerd.dpdns.org 返回 HTTP 429（后端限流或不可用）")
    }

    @Test
    fun networkFailureReasonNamesHostAndCause() {
        assertThat(SourceInitializationGate.networkFailureReason("api.music.lerd.dpdns.org", "timeout"))
            .isEqualTo("音源初始化请求失败：api.music.lerd.dpdns.org 连接失败（timeout）")
    }
}
