package cn.toside.music.nativeapp.data.repository

import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Small in-memory diagnostic buffer. Secrets and URL query values are redacted before storage. */
object DebugLogStore {
    private const val MAX_ENTRIES = 250
    private val entries = ArrayDeque<String>()
    private val formatter = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Synchronized
    fun add(category: String, message: String) {
        var safeMessage = message
        safeMessage = Regex("https?://[^\\s\\\"'<>]+", RegexOption.IGNORE_CASE).replace(safeMessage) { match ->
            runCatching {
                val uri = java.net.URI(match.value)
                "${uri.scheme}://${uri.host ?: "[host隐藏]"}${uri.port.takeIf { it > 0 }?.let { ":$it" }.orEmpty()}/[路径参数已隐藏]"
            }.getOrDefault("[URL已隐藏]")
        }
        safeMessage = Regex("(?i)(token|cookie|authorization|password|secret)\\s*[:=]\\s*[^\\s,;]+")
            .replace(safeMessage) { "${it.groupValues[1]}=[已隐藏]" }
            .take(1200)
        entries.addLast("${formatter.format(Date())} [$category] $safeMessage")
        while (entries.size > MAX_ENTRIES) entries.removeFirst()
        // 同步输出到 logcat，便于用 adb 抓取音源/播放排障链路，无需依赖界面复制。
        Log.d("AURORA_LOG", "[$category] $safeMessage")
    }

    @Synchronized
    fun snapshot(category: String? = null): String {
        val selected = entries.filter { category == null || it.contains("[$category]") }
        return if (selected.isEmpty()) "暂无${category?.let { "$it " }.orEmpty()}调试记录" else selected.joinToString("\n")
    }

    @Synchronized
    fun clear() = entries.clear()
}
