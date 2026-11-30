package cn.toside.music.nativeapp.data.engine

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
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.CompletableDeferred
import cn.toside.music.nativeapp.data.repository.DebugLogStore

/** Embedded QuickJS source engine implementing the LX Music Mobile source contract. */
class QuickJsSourceEngine(
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val timeoutMs: Long = 10_000L
) : SourceEngine {
    private val mutex = Mutex()
    private val loadMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val httpClient = OkHttpClient()
    private val requestIds = AtomicLong()
    private val httpCalls = ConcurrentHashMap<String, Call>()
    private val timerJobs = ConcurrentHashMap<String, Job>()
    private var quickJs: QuickJs? = null
    @Volatile private var loadingQuickJs: QuickJs? = null
    @Volatile private var initializationSignal: CompletableDeferred<Unit>? = null

    @Volatile private var _isReady = false
    @Volatile private var _initialized = false
    @Volatile private var _runtimeAvailable = false
    @Volatile var lastLoadError: String? = null
        private set
    @Volatile var lastRuntimeLog: String? = null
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
                    _initialized = true
                    initializationSignal?.complete(Unit)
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
                val options = JSONObject(optionsJson)
                val request = Request.Builder().url(url).apply {
                    val headers = options.optJSONObject("headers")
                    headers?.keys()?.forEach { key -> header(key, headers.optString(key)) }
                    val method = options.optString("method", "GET").uppercase()
                    val contentType = headers?.optString("Content-Type")?.toMediaTypeOrNull()
                    val rawBody = options.opt("body")?.takeIf { it != JSONObject.NULL }?.toString()
                    val form = options.optJSONObject("form")
                    val bodyText = rawBody ?: form?.let { values ->
                        values.keys().asSequence().joinToString("&") { key ->
                            "${java.net.URLEncoder.encode(key, "UTF-8")}=${java.net.URLEncoder.encode(values.opt(key).toString(), "UTF-8")}"
                        }
                    }
                    val body = bodyText?.toRequestBody(contentType ?: if (form != null) "application/x-www-form-urlencoded".toMediaTypeOrNull() else null)
                    method(method, if (method in setOf("GET", "HEAD")) null else body ?: ByteArray(0).toRequestBody())
                }.build()
                val call = httpClient.newCall(request)
                httpCalls[reqId] = call
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        httpCalls.remove(reqId)
                        completeHttp(reqId, JSONObject().put("error", e.message ?: "Request failed"), JSONObject(), "")
                    }
                    override fun onResponse(call: Call, response: Response) {
                        httpCalls.remove(reqId)
                        response.use {
                            val headers = JSONObject()
                            it.headers.names().forEach { name -> headers.put(name, it.header(name)) }
                            val body = try { it.body?.string().orEmpty() } catch (e: IOException) { "" }
                            val responseInfo = JSONObject().put("statusCode", it.code).put("headers", headers).put("body", body)
                            completeHttp(reqId, JSONObject.NULL, responseInfo, body)
                        }
                    }
                })
            } catch (e: Exception) {
                completeHttp(reqId, JSONObject().put("error", e.message ?: "Invalid request"), JSONObject(), "")
            }
        }

        override fun httpCancel(reqId: String) { httpCalls.remove(reqId)?.cancel() }

        override fun scheduleTimer(timerId: String, delayMs: Long) {
            timerJobs.remove(timerId)?.cancel()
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
            // Kept as an inbound completion hook for native hosts; script-side requests use httpRequest.
            scope.launch {
                evaluateRuntime("lx.__resolveNative(${JSONObject.quote(reqId)}, ${JSONObject.quote(resultJson)});")
            }
        }
    }

    override suspend fun loadScript(scriptContent: String): Boolean = withContext(dispatcher) {
        loadMutex.withLock {
            withTimeoutOrNull(timeoutMs) {
                var candidate: QuickJs? = null
                try {
                    _initialized = false
                    lastLoadError = null
                    lastRuntimeLog = null
                    val initialized = CompletableDeferred<Unit>()
                    initializationSignal = initialized
                    DebugLogStore.add("SOURCE", "QuickJS 开始加载脚本")
                    candidate = mutex.withLock {
                        QuickJs.create(dispatcher).also { runtime ->
                            loadingQuickJs = runtime
                            runtime.define("nativeBridge", NativeBridge::class.java, nativeBridge)
                            runtime.evaluate<Any?>(bootstrap)
                            runtime.evaluate<Any?>(scriptContent)
                        }
                    }
                    // Wait without holding the JS mutex so a deferred inited callback can execute.
                    if (!_initialized) initialized.await()
                    DebugLogStore.add("SOURCE", "LX inited 事件已收到")
                    mutex.withLock {
                        val previous = quickJs
                        quickJs = candidate
                        loadingQuickJs = null
                        initializationSignal = null
                        _runtimeAvailable = true
                        _isReady = true
                        candidate = null
                        previous?.close()
                    }
                    true
                } catch (error: Throwable) {
                    lastLoadError = "${error::class.java.simpleName}: ${error.message ?: "脚本执行异常"}" +
                        (lastRuntimeLog?.let { "（脚本日志：$it）" } ?: "")
                    DebugLogStore.add("SOURCE", "QuickJS 初始化异常：$lastLoadError")
                    mutex.withLock {
                        loadingQuickJs = null
                        initializationSignal = null
                        candidate?.close()
                        _runtimeAvailable = quickJs != null
                        _isReady = quickJs != null
                    }
                    false
                }
            } ?: run {
                lastLoadError = "音源初始化等待超时（${timeoutMs}ms）：脚本可能依赖未实现的宿主 API，或未发送 inited 事件"
                mutex.withLock {
                    loadingQuickJs?.close()
                    loadingQuickJs = null
                    initializationSignal = null
                    _runtimeAvailable = quickJs != null
                    _isReady = quickJs != null
                }
                false
            }
        }
    }

    override suspend fun resolveUrl(source: String, songId: String, quality: String): String? = withContext(dispatcher) {
        withTimeoutOrNull(timeoutMs) {
            if (!_isReady) return@withTimeoutOrNull null
            mutex.withLock {
                try {
                    val sourceId = source.lowercase().trim()
                    val musicInfo = JSONObject()
                        .put("songmid", songId)
                        .put("songId", songId)
                        .put("id", songId)
                    val info = JSONObject().put("type", quality).put("musicInfo", musicInfo)
                    val event = JSONObject().put("source", source).put("action", "musicUrl").put("info", info)
                    val result = quickJs?.evaluate<Any?>(
                        "lx.__dispatch('request', ${JSONObject.quote(event.toString())})"
                    )
                    when (result) {
                        is String -> result.takeIf(String::isNotBlank)
                        else -> null
                    }
                } catch (_: Throwable) { null }
            }
        }
    }

    private fun completeHttp(id: String, error: Any, response: JSONObject, body: String) {
        scope.launch {
            val errorJson = if (error === JSONObject.NULL) "null" else (error as JSONObject).toString()
            evaluateRuntime("lx.__completeRequest(${JSONObject.quote(id)}, $errorJson, ${response}, ${JSONObject.quote(body)});")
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
        loadingQuickJs?.close()
        loadingQuickJs = null
        initializationSignal?.cancel()
        initializationSignal = null
        _isReady = false
        _initialized = false
        _runtimeAvailable = false
        lastLoadError = null
        lastRuntimeLog = null
    }

    private companion object {
        val bootstrap = """
            var window = globalThis;
            // LX Mobile sources routinely log during startup; an absent console throws before inited.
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
            lx.__dispatch = async function(event, json) {
                var handlers = lx.__handlers[event] || [];
                var result;
                for (var i = 0; i < handlers.length; i++) result = await handlers[i](JSON.parse(json));
                return result == null ? null : result;
            };
            lx.__completeRequest = function(id, err, resp, body) {
                var callback = lx.__httpCallbacks[id];
                if (!callback) return;
                delete lx.__httpCallbacks[id];
                callback(err, resp, body);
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
