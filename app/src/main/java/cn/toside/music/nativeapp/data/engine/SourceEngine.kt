package cn.toside.music.nativeapp.data.engine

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

    suspend fun loadScript(scriptContent: String): Boolean
    suspend fun resolveUrl(source: String, songId: String, quality: String): String?
    fun close()
}
