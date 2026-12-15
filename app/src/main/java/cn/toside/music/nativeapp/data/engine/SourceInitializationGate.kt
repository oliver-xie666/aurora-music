package cn.toside.music.nativeapp.data.engine

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 音源脚本初始化门闩。
 *
 * 多数脚本在 evaluate 期间同步发 `inited`，但也有脚本（如「聚合API接口 (CF)」）先请求
 * `/init.conf` 之类的远程配置，等网络回来才发 `inited`。这类脚本一旦后端限流或返回非
 * JSON，脚本自身只抛一个未捕获的 Promise 异常，宿主收不到任何信号，只能干等超时。
 *
 * 这里把「inited 成功」与「初始化期间 HTTP 失败」汇成同一个可等待结果：失败信号让等待
 * 立刻带着真实原因返回，不再耗满超时窗口，也不再把网络问题误报成「宿主 API 未实现」。
 * 纯 Kotlin，不依赖 QuickJS / Android，可在 JVM 单测里驱动虚拟时间验证。
 */
internal class SourceInitializationGate {
    private val signal = CompletableDeferred<Outcome>()

    /** 脚本发出 inited 事件。 */
    fun inited() {
        signal.complete(Outcome.Success)
    }

    /** 初始化阶段的 HTTP 请求失败；先到先定，不覆盖已成功的 inited。 */
    fun fail(reason: String) {
        signal.complete(Outcome.Failure(reason))
    }

    suspend fun await(timeoutMs: Long): Outcome =
        withTimeoutOrNull(timeoutMs) { signal.await() } ?: Outcome.Timeout

    sealed interface Outcome {
        data object Success : Outcome
        data class Failure(val reason: String) : Outcome
        data object Timeout : Outcome
    }

    companion object {
        fun httpFailureReason(host: String, statusCode: Int): String =
            "音源初始化请求失败：$host 返回 HTTP $statusCode（后端限流或不可用）"

        fun networkFailureReason(host: String, detail: String): String =
            "音源初始化请求失败：$host 连接失败（$detail）"
    }
}
