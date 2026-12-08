package cn.toside.music.nativeapp.architecture

import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import java.io.File

/**
 * 架构守卫：UI 层不得用 `remember` 持有长生命周期对象。
 *
 * 背景：`remember { PlaybackViewModel() }` 的寿命等同 Compose 组合，配置变更
 * （转屏、改显示尺寸、改字号）会重建 Activity 并丢弃实例，队列与播放态随之丢失；
 * 且该实例从未注册进 ViewModelStore，`onCleared()` 永不执行，其协程作用域成为孤儿。
 *
 * 正确写法：`viewModel()`（跨配置变更存活）或由 Application / Service 持有的容器。
 * 豁免：在违规处同行写 `// ownership-ok: 理由`。
 */
class UiOwnershipGuardTest {

    private val forbidden = Regex(
        """\b([A-Z][A-Za-z0-9_]*(?:ViewModel|Repository|Engine|Player|Holder|Service|QueueManager))\s*\("""
    )

    @Test
    fun `UI 层不得在 remember 中构造长生命周期对象`() {
        val violations = mutableListOf<String>()

        mainSourceRoot()
            .walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file -> violations += violationsIn(file) }

        assertWithMessage(
            buildString {
                appendLine("UI 层出现了以 remember 持有的长生命周期对象：")
                violations.forEach { appendLine("  $it") }
                appendLine()
                appendLine("remember 随 Compose 组合重建，配置变更即丢弃实例，且 onCleared() 永不执行。")
                appendLine("改用 androidx.lifecycle 的 viewModel()，或交给 Application / Service 持有的容器。")
                appendLine("确需豁免时在违规行写：// ownership-ok: <理由>")
            }
        ).that(violations).isEmpty()
    }

    /** Gradle 单测工作目录为模块目录（app/），IDE 直跑时可能为仓库根目录，两种都兼容。 */
    private fun mainSourceRoot(): File {
        val candidates = listOf(
            File("src/main/java"),
            File("app/src/main/java"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("找不到主源码目录，工作目录=${File(".").absolutePath}")
    }

    private fun violationsIn(file: File): List<String> {
        val source = file.readText()
        val result = mutableListOf<String>()

        Regex("""\bremember\b""").findAll(source).forEach { hit ->
            val body = rememberLambdaBody(source, hit.range.last + 1) ?: return@forEach
            val match = forbidden.find(body.text) ?: return@forEach
            if ("ownership-ok" in body.text) return@forEach

            val line = source.take(body.startInSource + match.range.first).count { it == '\n' } + 1
            result += "${file.path.replace('\\', '/')}:$line → ${match.groupValues[1]}(...)"
        }
        return result
    }

    private class LambdaBody(val text: String, val startInSource: Int)

    /** 从 remember 之后定位 `{`，用括号配对取出整个 lambda 体，避免正则跨块误判。 */
    private fun rememberLambdaBody(source: String, from: Int): LambdaBody? {
        var i = from
        // 跳过 remember 的可选参数：remember(key1, key2) { ... }
        while (i < source.length && source[i].isWhitespace()) i++
        if (i < source.length && source[i] == '(') {
            var depth = 0
            while (i < source.length) {
                when (source[i]) {
                    '(' -> depth++
                    ')' -> {
                        depth--
                        if (depth == 0) { i++; break }
                    }
                }
                i++
            }
        }
        while (i < source.length && source[i].isWhitespace()) i++
        if (i >= source.length || source[i] != '{') return null

        val start = i
        var depth = 0
        while (i < source.length) {
            when (source[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return LambdaBody(source.substring(start, i + 1), start)
                }
            }
            i++
        }
        return null
    }
}
