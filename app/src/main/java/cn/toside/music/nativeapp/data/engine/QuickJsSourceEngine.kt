package cn.toside.music.nativeapp.data.engine

import cn.toside.music.nativeapp.domain.model.SongItem
import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.define
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.CompletableDeferred
import cn.toside.music.nativeapp.data.repository.DebugLogStore

/** Embedded QuickJS source engine implementing the Aurora Music source contract. */
class QuickJsSourceEngine(
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val timeoutMs: Long = 10_000L,
    /**
     * 等待脚本发 inited 的上限。必须大于脚本自身 HTTP 超时（最长 20s），否则任何
     * 「先拉远程配置、再发 inited」的音源都会被宿主提前判死。配合初始化 HTTP 失败
     * 的快速失败信号，正常情况不会真的等满这个窗口。
     */
    private val initTimeoutMs: Long = MAX_HTTP_TIMEOUT_MS + 5_000L
) : SourceEngine {
    private val mutex = Mutex()
    private val loadMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    /** 与参考实现（React Native fetch）一致：Cookie 在进程内跨请求保留，Cloudflare 校验依赖它。 */
    private val cookieJar = object : CookieJar {
        private val store = ConcurrentHashMap<String, MutableList<Cookie>>()
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val list = store.getOrPut(url.host) { mutableListOf() }
            cookies.forEach { cookie ->
                list.removeAll { it.name == cookie.name }
                list.add(cookie)
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> =
            store[url.host].orEmpty().filter { it.matches(url) }
    }
    private val httpClient = OkHttpClient.Builder()
        // 音源后端全部按 IP 计日额度，挂起的请求会拖住脚本的降级链并重复消耗额度，
        // 因此这里给出与音源脚本 fetchData 一致的硬超时（脚本可传 timeout 覆盖，上限 20s）。
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(DEFAULT_HTTP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .callTimeout(DEFAULT_HTTP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .cookieJar(cookieJar)
        .build()
    private val requestIds = AtomicLong()
    private val httpCalls = ConcurrentHashMap<String, Call>()
    private val timerJobs = ConcurrentHashMap<String, Job>()
    private val pendingRequests = ConcurrentHashMap<String, CompletableDeferred<String>>()
    /** 加载中 runtime 发起的请求 / 定时器，失败时要连回调一起清掉，避免污染旧 runtime。 */
    private val initRequestIds = ConcurrentHashMap.newKeySet<String>()
    private val initTimerIds = ConcurrentHashMap.newKeySet<String>()
    private var quickJs: QuickJs? = null
    @Volatile private var loadingQuickJs: QuickJs? = null
    @Volatile private var initializationGate: SourceInitializationGate? = null

    @Volatile private var _isReady = false
    @Volatile private var _runtimeAvailable = false
    @Volatile var lastLoadError: String? = null
        private set
    @Volatile var lastRuntimeLog: String? = null
        private set
    @Volatile override var lastFailureReason: String? = null
        private set
    override val isReady: Boolean get() = _isReady
    val isRuntimeAvailable: Boolean get() = _runtimeAvailable
    @Volatile private var _currentSourceName: String = "未加载音源"
    override val currentSourceName: String get() = _currentSourceName
    private val _supportedSources = mutableListOf("kw", "kg", "tx", "wy", "mg")
    override val supportedSources: List<String> get() = synchronized(_supportedSources) { _supportedSources.toList() }

    private val nativeBridge = object : NativeBridge {
        override fun log(msg: String) {
            lastRuntimeLog = msg
            DebugLogStore.add("SOURCE", "脚本日志：$msg")
            println("[QuickJs] $msg")
        }

        override fun send(event: String, dataJson: String) {
            when (event) {
                "inited" -> try {
                    val obj = JSONObject(dataJson)
                    initializationGate?.inited()
                    _currentSourceName = obj.optString("name", "自定义音源")
                    val sources = obj.opt("sources")
                    val sourceIds = when (sources) {
                        is org.json.JSONArray -> List(sources.length()) { sources.getString(it) }
                        is JSONObject -> sources.keys().asSequence().toList()
                        else -> emptyList()
                    }
                    if (sourceIds.isNotEmpty()) synchronized(_supportedSources) {
                        _supportedSources.clear()
                        _supportedSources.addAll(sourceIds)
                    }
                    if (obj.optString("name").isBlank() && sourceIds.isNotEmpty()) {
                        _currentSourceName = sourceIds.first()
                    }
                } catch (_: Exception) {
                    _currentSourceName = "已加载自定义音源"
                }
                "updateAlert" -> Unit
            }
        }

        override fun httpRequest(reqId: String, url: String, optionsJson: String) {
            try {
                // 加载新脚本期间发起的请求属于初始化链路；失败要立刻唤醒 loadScript。
                if (loadingQuickJs != null) initRequestIds.add(reqId)
                val options = JSONObject(optionsJson)
                val request = Request.Builder().url(url).apply {
                    // 对齐音源脚本 request.js：所有请求带浏览器 UA 与 Accept，否则音源后端按未授权/未知客户端处理。
                    header("User-Agent", DEFAULT_UA)
                    header("Accept", "application/json")
                    val headers = options.optJSONObject("headers")
                    headers?.keys()?.forEach { key -> header(key, headers.optString(key)) }
                    val method = options.optString("method", "GET").uppercase()
                    val contentType = headers?.optString("Content-Type")?.toMediaTypeOrNull() ?: "application/json".toMediaTypeOrNull()
                    val form = options.optJSONObject("form")
                    val bodyText = when {
                        form != null -> form.keys().asSequence().joinToString("&") { key ->
                            "${java.net.URLEncoder.encode(key, "UTF-8")}=${java.net.URLEncoder.encode(form.opt(key)?.toString().orEmpty(), "UTF-8")}"
                        }
                        options.has("body") && options.opt("body") != JSONObject.NULL -> {
                            val raw = options.opt("body")
                            // 音源脚本在 Content-Type=application/json 时对 body 再 JSON.stringify 一次。
                            if (contentType.toString().contains("json") && raw is String) JSONObject.quote(raw) else raw.toString()
                        }
                        else -> null
                    }
                    val effectiveContentType = if (form != null) "application/x-www-form-urlencoded".toMediaTypeOrNull() else contentType
                    val body = bodyText?.toRequestBody(effectiveContentType)
                    method(method, if (method in setOf("GET", "HEAD")) null else body ?: ByteArray(0).toRequestBody(effectiveContentType))
                }.build()
                // 脚本的 httpFetch 会传 { timeout: 5000 }，音源脚本的 fetchData 正是按它 abort。
                // 之前完全忽略该参数，超时请求会在脚本放弃后继续占用连接、重复消耗后端额度。
                val requestedTimeout = options.optLong("timeout", DEFAULT_HTTP_TIMEOUT_MS)
                    .coerceIn(1_000L, MAX_HTTP_TIMEOUT_MS)
                val call = httpClient.newBuilder()
                    .callTimeout(requestedTimeout, TimeUnit.MILLISECONDS)
                    .readTimeout(requestedTimeout, TimeUnit.MILLISECONDS)
                    .build()
                    .newCall(request)
                httpCalls[reqId] = call
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        httpCalls.remove(reqId)
                        // 网络层失败同样要留痕，否则脚本只会报“接口均失败”，看不出是断连还是超时。
                        DebugLogStore.add("HTTP", "${call.request().url.host} 请求失败：${e::class.java.simpleName}: ${e.message}")
                        reportInitHttpFailure(
                            reqId,
                            SourceInitializationGate.networkFailureReason(call.request().url.host, e::class.java.simpleName)
                        )
                        // 音源脚本把错误交给 callback 第一个参数，脚本普遍读 err.message。
                        val message = e.message ?: "Request failed"
                        completeHttp(
                            reqId,
                            JSONObject().put("message", message).put("error", message),
                            JSONObject(),
                            ""
                        )
                    }
                    override fun onResponse(call: Call, response: Response) {
                        httpCalls.remove(reqId)
                        response.use {
                            if (it.isSuccessful) initRequestIds.remove(reqId)
                            val headers = JSONObject()
                            it.headers.names().forEach { name -> headers.put(name, it.header(name)) }
                            val body = try { it.body?.string().orEmpty() } catch (e: IOException) { "" }
                            // 非 2xx 时记录状态码与响应片段：音源后端被限流/被 Cloudflare 拦截时，
                            // 脚本只能看到 body 不是 JSON，根本原因必须在这里留证。
                            if (!it.isSuccessful) {
                                DebugLogStore.add(
                                    "HTTP",
                                    "${it.request.url.host} 返回 HTTP ${it.code}，响应片段：${body.take(160).replace("\n", " ")}"
                                )
                                // 远程配置类脚本（如 CF 聚合源）要等这个请求回来才发 inited；
                                // 后端 429 / 5xx 时脚本只会抛未捕获异常，宿主必须自己判定快速失败。
                                reportInitHttpFailure(
                                    reqId,
                                    SourceInitializationGate.httpFailureReason(it.request.url.host, it.code)
                                )
                            }
                            // 对齐音源脚本 fetchData：合法 JSON 文本解析为对象再交给脚本。
                            val parsedBody = runCatching { org.json.JSONTokener(body).nextValue() }
                                .getOrDefault(body)
                            val responseInfo = JSONObject().put("statusCode", it.code)
                                .put("statusMessage", it.message.orEmpty())
                                .put("headers", headers).put("body", parsedBody)
                                .put("url", it.request.url.toString())
                                .put("ok", it.isSuccessful)
                            completeHttp(reqId, JSONObject.NULL, responseInfo, body)
                        }
                    }
                })
            } catch (e: Exception) {
                val message = e.message ?: "Invalid request"
                reportInitHttpFailure(
                    reqId,
                    SourceInitializationGate.networkFailureReason("初始化请求", message)
                )
                completeHttp(
                    reqId,
                    JSONObject().put("message", message).put("error", message),
                    JSONObject(),
                    ""
                )
            }
        }

        override fun httpCancel(reqId: String) { httpCalls.remove(reqId)?.cancel() }

        /** 初始化阶段的请求失败立刻唤醒等待；非初始化请求只走普通回调。 */
        private fun reportInitHttpFailure(reqId: String, reason: String) {
            if (initRequestIds.remove(reqId)) initializationGate?.fail(reason)
        }

        override fun scheduleTimer(timerId: String, delayMs: Long) {
            timerJobs.remove(timerId)?.cancel()
            if (loadingQuickJs != null) initTimerIds.add(timerId)
            timerJobs[timerId] = scope.launch {
                delay(delayMs.coerceIn(0L, 60_000L))
                try {
                    mutex.withLock {
                        (loadingQuickJs ?: quickJs)?.evaluate<Any?>("lx.__runTimer(${JSONObject.quote(timerId)});")
                    }
                } catch (error: Throwable) {
                    lastRuntimeLog = "timer callback failed: ${error.message}"
                }
                timerJobs.remove(timerId)
            }
        }

        override fun cancelTimer(timerId: String) { timerJobs.remove(timerId)?.cancel() }

        override fun onResolve(reqId: String, resultJson: String) {
            val deferred = pendingRequests.remove(reqId)
            if (deferred != null) {
                deferred.complete(resultJson)
                return
            }
            scope.launch {
                evaluateRuntime("lx.__resolveNative(${JSONObject.quote(reqId)}, ${JSONObject.quote(resultJson)});")
            }
        }
    }

    override suspend fun loadScript(scriptContent: String): Boolean = withContext(dispatcher) {
        loadMutex.withLock {
            withTimeoutOrNull(initTimeoutMs) {
                var candidate: QuickJs? = null
                val gate = SourceInitializationGate()
                try {
                    lastLoadError = null
                    lastRuntimeLog = null
                    initializationGate = gate
                    DebugLogStore.add("SOURCE", "QuickJS 开始加载脚本")
                    candidate = mutex.withLock {
                        QuickJs.create(dispatcher).also { runtime ->
                            loadingQuickJs = runtime
                            runtime.define("nativeBridge", NativeBridge::class.java, nativeBridge)
                            runtime.evaluate<Any?>(bootstrap)
                            // 原样执行脚本，不做任何文本改写：音源脚本也是如此。
                            // 篡改脚本会掩盖音源本身的可用性，也让「音源脚本能播、这里不能」无从对照。
                            runtime.evaluate<Any?>(scriptContent)
                        }
                    }
                    // 不持 JS 锁等待：延迟的 inited（setTimeout / HTTP 回调）需要能进 runtime。
                    // 失败信号来自初始化期间的 HTTP 回调，会让这里立刻带着真实原因返回。
                    when (val outcome = gate.await(initTimeoutMs)) {
                        SourceInitializationGate.Outcome.Success -> {
                            DebugLogStore.add("SOURCE", "音源 inited 事件已收到")
                            mutex.withLock {
                                val previous = quickJs
                                quickJs = candidate
                                loadingQuickJs = null
                                initializationGate = null
                                _runtimeAvailable = true
                                _isReady = true
                                candidate = null
                                previous?.close()
                            }
                            clearInitResources()
                            true
                        }
                        is SourceInitializationGate.Outcome.Failure -> {
                            failLoad(outcome.reason, candidate)
                            false
                        }
                        SourceInitializationGate.Outcome.Timeout -> {
                            failLoad(timeoutReason(), candidate)
                            false
                        }
                    }
                } catch (error: Throwable) {
                    val reason = "${error::class.java.simpleName}: ${error.message ?: "脚本执行异常"}" +
                        (lastRuntimeLog?.let { "（脚本日志：$it）" } ?: "")
                    failLoad(reason, candidate)
                    false
                }
            } ?: run {
                failLoad(timeoutReason(), null)
                false
            }
        }
    }

    private fun timeoutReason(): String =
        "音源初始化等待超时（${initTimeoutMs}ms）：脚本未发送 inited 事件，初始化所需的网络请求可能失败或后端不可用"

    /** 失败 / 超时后回收新 runtime 及其挂起请求与定时器，旧 runtime 保持可用。 */
    private suspend fun failLoad(reason: String, candidate: QuickJs?) {
        lastLoadError = reason
        DebugLogStore.add("SOURCE", "音源脚本加载失败：$reason")
        initRequestIds.forEach { httpCalls.remove(it)?.cancel() }
        initRequestIds.clear()
        initTimerIds.forEach { timerJobs.remove(it)?.cancel() }
        initTimerIds.clear()
        mutex.withLock {
            val loading = loadingQuickJs
            loadingQuickJs = null
            initializationGate = null
            loading?.close()
            if (candidate != null && candidate !== loading) candidate.close()
            _runtimeAvailable = quickJs != null
            _isReady = quickJs != null
        }
    }

    private fun clearInitResources() {
        initRequestIds.clear()
        initTimerIds.clear()
    }

    override suspend fun resolveUrl(source: String, songId: String, quality: String): String? =
        resolveUrlInternal(source, buildMusicInfo(source, songId, null, quality), quality)

    override suspend fun resolveUrl(source: String, song: SongItem, quality: String): String? =
        resolveUrlInternal(source, buildMusicInfo(source, song.id, song, quality), quality)

    private suspend fun resolveUrlInternal(
        source: String,
        musicInfo: JSONObject,
        quality: String
    ): String? {
        val info = JSONObject().put("type", quality).put("musicInfo", musicInfo)
        val raw = dispatchScript(source, "musicUrl", info) ?: return null
        return parseResultUrl(raw)
    }

    override suspend fun resolveLyric(source: String, song: SongItem): LyricResult? {
        val info = JSONObject().put("type", "128k").put("musicInfo", buildMusicInfo(source, song.id, song, "128k"))
        val raw = dispatchScript(source, "lyric", info) ?: return null
        return parseResultLyric(raw)
    }

    /**
     * 向脚本派发一次请求并等待其异步结果。evaluate 只负责注册处理器并发起请求，
     * 发起后立即释放 JS 锁，由脚本 resolve 时经 nativeBridge.onResolve 回填结果。
     */
    private suspend fun dispatchScript(source: String, action: String, info: JSONObject): Any? {
        if (!_isReady) return null
        val reqId = "req_${requestIds.incrementAndGet()}"
        val deferred = CompletableDeferred<String>()
        pendingRequests[reqId] = deferred
        try {
            val event = JSONObject().put("source", source).put("action", action).put("info", info)
            // evaluate 抛异常不代表脚本一定失败（异常可能来自其他未完成的异步链路），
            // 因此这里只记录，仍然等待 onResolve 回填结果。
            runCatching {
                mutex.withLock {
                    quickJs?.evaluate<Any?>(
                        "lx.__dispatch('request', ${JSONObject.quote(event.toString())}, ${JSONObject.quote(reqId)});"
                    )
                }
            }.onFailure { error ->
                DebugLogStore.add("SOURCE", "脚本派发异常：$action ${error::class.java.simpleName}: ${error.message}")
            }
            val resultJson = withTimeoutOrNull(timeoutMs) { deferred.await() } ?: run {
                lastFailureReason = "脚本响应超时（${timeoutMs}ms）"
                DebugLogStore.add("SOURCE", "脚本请求超时：$action")
                return null
            }
            val parsed = org.json.JSONTokener(resultJson).nextValue()
            if (parsed is JSONObject && parsed.has("__error")) {
                val reason = parsed.optString("__error")
                lastFailureReason = reason
                DebugLogStore.add("SOURCE", "脚本请求失败：$action $reason")
                return null
            }
            lastFailureReason = null
            return parseJsonValue(parsed)
        } catch (error: Throwable) {
            lastFailureReason = error.message
            DebugLogStore.add("SOURCE", "脚本请求异常：$action ${error::class.java.simpleName}: ${error.message}")
            return null
        } finally {
            pendingRequests.remove(reqId)
        }
    }

    /** 把 JSON 值转成 parseResultUrl/parseResultLyric 可识别的类型。 */
    private fun parseJsonValue(value: Any?): Any? = when (value) {
        JSONObject.NULL, null -> null
        is JSONObject -> value
        is String -> value
        else -> value.toString()
    }

    /**
     * 按音源脚本 toOldMusicInfo 的契约构造扁平 musicInfo：
     * 只写入有值的字段。音源脚本普遍用 `musicInfo.hash ?? musicInfo.songmid ?? musicInfo.id`
     * 取主键，若把不适用的字段写成空串，?? 不会回退，会导致用空 id 取链失败。
     */
    private fun buildMusicInfo(source: String, songId: String, song: SongItem?, quality: String): JSONObject {
        val src = source.lowercase().trim()
        val meta = song?.meta
        val obj = JSONObject()
            .put("id", songId)
            .put("songmid", meta?.songmid?.takeIf(String::isNotBlank) ?: songId)
            .put("name", song?.name.orEmpty())
            .put("singer", song?.singer.orEmpty())
            .put("source", src)
            .put("albumName", meta?.albumName?.takeIf(String::isNotBlank) ?: song?.album.orEmpty())
            .put("interval", song?.durationMs?.takeIf { it > 0L }?.let { (it / 1000).toString() }.orEmpty())

        song?.album?.takeIf(String::isNotBlank)?.let { obj.put("album", it) }
        song?.picUrl?.takeIf(String::isNotBlank)?.let { obj.put("img", it) }
        meta?.albumId?.takeIf(String::isNotBlank)?.let { obj.put("albumId", it) }

        // 与音源脚本 toOldMusicInfo 一致，hash 仅酷狗有；其余平台不写该字段，避免 ?? 拿到空串。
        if (src == "kg") {
            meta?.hash?.takeIf(String::isNotBlank)?.let { obj.put("hash", it) }
        }
        when (src) {
            "tx" -> {
                meta?.strMediaMid?.takeIf(String::isNotBlank)?.let { obj.put("strMediaMid", it) }
                meta?.songmid?.takeIf(String::isNotBlank)?.let { obj.put("songId", it) }
                meta?.albumId?.takeIf(String::isNotBlank)?.let { obj.put("albumMid", it) }
            }
            "mg" -> meta?.copyrightId?.takeIf(String::isNotBlank)?.let { obj.put("copyrightId", it) }
        }

        // _types：每个音质对应 { hash }；types：支持的音质列表。
        val types = JSONObject()
        val hashes = meta?.qualityHashes.orEmpty()
        if (hashes.isEmpty() && !meta?.hash.isNullOrBlank()) {
            types.put(quality, JSONObject().put("hash", meta?.hash))
        } else {
            hashes.forEach { (level, value) -> types.put(level, JSONObject().put("hash", value)) }
        }
        obj.put("_types", types)
        obj.put("types", org.json.JSONArray(types.keys().asSequence().toList()))
        return obj
    }

    /** 音源脚本返回可能是纯 URL 字符串，也可能是 { url, lyric, cover } 对象。 */
    private fun parseResultUrl(result: Any?): String? = when (result) {
        is String -> result.trim().takeIf(String::isNotBlank)
        is JSONObject -> result.optString("url").trim().takeIf(String::isNotBlank)
        is Map<*, *> -> (result["url"] as? String)?.trim()?.takeIf(String::isNotBlank)
        else -> null
    }

    private fun parseResultLyric(result: Any?): LyricResult? = when (result) {
        is String -> result.takeIf(String::isNotBlank)?.let { LyricResult(it) }
        is JSONObject -> result.optString("lyric").takeIf(String::isNotBlank)?.let {
            LyricResult(it, result.optString("tlyric"))
        }
        is Map<*, *> -> (result["lyric"] as? String)?.takeIf(String::isNotBlank)?.let {
            LyricResult(it, result["tlyric"] as? String ?: "")
        }
        else -> null
    }

    private fun completeHttp(id: String, error: Any, response: JSONObject, body: String) {
        scope.launch {
            val errorJson = if (error === JSONObject.NULL) "null" else (error as JSONObject).toString()
            // 只序列化一次响应。旧实现把 response 对象和 body 原文各拼一遍进 JS 源码，
            // 大响应（歌词/歌单接口）会产生两倍转义开销，直接拖慢切歌与列表加载。
            evaluateRuntime(
                "lx.__completeRequest(${JSONObject.quote(id)}, $errorJson, ${JSONObject.quote(response.toString())});"
            )
        }
    }

    private suspend fun evaluateRuntime(script: String) {
        try {
            mutex.withLock { (loadingQuickJs ?: quickJs)?.evaluate<Any?>(script) }
        } catch (error: Throwable) {
            lastRuntimeLog = "runtime callback failed: ${error.message}"
        }
    }

    @Synchronized
    override fun close() {
        httpCalls.values.forEach(Call::cancel)
        httpCalls.clear()
        timerJobs.values.forEach(Job::cancel)
        timerJobs.clear()
        try { quickJs?.close() } catch (_: Exception) { }
        quickJs = null
        try { loadingQuickJs?.close() } catch (_: Exception) { }
        loadingQuickJs = null
        initializationGate = null
        initRequestIds.clear()
        initTimerIds.clear()
        _isReady = false
        _runtimeAvailable = false
        lastLoadError = null
        lastRuntimeLog = null
    }

    private companion object {
        const val DEFAULT_UA = "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/69.0.3497.100 Safari/537.36"

        /** 与音源脚本 fetchData 默认值一致。 */
        const val DEFAULT_HTTP_TIMEOUT_MS = 13_000L

        /** 与音源脚本 userApi 20 秒请求上限一致，避免脚本传超大 timeout 长期占用连接。 */
        const val MAX_HTTP_TIMEOUT_MS = 20_000L

        val bootstrap = """
            var window = globalThis;
            // Aurora Music sources routinely log during startup; an absent console throws before inited.
            var console = globalThis.console || {};
            console.log = function() { nativeBridge.log(Array.prototype.join.call(arguments, ' ')); };
            console.warn = console.log;
            console.error = console.log;
            globalThis.console = console;
            var lx = globalThis.lx || {};
            lx.version = lx.version || '1.0.0';
            lx.env = 'mobile';
            lx.currentScriptInfo = lx.currentScriptInfo || {};
            lx.utils = lx.utils || {};
            lx.EVENT_NAMES = Object.assign(lx.EVENT_NAMES || {}, {
                request: 'request', inited: 'inited', updateAlert: 'updateAlert'
            });
            lx.__handlers = lx.__handlers || {};
            lx.__httpCallbacks = lx.__httpCallbacks || {};
            lx.__nativeResolvers = lx.__nativeResolvers || {};
            lx.__timers = lx.__timers || {};
            lx.__runTimer = function(id) {
                var timer = lx.__timers[id];
                if (!timer) return;
                if (!timer.repeat) delete lx.__timers[id];
                timer.callback.apply(null, timer.args);
                if (timer.repeat && lx.__timers[id]) nativeBridge.scheduleTimer(id, timer.delay);
            };
            globalThis.setTimeout = function(callback, delay) {
                var id = String(Date.now()) + '-' + Math.random();
                var args = Array.prototype.slice.call(arguments, 2);
                lx.__timers[id] = { callback: callback, args: args, repeat: false };
                nativeBridge.scheduleTimer(id, Number(delay) || 0);
                return id;
            };
            globalThis.setInterval = function(callback, delay) {
                var id = String(Date.now()) + '-' + Math.random();
                var args = Array.prototype.slice.call(arguments, 2);
                var interval = Math.max(1, Number(delay) || 0);
                lx.__timers[id] = { callback: callback, args: args, repeat: true, delay: interval };
                nativeBridge.scheduleTimer(id, interval);
                return id;
            };
            globalThis.clearTimeout = globalThis.clearInterval = function(id) {
                id = String(id);
                delete lx.__timers[id];
                nativeBridge.cancelTimer(id);
            };
            lx.on = function(event, handler) {
                (lx.__handlers[event] || (lx.__handlers[event] = [])).push(handler);
            };
            lx.send = function(event, data) {
                nativeBridge.send(String(event), JSON.stringify(data == null ? {} : data));
            };
            lx.__dispatch = function(event, json, reqId) {
                var handlers = lx.__handlers[event] || [];
                var result = null;
                var fail = function(error) {
                    if (reqId) nativeBridge.onResolve(reqId, JSON.stringify({ __error: String(error && error.message || error) }));
                };
                // 注意：这里不能返回 Promise。直接返回 Promise 会让宿主 evaluate 拿到未决对象，
                // 一旦脚本内部某个接口抛错，异常会以“消费者异常”形式污染 JS 上下文，
                // 打断脚本自身的接口回退链（音源脚本中同款脚本可正常逐个回退）。
                try {
                    var chain = Promise.resolve();
                    for (var i = 0; i < handlers.length; i++) {
                        (function(handler) {
                            chain = chain.then(function() { return handler(JSON.parse(json)); })
                                .then(function(value) { result = value; });
                        })(handlers[i]);
                    }
                    chain.then(function() {
                        if (reqId) nativeBridge.onResolve(reqId, JSON.stringify(result == null ? null : result));
                    }, fail).catch(fail);
                } catch (error) {
                    fail(error);
                }
                return undefined;
            };
            lx.__completeRequest = function(id, err, respJson) {
                var callback = lx.__httpCallbacks[id];
                if (!callback) return;
                delete lx.__httpCallbacks[id];
                var resp = null;
                try { resp = JSON.parse(respJson); } catch (e) { resp = null; }
                callback(err, resp, resp ? resp.body : undefined);
            };
            lx.__awaitNative = function(id) {
                return new Promise(function(resolve) { lx.__nativeResolvers[String(id)] = resolve; });
            };
            lx.__resolveNative = function(id, value) {
                var resolve = lx.__nativeResolvers && lx.__nativeResolvers[id];
                if (resolve) { delete lx.__nativeResolvers[id]; resolve(JSON.parse(value)); }
            };
            lx.request = function(url, options, callback) {
                var id = String(Date.now()) + '-' + Math.random();
                lx.__httpCallbacks[id] = callback;
                nativeBridge.httpRequest(id, String(url), JSON.stringify(options || {}));
                return function() { delete lx.__httpCallbacks[id]; nativeBridge.httpCancel(id); };
            };
            globalThis.lx = lx;
        """.trimIndent()
    }
}
