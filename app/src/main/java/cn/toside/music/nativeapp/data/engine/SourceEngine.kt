package cn.toside.music.nativeapp.data.engine

import cn.toside.music.nativeapp.domain.model.SongItem

/**
 * Native bridge interface exposed to the QuickJS JavaScript runtime environment.
 */
interface NativeBridge {
    fun log(msg: String)
    fun send(event: String, dataJson: String)
    fun httpRequest(reqId: String, url: String, optionsJson: String)
    fun httpCancel(reqId: String)
    fun scheduleTimer(timerId: String, delayMs: Long)
    fun cancelTimer(timerId: String)
    fun onResolve(reqId: String, resultJson: String)
}

/**
 * Abstract sound source engine interface
 */
interface SourceEngine {
    val isReady: Boolean
    val currentSourceName: String
    val supportedSources: List<String>

    /**
     * 最近一次 resolveUrl 的失败原因（脚本抛出的错误信息）。
     * 上层据此判断是「音质不支持」还是「配额/认证被拒」——后者降级重试毫无意义，
     * 只会继续消耗音源服务按 IP 计算的每日额度。
     */
    val lastFailureReason: String? get() = null

    suspend fun loadScript(scriptContent: String): Boolean
    suspend fun resolveUrl(source: String, songId: String, quality: String): String?
    suspend fun resolveUrl(source: String, song: SongItem, quality: String): String? = resolveUrl(source, song.id, quality)
    suspend fun resolveLyric(source: String, song: SongItem): LyricResult? = null
    fun close()
}

/** 音源脚本返回的歌词文本，lyric 为原文，tlyric 为译文。 */
data class LyricResult(val lyric: String, val tlyric: String = "")
