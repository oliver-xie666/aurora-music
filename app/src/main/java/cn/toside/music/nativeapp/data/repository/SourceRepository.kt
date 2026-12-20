package cn.toside.music.nativeapp.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import cn.toside.music.nativeapp.data.cache.LruMemoryCache
import cn.toside.music.nativeapp.data.engine.SourceEngine
import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.HotChart
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.domain.model.SongMeta
import cn.toside.music.nativeapp.domain.model.SourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okio.ByteString
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.encodeUtf8
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

data class SourcePackageInfo(
    val name: String,
    val version: String,
    val author: String,
    val description: String,
    val sources: List<String>,
    val origin: SourceOrigin = SourceOrigin.LOCAL
)

data class InstalledSource(
    val id: String,
    val packageInfo: SourcePackageInfo,
    val scriptFile: String,
    val subscriptionUrl: String = ""
)

data class PlaylistRecommendation(
    val id: String,
    val name: String,
    val description: String,
    val coverUrl: String,
    val playCount: Long,
    val source: SourceType,
    /** 歌单曲目数；歌单搜索卡片展示用，推荐歌单未提供时为 0。 */
    val songCount: Int = 0,
    /** 创建者昵称；歌单搜索卡片展示用，推荐歌单未提供时为空串。 */
    val creatorName: String = ""
)

/**
 * 搜索页「歌手」分类结果项（docs/features/18-artist-search.md）。
 *
 * [songCount] / [albumCount] 来自各平台搜索结果字段，缺失时为 0；
 * 列表按 [songCount] 降序展示（酷狗不返回曲目数，保留平台原顺序），作为热度排序依据。
 */
data class ArtistItem(
    val id: String,
    val name: String,
    val picUrl: String,
    val songCount: Int,
    val albumCount: Int,
    val source: SourceType,
    /** 别名 / 补充说明（网易云 alias、酷我简介摘要等），没有时为空串。 */
    val alias: String = ""
)

data class PlatformPlaylists(
    val source: SourceType,
    val playlists: List<PlaylistRecommendation>,
    val error: String? = null
)

/**
 * 歌单详情。
 *
 * @author AI-Generated
 */
data class OpenedPlaylist(
    val title: String,
    val source: SourceType,
    val coverUrl: String = "",
    val description: String = "",
    val playCount: Long = 0L,
    val songs: List<SongItem> = emptyList(),
    /**
     * 平台侧歌单 ID（已从链接规整）。
     * 收藏歌单只需存这个 ID 就能重新打开，不必把整份曲目落盘。
     */
    val id: String = ""
)

enum class SourceOrigin(val label: String) {
    LOCAL("本地脚本"), ONLINE("在线订阅")
}

data class ScriptHeaderInfo(
    val name: String = "",
    val version: String = "",
    val author: String = "",
    val description: String = ""
)

/**
 * Sound Source Repository managing online subscriptions, local scripts, music search, and LRU cache.
 * Fully persists subscriptions and loaded package metadata to survive app restarts.
 */
class SourceRepository(
    private val sourceEngine: SourceEngine,
    private val urlCache: LruMemoryCache<String, String> = LruMemoryCache(maxEntries = 200),
    private val context: Context? = null
) {
    /** 正在解析中的请求，用于合并同一首歌的并发取链，避免重复消耗音源额度。 */
    private val inFlight = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.CompletableDeferred<String?>>()

    /** 换源候选缓存：一首歌在各平台的匹配结果不会频繁变化，避免每次失败都重搜四个平台。 */
    private val toggleCache = java.util.concurrent.ConcurrentHashMap<String, List<SongItem>>()

    /** 平台健康度：source -> (连续失败次数, 最近失败时间)，用于换源时跳过已知失效的平台。 */
    private val platformFailures = java.util.concurrent.ConcurrentHashMap<String, Pair<Int, Long>>()

    /** 最近一次换源实际生效的平台，null 表示没换源；供播放器提示与排障日志使用。 */
    @Volatile
    var lastToggledSource: String? = null
        private set

    private val prefs: SharedPreferences? = try {
        context?.getSharedPreferences("aurora_source_prefs", Context.MODE_PRIVATE)
    } catch (e: Throwable) {
        Log.w("SourceRepository", "Failed to access SharedPreferences", e)
        null
    }
    private val urlPrefs: SharedPreferences? = try {
        context?.getSharedPreferences("aurora_url_cache", Context.MODE_PRIVATE)
    } catch (e: Throwable) {
        Log.w("SourceRepository", "Failed to access url cache prefs", e)
        null
    }

    init {
        // 缓存结构变更（加密容器/试听链接排查）后需整体失效，避免旧脏数据继续被命中。
        val cachedVersion = urlPrefs?.getInt(URL_CACHE_VERSION_KEY, 0) ?: URL_CACHE_VERSION
        if (urlPrefs != null && cachedVersion != URL_CACHE_VERSION) {
            urlPrefs.edit().clear().putInt(URL_CACHE_VERSION_KEY, URL_CACHE_VERSION).apply()
        }
    }

    private val _currentPackageInfo = MutableStateFlow<SourcePackageInfo?>(null)
    val currentPackageInfo: StateFlow<SourcePackageInfo?> = _currentPackageInfo.asStateFlow()
    private val _installedSources = MutableStateFlow<List<InstalledSource>>(emptyList())
    val installedSources: StateFlow<List<InstalledSource>> = _installedSources.asStateFlow()
    private val _activeSourceId = MutableStateFlow<String?>(null)
    val activeSourceId: StateFlow<String?> = _activeSourceId.asStateFlow()

    @Volatile var lastSourceError: String? = null
        private set

    private val _subscriptionUrl = MutableStateFlow("")
    val subscriptionUrl: StateFlow<String> = _subscriptionUrl.asStateFlow()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    init {
        // 1. Restore saved subscription URL
        prefs?.getString("subscription_url", null)?.let { savedUrl ->
            if (savedUrl.isNotBlank()) {
                _subscriptionUrl.value = savedUrl
            }
        }

        restoreInstalledSources()
    }

    fun updateSubscriptionUrl(url: String) {
        val trimmed = url.trim()
        _subscriptionUrl.value = trimmed
        prefs?.edit()?.putString("subscription_url", trimmed)?.apply()
    }

    suspend fun activateSource(id: String): Boolean {
        val source = _installedSources.value.firstOrNull { it.id == id } ?: return false
        val scriptFile = sourceScriptFile(source.scriptFile) ?: return false
        val loaded = sourceEngine.loadScript(runCatching { scriptFile.readText() }.getOrElse { return false })
        if (!loaded) {
            lastSourceError = (sourceEngine as? cn.toside.music.nativeapp.data.engine.QuickJsSourceEngine)?.lastLoadError ?: "音源脚本初始化失败"
            return false
        }
        _currentPackageInfo.value = source.packageInfo
        _subscriptionUrl.value = source.subscriptionUrl
        _activeSourceId.value = source.id
        lastSourceError = null
        urlCache.clear()
        prefs?.edit()?.putString("active_source_id", source.id)?.putString("subscription_url", source.subscriptionUrl)?.apply()
        DebugLogStore.add("SOURCE", "已切换音源：${source.packageInfo.name}")
        return true
    }

    fun removeSource(id: String) {
        val source = _installedSources.value.firstOrNull { it.id == id } ?: return
        sourceScriptFile(source.scriptFile)?.delete()
        val remaining = _installedSources.value.filterNot { it.id == id }
        _installedSources.value = remaining
        persistInstalledSources()
        if (_activeSourceId.value == id) {
            sourceEngine.close()
            _currentPackageInfo.value = null
            _activeSourceId.value = null
            _subscriptionUrl.value = ""
            prefs?.edit()?.remove("active_source_id")?.remove("subscription_url")?.apply()
            urlCache.clear()
        }
        DebugLogStore.add("SOURCE", "已删除音源：${source.packageInfo.name}")
    }

    fun clearActiveSource() {
        val activeId = _activeSourceId.value
        if (activeId != null) removeSource(activeId)
        else sourceEngine.close()
        _currentPackageInfo.value = null
        _activeSourceId.value = null
        _subscriptionUrl.value = ""
        prefs?.edit()?.remove("active_source_id")?.remove("subscription_url")?.apply()
        context?.let { File(it.filesDir, "active_source.js").delete() }
        lastSourceError = null
        urlCache.clear()
        DebugLogStore.add("SOURCE", "已清除当前激活音源")
    }

    private fun restoreInstalledSources() {
        val array = runCatching { JSONArray(prefs?.getString("installed_sources", "[]")) }.getOrNull() ?: JSONArray()
        val sources = buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val providers = item.optJSONArray("providers") ?: JSONArray()
                add(InstalledSource(
                    id = item.optString("id"),
                    packageInfo = SourcePackageInfo(
                        name = item.optString("name"), version = item.optString("version"),
                        author = item.optString("author"), description = item.optString("description"),
                        sources = List(providers.length()) { providers.optString(it) },
                        origin = runCatching { SourceOrigin.valueOf(item.optString("origin", "LOCAL")) }.getOrDefault(SourceOrigin.LOCAL)
                    ),
                    scriptFile = item.optString("scriptFile"),
                    subscriptionUrl = item.optString("subscriptionUrl")
                ))
            }
        }
        _installedSources.value = sources
        val activeId = prefs?.getString("active_source_id", null)
        if (activeId != null) kotlinx.coroutines.runBlocking(Dispatchers.IO) { activateSource(activeId) }
        // Migrate the previous single-source storage if needed.
        if (sources.isEmpty()) context?.let { ctx ->
            val legacy = File(ctx.filesDir, "active_source.js")
            if (legacy.exists()) {
                val metadata = prefs?.let { p ->
                    SourcePackageInfo(p.getString("pkg_name", "已加载音源") ?: "已加载音源", p.getString("pkg_version", "1.0.0") ?: "1.0.0", p.getString("pkg_author", "自定义") ?: "自定义", p.getString("pkg_desc", "") ?: "", (p.getStringSet("pkg_sources", emptySet()) ?: emptySet()).toList(), if (p.getString("source_origin", "local") == "online") SourceOrigin.ONLINE else SourceOrigin.LOCAL)
                } ?: SourcePackageInfo("已加载音源", "1.0.0", "自定义", "", emptyList())
                val id = java.util.UUID.randomUUID().toString()
                val savedName = "$id.js"
                runCatching { legacy.copyTo(File(File(ctx.filesDir, "sources").apply { mkdirs() }, savedName), overwrite = true) }
                _installedSources.value = listOf(InstalledSource(id, metadata, savedName, prefs?.getString("subscription_url", "") ?: ""))
                persistInstalledSources()
                prefs?.edit()?.putString("active_source_id", id)?.apply()
                val loaded = runCatching { kotlinx.coroutines.runBlocking(Dispatchers.IO) { sourceEngine.loadScript(legacy.readText()) } }.getOrDefault(false)
                if (loaded) {
                    _currentPackageInfo.value = metadata
                    _activeSourceId.value = id
                }
            }
        }
    }

    private fun sourceScriptFile(name: String): File? {
        val ctx = context ?: return null
        return File(File(ctx.filesDir, "sources"), name).canonicalFile.takeIf { it.parentFile == File(ctx.filesDir, "sources").canonicalFile }
    }

    private fun persistInstalledSources() {
        val array = JSONArray()
        _installedSources.value.forEach { source ->
            val providers = JSONArray().also { values -> source.packageInfo.sources.forEach(values::put) }
            array.put(JSONObject().put("id", source.id).put("name", source.packageInfo.name).put("version", source.packageInfo.version)
                .put("author", source.packageInfo.author).put("description", source.packageInfo.description).put("providers", providers)
                .put("origin", source.packageInfo.origin.name).put("scriptFile", source.scriptFile).put("subscriptionUrl", source.subscriptionUrl))
        }
        prefs?.edit()?.putString("installed_sources", array.toString())?.apply()
    }

    private fun saveInstalledScript(script: String, info: SourcePackageInfo, url: String = ""): InstalledSource? {
        val ctx = context ?: return null
        val id = java.util.UUID.randomUUID().toString()
        val filename = "$id.js"
        val directory = File(ctx.filesDir, "sources")
        if (!directory.exists() && !directory.mkdirs()) return null
        return runCatching {
            File(directory, filename).writeText(script)
            InstalledSource(id, info, filename, url).also { source ->
                _installedSources.value = _installedSources.value + source
                _activeSourceId.value = id
                persistInstalledSources()
                prefs?.edit()?.putString("active_source_id", id)?.putString("subscription_url", url)?.apply()
            }
        }.getOrNull()
    }

    suspend fun loadScript(
        scriptContent: String,
        packageMetaJson: String? = null,
        origin: SourceOrigin = SourceOrigin.LOCAL,
        subscriptionUrl: String = ""
    ): Boolean {
        lastSourceError = null
        DebugLogStore.add("SOURCE", "开始执行音源脚本（${scriptContent.length} 字符）")
        val success = sourceEngine.loadScript(scriptContent)
        if (!success) {
            lastSourceError = (sourceEngine as? cn.toside.music.nativeapp.data.engine.QuickJsSourceEngine)?.lastLoadError
                ?: "脚本执行失败或未完成音源初始化"
            DebugLogStore.add("SOURCE", "音源脚本加载失败：$lastSourceError")
        }
        if (success) {
            DebugLogStore.add("SOURCE", "音源初始化成功：${sourceEngine.currentSourceName}，平台=${sourceEngine.supportedSources.joinToString()}")
            val header = parseScriptHeader(scriptContent)
            val meta = if (!packageMetaJson.isNullOrBlank()) {
                parsePackageMetadata(packageMetaJson)
            } else {
                SourcePackageInfo(
                    name = header.name.ifBlank {
                        if (sourceEngine.currentSourceName.isNotBlank() && sourceEngine.currentSourceName != "未加载音源") {
                            sourceEngine.currentSourceName
                        } else "自定义音源"
                    },
                    version = header.version.ifBlank { "1.0.0" },
                    author = header.author.ifBlank { "自定义音源" },
                    description = header.description.ifBlank { "用户自定义脚本" },
                    sources = sourceEngine.supportedSources,
                    origin = SourceOrigin.LOCAL
                )
            }
            val packageWithOrigin = meta.copy(origin = origin)
            _currentPackageInfo.value = packageWithOrigin
            urlCache.clear()
            if (saveInstalledScript(scriptContent, packageWithOrigin, subscriptionUrl) == null) {
                lastSourceError = "音源已加载，但无法保存到本地管理列表"
                DebugLogStore.add("SOURCE", lastSourceError!!)
            }
        }
        return success
    }

    /**
     * Download and activate remote sound source subscription via HTTP/HTTPS URL.
     */
    suspend fun fetchAndLoadRemoteScript(url: String): Result<SourcePackageInfo> = withContext(Dispatchers.IO) {
        try {
            val trimmedUrl = url.trim()
            val request = Request.Builder()
                .url(requireHttpUrl(trimmedUrl))
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AuroraMusic/1.0.0")
                .build()

            val body = httpClient.newCall(request).execute().use { response ->
                DebugLogStore.add("SOURCE", "在线音源下载完成：HTTP ${response.code}，content-type=${response.header("Content-Type") ?: "未知"}，bytes=${response.body?.contentLength() ?: -1}")
                check(response.isSuccessful) { "HTTP 请求失败: 状态码 ${response.code}" }
                response.body?.string() ?: ""
            }
            if (body.isBlank()) {
                return@withContext Result.failure(Exception("订阅返回内容为空"))
            }

            var scriptToLoad = body
            var metaJson: String? = null

            // Only interpret an explicit manifest as metadata. Aurora Music subscriptions commonly
            // return JavaScript directly, whose first character may also be `{` (e.g. an IIFE).
            if (body.trimStart().startsWith("{")) {
                val manifest = runCatching { JSONObject(body) }.getOrNull()
                if (manifest != null && manifest.has("url")) {
                    val realJsUrl = manifest.getString("url")
                    val realReq = Request.Builder()
                        .url(requireHttpUrl(realJsUrl))
                        .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AuroraMusic/1.0.0")
                        .build()
                    scriptToLoad = httpClient.newCall(realReq).execute().use { response ->
                        check(response.isSuccessful) { "HTTP 请求失败: 状态码 ${response.code}" }
                        response.body?.string() ?: ""
                    }
                    check(scriptToLoad.isNotBlank()) { "订阅脚本内容为空" }
                    metaJson = body
                } else if (manifest != null && (manifest.has("script") || manifest.has("content"))) {
                    scriptToLoad = manifest.optString("script").ifBlank { manifest.optString("content") }
                    check(scriptToLoad.isNotBlank()) { "订阅清单中的脚本内容为空" }
                    metaJson = body
                }
            }

            val loaded = loadScript(scriptToLoad, metaJson, SourceOrigin.ONLINE, trimmedUrl)
            if (loaded) {
                updateSubscriptionUrl(trimmedUrl)
                val activeId = _activeSourceId.value
                if (activeId != null) {
                    _installedSources.value = _installedSources.value.map { if (it.id == activeId) it.copy(subscriptionUrl = trimmedUrl) else it }
                    persistInstalledSources()
                }
                val meta = _currentPackageInfo.value ?: SourcePackageInfo(
                    name = sourceEngine.currentSourceName,
                    version = "1.0.0",
                    author = "自定义",
                    description = "在线音源",
                    sources = sourceEngine.supportedSources,
                    origin = SourceOrigin.ONLINE
                )
                Result.success(meta)
            } else {
                Result.failure(IllegalStateException(lastSourceError ?: "脚本执行失败或未完成音源初始化"))
            }
        } catch (e: Throwable) {
            DebugLogStore.add("SOURCE", "在线音源下载/解析失败：${e::class.java.simpleName}: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun resolveAudioUrl(source: String, songId: String, quality: String): String? =
        resolveAudioUrl(source, SongItem(id = songId, name = songId, singer = "", source = source), quality)

    suspend fun resolveAudioUrl(source: String, song: SongItem, quality: String): String? {
        // 与音源脚本一致：一次播放只请求一个音质。
        // 音源后端（星海 / vkeys / 安妮）都按 IP 计日额度。旧实现把整条音质链全跑一遍，
        // 再叠加脚本内部 4 个接口回退和 3 层 Java 兜底，单曲最多发出十几次上游请求；
        // 一个 500 首的歌单足以把当天 1 万次配额烧穿，随即连音源脚本一起不可用。
        val primary = pickQuality(song, quality)

        // 同一首歌 + 同一音质的并发请求合并，避免连点/预取把同一请求打多遍。
        val inFlightKey = "$source:${song.id}:$primary"
        inFlight[inFlightKey]?.let { return it.await() }

        val deferred = kotlinx.coroutines.CompletableDeferred<String?>()
        inFlight[inFlightKey] = deferred
        try {
            var result = resolveSingleQuality(source, song, primary)
            // QQ 官方 vkey 兜底（Issue #IL31K2）：音源脚本的 QQ 后端依赖第三方服务，
            // 限流 / 失效时会整段失败；官方 vkey 对非付费曲目仍可取到直链。
            // 放在换源之前，优先保证用户点的是 QQ 曲目就播 QQ 的版本。
            if (result.isNullOrBlank() && source.equals(SourceType.TX.id, ignoreCase = true)) {
                result = resolveQqOfficialUrl(song)
            }
            // 与音源脚本的 allowToggleSource 一致：当前平台取不到链接时，用同一首歌在其它平台的
            // 同名版本继续播（酷狗/QQ/咪咕的第三方通道失效时，靠这一步落到能取链的平台）。
            if (result.isNullOrBlank()) {
                result = toggleToOtherSource(song, primary)
            }
            deferred.complete(result)
            return result
        } catch (error: Throwable) {
            deferred.complete(null)
            throw error
        } finally {
            inFlight.remove(inFlightKey, deferred)
        }
    }

    /**
     * 音源脚本的换源逻辑（`src/core/music/utils.ts` 里的 handleGetOnlineMusicUrl → getOtherSource）：
     * 用「歌名 + 歌手 + 专辑 + 时长」在其余平台搜索同一首歌，每个平台只保留最匹配的一条，
     * 按匹配程度排序后逐个尝试取链。
     */
    suspend fun findOtherSources(song: SongItem): List<SongItem> = withContext(Dispatchers.IO) {
        val keyword = listOf(song.name, song.singer).filter(String::isNotBlank).joinToString(" ").trim()
        if (keyword.isBlank()) return@withContext emptyList()
        val current = song.source.lowercase()
        val targets = SourceType.values().filter { it != SourceType.CUSTOM && it.id != current }
        targets.map { target ->
            async {
                val list = runCatching { searchMusicResult(keyword, target).getOrThrow() }
                    .onFailure { Log.w("SourceRepository", "换源搜索失败 ${target.id}: $keyword", it) }
                    .getOrNull()
                val picked = list?.let { pickToggleCandidate(song, it) }
                DebugLogStore.add(
                    "SOURCE",
                    "换源搜索 ${target.displayName}：返回 ${list?.size ?: -1} 条，匹配 ${picked?.let { "${it.name}/${it.singer}" } ?: "无"}"
                )
                picked
            }
        }.awaitAll().filterNotNull()
            .sortedWith(
                compareByDescending<SongItem> { toggleMatchScore(song, it) }
                    // 匹配度相同时优先实测可用的平台，避免先把请求花在已知失效的通道上。
                    .thenBy { toggleSourcePriority(it.source) }
            )
    }

    /** 换源尝试顺序：酷我/网易官方通道实测最稳，酷狗/QQ 依赖第三方后端，排在后面。 */
    private fun toggleSourcePriority(source: String): Int = when (source.lowercase()) {
        "kw" -> 0
        "wy" -> 1
        "mg" -> 2
        "kg" -> 3
        "tx" -> 4
        else -> 5
    }

    /** 某平台连续 3 次取不到链接就冷却 5 分钟，期间换源直接跳过，减少无效等待。 */
    private fun isPlatformHealthy(source: String): Boolean {
        val state = platformFailures[source] ?: return true
        return state.first < 3 || System.currentTimeMillis() - state.second > PLATFORM_COOLDOWN_MS
    }

    private fun markPlatformFailure(source: String) {
        platformFailures.compute(source) { _, old ->
            val count = (old?.first ?: 0) + 1
            count to System.currentTimeMillis()
        }
    }

    private fun markPlatformSuccess(source: String) {
        platformFailures.remove(source)
    }

    /**
     * 播放失败后再次换源：按平台排除已失败的源，避免重复拿到同一个不可播放的直链。
     */
    suspend fun resolveFromOtherSource(song: SongItem, quality: String, excluded: Set<String>): String? =
        toggleToOtherSource(song, quality, excluded)

    /** 逐个候选源取链，任何一个成功即返回；全失败返回 null。 */
    private suspend fun toggleToOtherSource(
        song: SongItem,
        quality: String,
        excluded: Set<String> = emptySet()
    ): String? {
        val cacheKey = "${song.source}:${song.id}"
        val candidates = toggleCache[cacheKey] ?: runCatching { findOtherSources(song) }
            .onFailure { Log.w("SourceRepository", "换源失败：${song.name}", it) }
            .getOrNull()
            .orEmpty()
            .also { if (it.isNotEmpty()) toggleCache.put(cacheKey, it) }

        if (candidates.isEmpty()) {
            lastToggledSource = null
            return null
        }

        for (candidate in candidates) {
            if (candidate.source in excluded) continue
            if (!isPlatformHealthy(candidate.source)) {
                DebugLogStore.add("SOURCE", "换源跳过 ${candidate.source}（近期连续取链失败）")
                continue
            }
            val targetQuality = pickQuality(candidate, quality)
            val url = runCatching { resolveSingleQuality(candidate.source, candidate, targetQuality) }
                .onFailure { Log.w("SourceRepository", "换源取链异常 ${candidate.source}: ${candidate.name}", it) }
                .getOrNull()
                ?.takeIf { !isUndecodableUrl(it) }
            if (!url.isNullOrBlank()) {
                markPlatformSuccess(candidate.source)
                lastToggledSource = candidate.source
                DebugLogStore.add("SOURCE", "换源成功：${song.name}（${song.source} → ${candidate.source}）")
                return url
            }
            markPlatformFailure(candidate.source)
        }
        lastToggledSource = null
        DebugLogStore.add("SOURCE", "换源失败：${song.name}，${candidates.size} 个候选平台均取不到链接")
        return null
    }

    /**
     * 单平台候选挑选，移植音源脚本 findMusic 的三段匹配：
     * 歌名全等 + 歌手相符 → 歌手全等 + 歌名互含 → 专辑/歌手/歌名同时相符。
     */
    internal fun pickToggleCandidate(song: SongItem, list: List<SongItem>): SongItem? {
        if (list.isEmpty()) return null
        val name = matchKey(song.name)
        val singer = matchKey(sortedSinger(song.singer))
        val album = matchKey(song.album)
        val duration = song.durationMs / 1000
        // 音源脚本用 ±5 秒判定是否同一版本，超出范围的多半是 live/加长版，直接排除。
        val sameLength = list.filter { item ->
            duration <= 0 || item.durationMs <= 0 || kotlin.math.abs(duration - item.durationMs / 1000) <= 5
        }
        if (sameLength.isEmpty()) return null

        fun nameRelated(item: SongItem): Boolean {
            val other = matchKey(item.name)
            return name.isNotBlank() && other.isNotBlank() &&
                (name.contains(other) || other.contains(name)) && sameVersionTag(name, other)
        }
        fun singerRelated(item: SongItem): Boolean {
            val other = matchKey(sortedSinger(item.singer))
            return singer.isNotBlank() && other.isNotBlank() &&
                (singer.contains(other) || other.contains(singer))
        }

        return sameLength.firstOrNull { matchKey(it.name) == name && singerRelated(it) }
            ?: sameLength.firstOrNull { matchKey(sortedSinger(it.singer)) == singer && nameRelated(it) }
            ?: sameLength.firstOrNull {
                album.isNotBlank() && matchKey(it.album) == album && singerRelated(it) && nameRelated(it)
            }
    }

    /** 匹配度打分，仅用于候选排序：歌名 > 时长 > 歌手 > 专辑。 */
    internal fun toggleMatchScore(song: SongItem, candidate: SongItem): Int {
        var score = 0
        if (matchKey(song.name) == matchKey(candidate.name)) score += 8
        if (song.durationMs > 0 && candidate.durationMs > 0 &&
            kotlin.math.abs(song.durationMs / 1000 - candidate.durationMs / 1000) <= 1
        ) score += 4
        if (matchKey(sortedSinger(song.singer)) == matchKey(sortedSinger(candidate.singer))) score += 4
        if (song.album.isNotBlank() && matchKey(song.album) == matchKey(candidate.album)) score += 2
        return score
    }

    /** 去掉空白与标点后再比较，避免「(Live)」「·」「，」这类差异把同一首歌判成不同。 */
    private fun matchKey(value: String): String =
        value.lowercase(Locale.ROOT).replace(MATCH_STRIP_REGEX, "")

    /** 多歌手统一排序后比较，兼容「A、B」与「B/A」两种写法。 */
    private fun sortedSinger(singer: String): String {
        val parts = singer.split(SINGER_SPLIT_REGEX).map(String::trim).filter(String::isNotBlank)
        return if (parts.size > 1) parts.sorted().joinToString("、") else singer.trim()
    }

    /** 伴奏、live、remix 等版本标记必须两边一致，否则宁可不换源。 */
    private fun sameVersionTag(left: String, right: String): Boolean =
        VERSION_TAGS.all { tag -> left.contains(tag) == right.contains(tag) }

    /**
     * QQ 官方 vkey 兜底取链（Issue #IL31K2）。
     *
     * 音源脚本的 QQ 后端（vkeys / ChKSz / 星海）是第三方代理，会限流或关停；
     * 官方 `vkey.GetVkeyServer` 使用匿名 guid 即可为非付费曲目签发直链。付费曲目
     * 返回 104003，这里如实留空、交给换源流程，不缓存、不伪装、不反复重试。
     */
    private suspend fun resolveQqOfficialUrl(song: SongItem): String? = withContext(Dispatchers.IO) {
        val mid = song.meta.songmid.ifBlank { song.id }
        if (mid.isBlank()) return@withContext null
        val data = QqVkeyResolver.buildRequestJson(mid)
        val url = "https://u.y.qq.com/cgi-bin/musicu.fcg?data=${java.net.URLEncoder.encode(data, "UTF-8")}"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", MOBILE_UA)
            .header("Referer", "https://y.qq.com/")
            .build()
        val parsed = runCatching {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    QqVkeyResult(null, "QQ vkey HTTP ${response.code}")
                } else {
                    QqVkeyResolver.parseResponse(response.body?.string().orEmpty())
                }
            }
        }.getOrDefault(QqVkeyResult(null, "QQ vkey 请求异常"))
        if (parsed.url.isNullOrBlank()) {
            DebugLogStore.add("SOURCE", "QQ 官方 vkey 未取到链：${song.name}（${parsed.reason}）")
            null
        } else {
            DebugLogStore.add("SOURCE", "QQ 官方 vkey 取链成功：${song.name}")
            parsed.url
        }
    }

    /** 真正向上游发请求的地方：缓存 → 脚本。脚本失败时按错误性质决定是否降级。 */
    private suspend fun resolveSingleQuality(source: String, song: SongItem, quality: String): String? {
        val cacheKey = "$source:${song.id}:$quality"
        urlCache.get(cacheKey)?.takeIf { !isUndecodableUrl(it) }?.let { return it }
        readCachedUrl(cacheKey)?.takeIf { !isUndecodableUrl(it) }?.let { cached ->
            urlCache.put(cacheKey, cached)
            return cached
        }

        val resolved = runCatching { sourceEngine.resolveUrl(source, song, quality) }
            .onFailure { Log.w("SourceRepository", "sourceEngine.resolveUrl exception", it) }
            .getOrNull()
            ?.takeIf { !isUndecodableUrl(it) }

        if (!resolved.isNullOrBlank()) {
            urlCache.put(cacheKey, resolved)
            writeCachedUrl(cacheKey, resolved)
            Log.i("SourceRepository", "Resolved url for ${song.name} ($source) quality=$quality")
            return resolved
        }

        // 脚本明确拒绝（认证 / 配额 / 版权）时换音质重试毫无意义，只会再烧一次额度。
        val reason = sourceEngine.lastFailureReason
        if (isHardReject(reason)) {
            Log.w("SourceRepository", "音源拒绝（$reason），放弃降级：${song.name}")
            return null
        }

        // 仅当脚本没给出明确拒绝原因（多半是该音质不受支持）时，降一级再试一次。
        if (quality == "128k") return null
        val lowKey = "$source:${song.id}:128k"
        urlCache.get(lowKey)?.takeIf { !isUndecodableUrl(it) }?.let { return it }
        val low = runCatching { sourceEngine.resolveUrl(source, song, "128k") }.getOrNull()
            ?.takeIf { !isUndecodableUrl(it) }
        if (!low.isNullOrBlank()) {
            urlCache.put(lowKey, low)
            writeCachedUrl(lowKey, low)
            Log.i("SourceRepository", "Resolved 128k fallback for ${song.name} ($source)")
        }
        return low
    }

    /** 无账号 / 超额度 / 无版权这类拒绝，换音质不会更好，直接终止。 */
    private fun isHardReject(reason: String?): Boolean {
        if (reason.isNullOrBlank()) return false
        val text = reason.lowercase()
        return HARD_REJECT_MARKERS.any { text.contains(it) }
    }

    /** 本地挑一个最接近的音质，避免为「试探是否支持」白白多发一次上游请求。 */
    private fun pickQuality(song: SongItem, requested: String): String {
        val available = song.meta.qualityHashes.keys.filter { it.isNotBlank() }
        val requestedValue = requested.lowercase()
        // 酷我 hires/flac24bit 返回加密容器 .mflac，与 音源脚本一样最高只取无损 flac 档。
        val capped = if (song.source.equals("kw", ignoreCase = true) && requestedValue in setOf("hires", "flac24bit")) {
            "flac"
        } else requestedValue
        if (available.isEmpty() || capped in available) return capped
        return QUALITY_PREFERENCE.firstOrNull { it in available } ?: capped
    }

    /** 对齐 音源脚本 saveMusicUrl/getMusicUrl：成功解析的链接持久化，接口限流时仍可播放。 */
    private fun readCachedUrl(key: String): String? {
        val raw = urlPrefs?.getString(key, null) ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            val ts = obj.optLong("ts", 0L)
            if (System.currentTimeMillis() - ts > URL_CACHE_TTL_MS) {
                urlPrefs?.edit()?.remove(key)?.apply()
                null
            } else {
                obj.optString("url").takeIf(String::isNotBlank)
            }
        }.getOrNull()
    }

    private fun writeCachedUrl(key: String, url: String) {
        runCatching {
            val obj = JSONObject().put("url", url).put("ts", System.currentTimeMillis())
            urlPrefs?.edit()?.putString(key, obj.toString())?.apply()
        }.onFailure { Log.w("SourceRepository", "writeCachedUrl failed", it) }
    }

    /**
     * 音源脚本 getPlayQuality：按用户设置从高到低依次尝试，只保留歌曲与平台实际具备的音质，
     * 避免高音质接口要求授权时整首歌放不出来。
     */
    /**
     * 识别加密容器链接：酷我/QQ 的 .mflac/.mgg/.mmp3 需专用解密器，
     * 直接交给 MediaPlayer 只会得到 -1004 解码错误。
     */
    internal fun isUndecodableUrl(url: String): Boolean {
        val normalized = url.lowercase()
        // 星海系代理会把真实加密地址放在 url 查询参数里，需要先重组再判断。
        val candidates = listOf(normalized, runCatching { java.net.URLDecoder.decode(normalized, "UTF-8") }.getOrDefault(normalized))
        return candidates.any { text ->
            text.substringBefore('?').let { path ->
                path.endsWith(".mflac") || path.endsWith(".mgg") || path.endsWith(".mmp3")
            } || text.contains(".mflac") || text.contains(".mgg")
        }
    }

    /** 先取音源脚本歌词；脚本无结果时回退到平台公开歌词接口。 */
    suspend fun fetchLyrics(song: SongItem): cn.toside.music.nativeapp.data.engine.LyricResult? {
        val scriptResult = runCatching { sourceEngine.resolveLyric(song.source, song) }
            .onFailure { Log.w("SourceRepository", "resolveLyric exception", it) }
            .getOrNull()
        if (isValidLrc(scriptResult?.lyric)) return scriptResult
        return resolveDirectLyric(song)?.takeIf { isValidLrc(it.lyric) }
    }

    /** 有效歌词必须带 [mm:ss] 时间标签，纯文本提示或错误串不算。 */
    private fun isValidLrc(lyric: String?): Boolean =
        !lyric.isNullOrBlank() && Regex("\\[\\d{1,2}:\\d{2}").containsMatchIn(lyric)

    /** 各平台内置歌词接口，覆盖无音源脚本或脚本未返回歌词的场景。 */
    private suspend fun resolveDirectLyric(song: SongItem): cn.toside.music.nativeapp.data.engine.LyricResult? =
        withContext(Dispatchers.IO) {
            val platformResult = runCatching {
                when (song.source.lowercase()) {
                    "wy" -> fetchNeteaseLyric(song.id)
                    "kw" -> fetchKuwoLyric(song.id, song.name, song.singer)
                    "kg" -> fetchKugouLyric(song.id, song.name, song.singer, song.durationMs)
                    "tx" -> fetchQqLyric(song.meta.songmid.ifBlank { song.id })
                    "mg" -> fetchMiguLyric(song.meta.copyrightId.ifBlank { song.id }
                        .ifBlank { song.id })
                    else -> null
                }
            }.onFailure { Log.w("SourceRepository", "resolveDirectLyric failed for ${song.source}/${song.id}", it) }
                .getOrNull()
            if (isValidLrc(platformResult?.lyric)) return@withContext platformResult

            // 跨平台兜底：酷狗歌词库覆盖全曲库，按「歌手 - 歌名」搜索命中率最高，
            // 平台自有歌词接口失效（如酷我 antiserver/移动端接口被限流）时仍能出词。
            if (song.source.lowercase() != "kg") {
                runCatching { fetchKugouLyric("", song.name, song.singer, song.durationMs) }
                    .onFailure { Log.w("SourceRepository", "酷狗歌词兜底失败：${song.name}", it) }
                    .getOrNull()
                    ?.takeIf { isValidLrc(it.lyric) }
                    ?.let { return@withContext it }
            }
            null
        }

    /**
     * Fetch real online music search results across platforms.
     */
    suspend fun searchMusic(query: String, source: SourceType = SourceType.KW): List<SongItem> =
        searchMusicResult(query, source).getOrDefault(emptyList())

    suspend fun searchMusicResult(query: String, source: SourceType = SourceType.KW): Result<List<SongItem>> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext Result.success(emptyList())
        val request = buildSearchRequest(query, source)
            ?: return@withContext Result.failure(IllegalArgumentException("暂不支持 ${source.displayName} 搜索"))
        guardSearchResult("Search", query) {
            val songs = httpClient.newCall(request).execute().use { response ->
                check(response.isSuccessful) { "搜索请求失败：HTTP ${response.code}" }
                val json = response.body?.string() ?: error("搜索响应为空")
                parseSearchResponse(json, source)
            }
            Result.success(songs)
        }
    }

    /**
     * 歌单搜索：与 [searchMusicResult] 同构，按平台返回歌单列表。
     * 接口与字段见 docs/features/11-playlist-search.md。
     */
    suspend fun searchPlaylistResult(
        query: String,
        source: SourceType = SourceType.KW
    ): Result<List<PlaylistRecommendation>> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext Result.success(emptyList())
        val request = buildPlaylistSearchRequest(query, source)
            ?: return@withContext Result.failure(IllegalArgumentException("暂不支持 ${source.displayName} 歌单搜索"))
        guardSearchResult("Playlist search", query) {
            val playlists = httpClient.newCall(request).execute().use { response ->
                check(response.isSuccessful) { "歌单搜索失败：HTTP ${response.code}" }
                val json = response.body?.string() ?: error("歌单搜索响应为空")
                parsePlaylistSearchResponse(json, source)
            }
            Result.success(playlists)
        }
    }

    /**
     * 歌手搜索：与单曲 / 歌单搜索同构，按平台返回歌手列表（docs/features/18-artist-search.md）。
     */
    suspend fun searchArtistResult(
        query: String,
        source: SourceType = SourceType.KW
    ): Result<List<ArtistItem>> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext Result.success(emptyList())
        val request = buildArtistSearchRequest(query, source)
            ?: return@withContext Result.failure(IllegalArgumentException("暂不支持 ${source.displayName} 歌手搜索"))
        guardSearchResult("Artist search", query) {
            val artists = httpClient.newCall(request).execute().use { response ->
                check(response.isSuccessful) { "歌手搜索失败：HTTP ${response.code}" }
                val json = response.body?.string() ?: error("歌手搜索响应为空")
                parseArtistSearchResponse(json, source)
            }
            Result.success(artists)
        }
    }

    internal fun buildArtistSearchUrl(query: String, source: SourceType): okhttp3.HttpUrl? = when (source) {
        SourceType.WY -> "https://music.163.com/api/search/get/web".toHttpUrl().newBuilder()
            .addQueryParameter("s", query)
            .addQueryParameter("type", "100")
            .addQueryParameter("offset", "0")
            .addQueryParameter("total", "true")
            .addQueryParameter("limit", "30")
            .build()
        SourceType.KW -> "http://search.kuwo.cn/r.s".toHttpUrl().newBuilder()
            .addQueryParameter("all", query)
            .addQueryParameter("ft", "artist")
            .addQueryParameter("itemset", "web_2013")
            .addQueryParameter("client", "kt")
            .addQueryParameter("pn", "0")
            .addQueryParameter("rn", "30")
            .addQueryParameter("rformat", "json")
            .addQueryParameter("encoding", "utf8")
            .build()
        SourceType.KG -> "http://mobilecdn.kugou.com/api/v3/search/singer".toHttpUrl().newBuilder()
            .addQueryParameter("keyword", query)
            .addQueryParameter("page", "1")
            .addQueryParameter("pagesize", "30")
            .addQueryParameter("showtype", "1")
            .build()
        SourceType.TX -> "https://u.y.qq.com/cgi-bin/musics.fcg".toHttpUrl()
        SourceType.MG -> "https://jadeite.migu.cn/music_search/v3/search/searchAll".toHttpUrl().newBuilder()
            .addQueryParameter("isCorrect", "0")
            .addQueryParameter("isCopyright", "1")
            .addQueryParameter(
                "searchSwitch",
                "{\"singer\":1,\"song\":0,\"album\":0,\"songlist\":0,\"tagSong\":0,\"mvSong\":0,\"bestShow\":0,\"lyricSong\":0}"
            )
            .addQueryParameter("pageSize", "30")
            .addQueryParameter("text", query)
            .addQueryParameter("pageNo", "1")
            .addQueryParameter("sort", "0")
            .addQueryParameter("sid", "USS")
            .build()
        else -> null
    }

    internal fun buildArtistSearchRequest(query: String, source: SourceType): Request? {
        val baseUrl = buildArtistSearchUrl(query, source) ?: return null
        return when (source) {
            SourceType.TX -> {
                val body = JSONObject().apply {
                    put("comm", UnofficialSearchAuth.qqComm())
                    put("music.search.SearchCgiService", JSONObject().apply {
                        put("module", "music.search.SearchCgiService")
                        put("method", "DoSearchForQQMusicDesktop")
                        put("param", JSONObject().apply {
                            put("grp", 1)
                            put("num_per_page", 30)
                            put("page_num", 1)
                            put("query", query)
                            put("remoteplace", "txt.newclient.top")
                            put("search_type", 1)
                            put(
                                "searchid",
                                java.util.UUID.randomUUID().toString().replace("-", "").uppercase(Locale.US) +
                                    (0..99999).random().toString().padStart(5, '0')
                            )
                        })
                    })
                }.toString()
                val sign = AuroraCrypto.zzcSign(body)
                val url = baseUrl.newBuilder().addQueryParameter("sign", sign).build()
                Request.Builder().url(url)
                    .header("User-Agent", UnofficialSearchAuth.QQ_USER_AGENT)
                    .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
            }
            SourceType.MG -> {
                val timestamp = System.currentTimeMillis().toString()
                val deviceId = UnofficialSearchAuth.MG_DEVICE_ID
                val sign = md5Hex(
                    query + UnofficialSearchAuth.MG_SIGN_SALT_HEAD +
                        UnofficialSearchAuth.MG_SIGN_SALT_TAIL + deviceId + timestamp
                )
                Request.Builder().url(baseUrl)
                    .header("uiVersion", UnofficialSearchAuth.MG_UI_VERSION)
                    .header("deviceId", deviceId)
                    .header("timestamp", timestamp)
                    .header("sign", sign)
                    .header("channel", UnofficialSearchAuth.MG_CHANNEL)
                    .header("User-Agent", UnofficialSearchAuth.MG_USER_AGENT)
                    .build()
            }
            SourceType.KG -> Request.Builder().url(baseUrl)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AuroraMusic/1.0.0")
                .build()
            else -> Request.Builder().url(baseUrl)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .header("Referer", if (source == SourceType.WY) "https://music.163.com/" else "https://www.kuwo.cn/")
                .build()
        }
    }

    /** 歌手搜索响应必须能解析成 JSON；解析失败与「没有结果」分开报错。 */
    private fun artistSearchJson(json: String, source: SourceType): JSONObject =
        try {
            JSONObject(json)
        } catch (e: Exception) {
            throw IllegalStateException("歌手搜索解析失败（${source.displayName}）：响应不是合法 JSON", e)
        }

    private fun malformedArtistSearch(source: SourceType, reason: String): Nothing =
        throw IllegalStateException("歌手搜索解析失败（${source.displayName}）：$reason")

    /**
     * 解析五平台歌手搜索响应（docs/features/18-artist-search.md）。
     * 契约与单曲 / 歌单搜索一致：非法 JSON、缺容器、平台错误码都抛 [IllegalStateException]。
     */
    internal fun parseArtistSearchResponse(json: String, source: SourceType): List<ArtistItem> {
        val results = mutableListOf<ArtistItem>()
        try {
            when (source) {
                SourceType.WY -> {
                    val obj = artistSearchJson(json, source)
                    val code = obj.optInt("code", 200)
                    if (code != 200) malformedArtistSearch(source, "code=$code")
                    val arr = obj.optJSONObject("result")?.optJSONArray("artists")
                        ?: malformedArtistSearch(source, "缺少 result.artists")
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val id = item.optString("id")
                        val name = item.optString("name")
                        if (id.isBlank() || name.isBlank()) continue
                        results.add(
                            ArtistItem(
                                id = id,
                                name = name,
                                picUrl = item.optString("picUrl"),
                                songCount = item.optInt("musicSize", 0),
                                albumCount = item.optInt("albumSize", 0),
                                source = source,
                                alias = jsonArrayText(item.optJSONArray("alias"))
                            )
                        )
                    }
                }
                SourceType.KW -> {
                    val cleaned = if (json.trimStart().startsWith("{")) json
                    else json.substringAfter("='").substringBefore("';")
                    val obj = artistSearchJson(cleaned, source)
                    val arr = obj.optJSONArray("abslist")
                        ?: malformedArtistSearch(source, "缺少 abslist")
                    val basePic = obj.optString("BASEPICPATH").ifBlank { "http://img1.kuwo.cn/star/starheads/" }
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val id = item.optString("ARTISTID").ifBlank { item.optString("DC_TARGETID") }
                        val name = item.optString("ARTIST")
                        if (id.isBlank() || name.isBlank()) continue
                        val picPath = item.optString("PICPATH")
                        results.add(
                            ArtistItem(
                                id = id,
                                name = name,
                                picUrl = if (picPath.isBlank()) "" else (basePic.trimEnd('/') + "/" + picPath.trimStart('/'))
                                    .replace("http://", "https://"),
                                songCount = item.optString("SONGNUM").toIntOrNull() ?: 0,
                                albumCount = item.optString("ALBUMNUM").toIntOrNull() ?: 0,
                                source = source,
                                alias = item.optString("desc").take(60)
                            )
                        )
                    }
                }
                SourceType.KG -> {
                    val obj = artistSearchJson(json, source)
                    val status = obj.optInt("status", -1)
                    if (status != 1) malformedArtistSearch(source, "status=$status")
                    val arr = obj.optJSONArray("data")
                        ?: malformedArtistSearch(source, "缺少 data")
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val id = item.optString("singerid")
                        val name = item.optString("singername")
                        if (id.isBlank() || name.isBlank()) continue
                        results.add(
                            ArtistItem(
                                id = id,
                                name = name,
                                picUrl = "",
                                songCount = 0,
                                albumCount = 0,
                                source = source
                            )
                        )
                    }
                }
                SourceType.TX -> {
                    val obj = artistSearchJson(json, source)
                    val code = obj.optInt("code", 0)
                    if (code != 0) malformedArtistSearch(source, "code=$code")
                    val service = obj.optJSONObject("music.search.SearchCgiService")
                        ?: malformedArtistSearch(source, "缺少 music.search.SearchCgiService")
                    val serviceCode = service.optInt("code", -1)
                    if (serviceCode != 0) malformedArtistSearch(source, "service.code=$serviceCode")
                    val arr = service.optJSONObject("data")?.optJSONObject("body")
                        ?.optJSONObject("singer")?.optJSONArray("list")
                        ?: malformedArtistSearch(source, "缺少 data.body.singer.list")
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val id = item.optString("singerID").ifBlank { item.optString("singerMID") }
                        val name = item.optString("singerName")
                        if (id.isBlank() || name.isBlank()) continue
                        results.add(
                            ArtistItem(
                                id = id,
                                name = name,
                                picUrl = item.optString("singerPic").replace("http://", "https://"),
                                songCount = item.optInt("songNum", 0),
                                albumCount = item.optInt("albumNum", 0),
                                source = source
                            )
                        )
                    }
                }
                SourceType.MG -> {
                    val obj = artistSearchJson(json, source)
                    val code = obj.optString("code")
                    if (code != "000000") malformedArtistSearch(source, "code=$code")
                    val arr = obj.optJSONObject("singerResultData")?.optJSONArray("result")
                        ?: malformedArtistSearch(source, "缺少 singerResultData.result")
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val id = item.optString("id")
                        val name = item.optString("name")
                        if (id.isBlank() || name.isBlank()) continue
                        results.add(
                            ArtistItem(
                                id = id,
                                name = name,
                                picUrl = miguArtistPic(item.optJSONArray("singerPicUrl")),
                                songCount = item.optString("songCount").toIntOrNull() ?: 0,
                                albumCount = item.optString("albumCount").toIntOrNull() ?: 0,
                                source = source
                            )
                        )
                    }
                }
                SourceType.CUSTOM -> Unit
            }
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            throw IllegalStateException("歌手搜索解析失败（${source.displayName}）：${e.message.orEmpty()}", e)
        }
        return results
            .map {
                it.copy(
                    name = decodeDisplayText(it.name),
                    alias = decodeDisplayText(it.alias).trim()
                )
            }
            // 各平台返回顺序本身含相关度；有曲目数的平台再按曲目数降序强调「热度」，
            // 酷狗全部为 0，稳定排序保留平台原顺序。
            .sortedByDescending { it.songCount }
    }

    private fun jsonArrayText(array: JSONArray?): String {
        if (array == null) return ""
        return (0 until array.length())
            .mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
            .joinToString(" / ")
    }

    /** 咪咕歌手头像是多尺寸数组，优先取 01 号小图，没有则取第一张。 */
    private fun miguArtistPic(array: JSONArray?): String {
        if (array == null) return ""
        var fallback = ""
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val img = item.optString("img")
            if (img.isBlank()) continue
            if (fallback.isBlank()) fallback = img
            if (item.optString("imgSizeType") == "01") return img
        }
        return fallback
    }

    internal fun buildPlaylistSearchUrl(query: String, source: SourceType): okhttp3.HttpUrl? = when (source) {
        SourceType.WY -> "https://music.163.com/api/search/get/web".toHttpUrl().newBuilder()
            .addQueryParameter("s", query)
            .addQueryParameter("type", "1000")
            .addQueryParameter("offset", "0")
            .addQueryParameter("limit", "30")
            .addQueryParameter("total", "true")
            .build()
        SourceType.KW -> "http://search.kuwo.cn/r.s".toHttpUrl().newBuilder()
            .addQueryParameter("all", query)
            .addQueryParameter("ft", "playlist")
            .addQueryParameter("itemset", "web_2013")
            .addQueryParameter("client", "kt")
            .addQueryParameter("pn", "0")
            .addQueryParameter("rn", "30")
            .addQueryParameter("rformat", "json")
            .addQueryParameter("encoding", "utf8")
            .build()
        SourceType.KG -> "http://mobilecdn.kugou.com/api/v3/search/special".toHttpUrl().newBuilder()
            .addQueryParameter("keyword", query)
            .addQueryParameter("page", "1")
            .addQueryParameter("pagesize", "30")
            .addQueryParameter("showtype", "10")
            .addQueryParameter("plat", "0")
            .build()
        SourceType.TX -> "https://u.y.qq.com/cgi-bin/musics.fcg".toHttpUrl()
        SourceType.MG -> "https://jadeite.migu.cn/music_search/v3/search/searchAll".toHttpUrl().newBuilder()
            .addQueryParameter("isCorrect", "0")
            .addQueryParameter("isCopyright", "1")
            .addQueryParameter(
                "searchSwitch",
                "{\"songlist\":1,\"song\":0,\"album\":0,\"singer\":0,\"tagSong\":0,\"mvSong\":0,\"bestShow\":0,\"lyricSong\":0}"
            )
            .addQueryParameter("pageSize", "30")
            .addQueryParameter("text", query)
            .addQueryParameter("pageNo", "1")
            .addQueryParameter("sort", "0")
            .addQueryParameter("sid", "USS")
            .build()
        else -> null
    }

    internal fun buildPlaylistSearchRequest(query: String, source: SourceType): Request? {
        val baseUrl = buildPlaylistSearchUrl(query, source) ?: return null
        return when (source) {
            SourceType.TX -> {
                val body = JSONObject().apply {
                    put("comm", UnofficialSearchAuth.qqComm())
                    put("music.search.SearchCgiService", JSONObject().apply {
                        put("module", "music.search.SearchCgiService")
                        put("method", "DoSearchForQQMusicDesktop")
                        put("param", JSONObject().apply {
                            put("grp", 1)
                            put("num_per_page", 30)
                            put("page_num", 1)
                            put("query", query)
                            put("remoteplace", "txt.newclient.top")
                            put("search_type", 3)
                            put(
                                "searchid",
                                java.util.UUID.randomUUID().toString().replace("-", "").uppercase(Locale.US) +
                                    (0..99999).random().toString().padStart(5, '0')
                            )
                        })
                    })
                }.toString()
                val sign = AuroraCrypto.zzcSign(body)
                val url = baseUrl.newBuilder().addQueryParameter("sign", sign).build()
                Request.Builder().url(url)
                    .header("User-Agent", UnofficialSearchAuth.QQ_USER_AGENT)
                    .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
            }
            SourceType.MG -> {
                val timestamp = System.currentTimeMillis().toString()
                val deviceId = UnofficialSearchAuth.MG_DEVICE_ID
                val sign = md5Hex(
                    query + UnofficialSearchAuth.MG_SIGN_SALT_HEAD +
                        UnofficialSearchAuth.MG_SIGN_SALT_TAIL + deviceId + timestamp
                )
                Request.Builder().url(baseUrl)
                    .header("uiVersion", UnofficialSearchAuth.MG_UI_VERSION)
                    .header("deviceId", deviceId)
                    .header("timestamp", timestamp)
                    .header("sign", sign)
                    .header("channel", UnofficialSearchAuth.MG_CHANNEL)
                    .header(
                        "User-Agent",
                        UnofficialSearchAuth.MG_USER_AGENT
                    )
                    .build()
            }
            SourceType.KG -> Request.Builder().url(baseUrl)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AuroraMusic/1.0.0")
                .build()
            else -> Request.Builder().url(baseUrl)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .header("Referer", if (source == SourceType.WY) "https://music.163.com/" else "https://www.kuwo.cn/")
                .build()
        }
    }

    /**
     * 解析歌单搜索响应。
     *
     * 契约：**结构不认识、平台返回错误码、响应不是 JSON 都要抛 [IllegalStateException]**，
     * 只有「响应结构正确、平台确实没有歌单」才返回空列表。
     * 两者若混为一谈，UI 只能显示「未检索到相关歌单」，用户会以为关键词没命中，
     * 平台改版或风控时也查不到任何线索。
     */
    /** 解析平台响应；不是合法 JSON 时立刻失败，避免被当成「没有歌单」。 */
    private fun playlistSearchJson(json: String, source: SourceType): JSONObject =
        try {
            JSONObject(json)
        } catch (e: Exception) {
            throw IllegalStateException("歌单搜索解析失败（${source.displayName}）：响应不是合法 JSON", e)
        }

    /** 结构不认识或平台返回错误码：抛给上层转成「搜索失败」，不伪装成空结果。 */
    private fun malformedPlaylistSearch(source: SourceType, reason: String): Nothing =
        throw IllegalStateException("歌单搜索解析失败（${source.displayName}）：$reason")

    internal fun parsePlaylistSearchResponse(json: String, source: SourceType): List<PlaylistRecommendation> {
        val results = mutableListOf<PlaylistRecommendation>()
        try {
            when (source) {
                SourceType.WY -> {
                    val arr = playlistSearchJson(json, source)
                        .optJSONObject("result")?.optJSONArray("playlists")
                        ?: malformedPlaylistSearch(source, "缺少 result.playlists")
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val id = item.optString("id")
                        val name = item.optString("name")
                        if (id.isBlank() || name.isBlank()) continue
                        results.add(
                            PlaylistRecommendation(
                                id = id,
                                name = name,
                                description = item.optString("description"),
                                coverUrl = item.optString("coverImgUrl"),
                                playCount = item.optLong("playCount", 0L),
                                source = source,
                                songCount = item.optInt("trackCount", 0),
                                creatorName = item.optJSONObject("creator")?.optString("nickname").orEmpty()
                            )
                        )
                    }
                }
                SourceType.KW -> {
                    val cleaned = if (json.trimStart().startsWith("{")) json
                    else json.substringAfter("='").substringBefore("';")
                    val arr = playlistSearchJson(cleaned, source).optJSONArray("abslist")
                        ?: malformedPlaylistSearch(source, "缺少 abslist")
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val id = item.optString("playlistid").ifBlank { item.optString("DC_TARGETID") }
                        val name = item.optString("name")
                        if (id.isBlank() || name.isBlank()) continue
                        results.add(
                            PlaylistRecommendation(
                                id = id,
                                name = name,
                                description = item.optString("intro"),
                                coverUrl = item.optString("pic").ifBlank { item.optString("hts_pic") },
                                playCount = item.optString("playcnt").toLongOrNull() ?: 0L,
                                source = source,
                                songCount = item.optString("songnum").toIntOrNull() ?: 0,
                                creatorName = item.optString("nickname")
                            )
                        )
                    }
                }
                SourceType.KG -> {
                    val obj = playlistSearchJson(json, source)
                    val status = obj.optInt("status", -1)
                    if (status != 1) malformedPlaylistSearch(source, "status=$status")
                    val arr = obj.optJSONObject("data")?.optJSONArray("info")
                        ?: malformedPlaylistSearch(source, "缺少 data.info")
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val id = item.optString("specialid")
                        val name = item.optString("specialname")
                        if (id.isBlank() || name.isBlank()) continue
                        results.add(
                            PlaylistRecommendation(
                                id = id,
                                name = name,
                                description = item.optString("intro"),
                                coverUrl = item.optString("imgurl").replace("{size}", "400"),
                                playCount = item.optLong("playcount", 0L),
                                source = source,
                                songCount = item.optInt("songcount", 0),
                                creatorName = item.optString("nickname")
                            )
                        )
                    }
                }
                SourceType.TX -> {
                    val obj = playlistSearchJson(json, source)
                    // 顶层 code 在部分镜像响应里缺失，只以 SearchCgiService.code 判定成败。
                    val service = obj.optJSONObject("music.search.SearchCgiService")
                        ?: malformedPlaylistSearch(source, "缺少 SearchCgiService 节点")
                    val code = service.optInt("code", -1)
                    if (code != 0) malformedPlaylistSearch(source, "SearchCgiService.code=$code")
                    val arr = service.optJSONObject("data")?.optJSONObject("body")
                        ?.optJSONObject("songlist")?.optJSONArray("list")
                        ?: malformedPlaylistSearch(source, "缺少 data.body.songlist.list")
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val id = item.optString("dissid")
                        val name = item.optString("dissname")
                        if (id.isBlank() || name.isBlank()) continue
                        results.add(
                            PlaylistRecommendation(
                                id = id,
                                name = name,
                                description = item.optString("introduction"),
                                coverUrl = item.optString("imgurl"),
                                playCount = item.optLong("listennum", 0L),
                                source = source,
                                songCount = item.optInt("song_count", 0),
                                creatorName = item.optJSONObject("creator")?.optString("name").orEmpty()
                            )
                        )
                    }
                }
                SourceType.MG -> {
                    val obj = playlistSearchJson(json, source)
                    val code = obj.optString("code")
                    if (code != "000000") malformedPlaylistSearch(source, "code=$code")
                    val arr = obj.optJSONObject("songListResultData")?.optJSONArray("result")
                        ?: malformedPlaylistSearch(source, "缺少 songListResultData.result")
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val id = item.optString("id")
                        val name = item.optString("name")
                        if (id.isBlank() || name.isBlank()) continue
                        results.add(
                            PlaylistRecommendation(
                                id = id,
                                name = name,
                                description = item.optString("intro"),
                                coverUrl = item.optString("musicListPicUrl"),
                                playCount = item.optString("playNum").toLongOrNull() ?: 0L,
                                source = source,
                                songCount = item.optString("musicNum").toIntOrNull() ?: 0,
                                creatorName = item.optString("userName")
                            )
                        )
                    }
                }
                else -> return emptyList()
            }
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            throw IllegalStateException("歌单搜索解析失败（${source.displayName}）：${e.message.orEmpty()}", e)
        }
        // 各平台歌单名/创建者/简介里都夹带 HTML 实体（酷我 &nbsp;、&amp; 最常见），统一转纯文本再交给 UI。
        return results.map {
            it.copy(
                name = decodeEntities(it.name),
                description = decodeEntities(it.description),
                creatorName = decodeEntities(it.creatorName)
            )
        }
    }

    /**
     * Fetch real leaderboard songs for the active platform.
     */
    suspend fun fetchLeaderboard(source: SourceType = SourceType.KW): List<SongItem> =
        fetchLeaderboardResult(source).getOrDefault(emptyList())

    suspend fun fetchLeaderboardResult(source: SourceType = SourceType.KW): Result<List<SongItem>> =
        searchMusicResult("热歌", source)

    /**
     * 搜索页「热门榜单」拉取（Issue #IL34ID，docs/features/19-search-hot-charts.md）。
     * 网易 / QQ / 酷狗 / 酷我走平台榜单接口；咪咕暂无已核实榜单接口，用 `search:<关键词>` 搜索兜底。
     */
    suspend fun fetchHotChartResult(chart: HotChart): Result<List<SongItem>> = withContext(Dispatchers.IO) {
        if (chart.source == SourceType.CUSTOM) {
            return@withContext Result.failure(IllegalArgumentException("自定义音源暂不提供热门榜单"))
        }
        if (chart.id.startsWith("search:")) {
            return@withContext searchMusicResult(chart.id.removePrefix("search:"), chart.source)
        }
        guardSearchResult("Hot chart", chart.title) {
            val songs = when (chart.source) {
                SourceType.WY -> fetchNeteasePlaylist(chart.id).songs
                SourceType.TX -> {
                    val url = "https://c.y.qq.com/v8/fcg-bin/fcg_v8_toplist_cp.fcg" +
                        "?topid=${chart.id}&format=json&page=detail&song_begin=0&song_num=30&tpl=3&platform=yqq.json"
                    val request = Request.Builder().url(url)
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                        .header("Referer", "https://y.qq.com/")
                        .build()
                    httpClient.newCall(request).execute().use { response ->
                        check(response.isSuccessful) { "热门榜单请求失败：HTTP ${response.code}" }
                        parseQqChartResponse(response.body?.string() ?: error("热门榜单响应为空"))
                    }
                }
                SourceType.KG -> {
                    val url = "http://mobilecdn.kugou.com/api/v3/rank/song?rankid=${chart.id}" +
                        "&page=1&pagesize=30&version=9108"
                    val request = Request.Builder().url(url)
                        .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AuroraMusic/1.0.0")
                        .build()
                    httpClient.newCall(request).execute().use { response ->
                        check(response.isSuccessful) { "热门榜单请求失败：HTTP ${response.code}" }
                        parseKugouChartResponse(response.body?.string() ?: error("热门榜单响应为空"))
                    }
                }
                SourceType.KW -> {
                    val url = "http://wapi.kuwo.cn/api/www/bang/bang/musicList?bangId=${chart.id}&pn=1&rn=30"
                    val request = Request.Builder().url(url)
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                        .header("Referer", "https://www.kuwo.cn/")
                        .header("csrf", "x")
                        .build()
                    httpClient.newCall(request).execute().use { response ->
                        check(response.isSuccessful) { "热门榜单请求失败：HTTP ${response.code}" }
                        parseKuwoChartResponse(response.body?.string() ?: error("热门榜单响应为空"))
                    }
                }
                else -> emptyList()
            }
            check(songs.isNotEmpty()) { "${chart.source.displayName}「${chart.title}」暂无歌曲" }
            Result.success(songs)
        }
    }

    private fun chartJson(json: String): JSONObject =
        try {
            JSONObject(json)
        } catch (e: Exception) {
            throw IllegalStateException("热门榜单解析失败：响应不是合法 JSON", e)
        }

    private fun malformedChart(reason: String): Nothing =
        throw IllegalStateException("热门榜单解析失败：$reason")

    /** QQ 榜单：fgc_v8_toplist_cp.fcg 的 songlist[].data。 */
    internal fun parseQqChartResponse(json: String): List<SongItem> {
        val obj = chartJson(json)
        val code = obj.optInt("code", -1)
        if (code != 0) malformedChart("code=$code")
        val arr = obj.optJSONArray("songlist") ?: malformedChart("缺少 songlist")
        val results = mutableListOf<SongItem>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i)?.optJSONObject("data") ?: continue
            val mid = item.optString("songmid").ifBlank { item.optString("mid") }
            val id = item.optString("songid").ifBlank { mid }
            val name = item.optString("songname").ifBlank { item.optString("title") }
            if (id.isBlank() || name.isBlank()) continue
            val album = item.optString("albumname")
            val albumMid = item.optString("albummid")
            results.add(
                SongItem(
                    id = id,
                    name = name,
                    singer = decodeDisplayText(firstArrayName(item.optJSONArray("singer"))),
                    album = album,
                    durationMs = normalizeDurationMs(item.optLong("interval", 0L)),
                    picUrl = qqAlbumCover(albumMid),
                    source = SourceType.TX.id,
                    meta = SongMeta(
                        songmid = mid,
                        strMediaMid = item.optString("strMediaMid").ifBlank { mid },
                        albumName = album,
                        albumId = albumMid
                    )
                )
            )
        }
        return results
    }

    /** 酷狗榜单：rank/song 的 data.info，filename 形如「歌手 - 歌名」。 */
    internal fun parseKugouChartResponse(json: String): List<SongItem> {
        val obj = chartJson(json)
        val status = obj.optInt("status", -1)
        if (status != 1) malformedChart("status=$status")
        val arr = obj.optJSONObject("data")?.optJSONArray("info")
            ?: malformedChart("缺少 data.info")
        val results = mutableListOf<SongItem>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val filename = item.optString("filename")
            val hash = item.optString("hash", item.optString("Hash"))
            if (filename.isBlank() && hash.isBlank()) continue
            val parts = filename.split(" - ", limit = 2)
            val singer = if (parts.size == 2) parts[0] else "未知歌手"
            val name = if (parts.size == 2) parts[1] else filename
            val album = item.optString("album_name").ifBlank { item.optString("remark") }
            val qualityHashes = mapOf(
                "128k" to hash,
                "320k" to item.optString("320hash"),
                "flac" to item.optString("sqhash")
            ).filterValues(String::isNotBlank)
            results.add(
                SongItem(
                    id = item.optString("audio_id").ifBlank { hash },
                    name = name,
                    singer = singer,
                    album = album,
                    durationMs = normalizeDurationMs(item.optLong("duration", 0L)),
                    picUrl = item.optString("album_sizable_cover").replace("{size}", "400")
                        .takeIf(String::isNotBlank),
                    source = SourceType.KG.id,
                    meta = SongMeta(
                        hash = hash,
                        albumId = item.optString("album_id"),
                        albumName = album,
                        qualityHashes = qualityHashes
                    )
                )
            )
        }
        return results
    }

    /** 酷我榜单：bang/musicList 的 data.musicList。 */
    internal fun parseKuwoChartResponse(json: String): List<SongItem> {
        val obj = chartJson(json)
        val code = obj.optInt("code", -1)
        if (code != 200) malformedChart("code=$code")
        val arr = obj.optJSONObject("data")?.optJSONArray("musicList")
            ?: malformedChart("缺少 data.musicList")
        val results = mutableListOf<SongItem>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val id = item.optString("rid").ifBlank { item.optString("musicrid").removePrefix("MUSIC_") }
            val name = item.optString("name")
            if (id.isBlank() || name.isBlank()) continue
            results.add(
                SongItem(
                    id = id,
                    name = name,
                    singer = decodeDisplayText(item.optString("artist", "未知歌手")),
                    album = item.optString("album"),
                    durationMs = normalizeDurationMs(item.optLong("duration", 0L)),
                    picUrl = item.optString("albumpic").ifBlank { item.optString("pic") }
                        .takeIf(String::isNotBlank),
                    source = SourceType.KW.id
                )
            )
        }
        return results
    }

    suspend fun openPlaylist(
        source: SourceType,
        linkOrId: String,
        seed: PlaylistRecommendation? = null
    ): Result<OpenedPlaylist> = withContext(Dispatchers.IO) {
        try {
            val value = linkOrId.trim()
            require(value.isNotEmpty()) { "请输入歌单链接或 ID" }
            val id = extractPlaylistId(source, value)
            val result = when (source) {
                SourceType.KW -> fetchKuwoPlaylist(id)
                SourceType.KG -> fetchKugouPlaylist(id)
                SourceType.TX -> fetchQqPlaylist(id)
                SourceType.WY -> fetchNeteasePlaylist(id)
                SourceType.MG -> fetchMiguPlaylist(id)
                SourceType.CUSTOM -> return@withContext Result.failure(IllegalArgumentException("自定义音源暂不提供歌单详情"))
            }
            if (result.songs.isEmpty()) {
                Result.failure(IllegalStateException("歌单已打开，但平台没有返回歌曲"))
            } else {
                val merged = mergePlaylistSeed(result, seed)
                // 各平台 fetcher 拿不到规整后的 ID，统一在这里补：收藏歌单要用它重新打开。
                val withId = merged.copy(id = id)
                Result.success(
                    if (withId.title.isBlank()) {
                        withId.copy(title = "${source.displayName}歌单 $id")
                    } else {
                        withId
                    }
                )
            }
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    private fun mergePlaylistSeed(detail: OpenedPlaylist, seed: PlaylistRecommendation?): OpenedPlaylist {
        if (seed == null) return detail
        return detail.copy(
            title = detail.title.ifBlank { seed.name },
            coverUrl = detail.coverUrl.ifBlank { seed.coverUrl },
            description = detail.description.ifBlank { seed.description },
            playCount = if (detail.playCount > 0L) detail.playCount else seed.playCount
        )
    }

    /** QQ 专辑封面固定由专辑 mid 拼出，没有 mid 就不猜，交给占位图。 */
    private fun qqAlbumCover(albumMid: String): String? =
        albumMid.takeIf(String::isNotBlank)?.let { "https://y.qq.com/music/photo_new/T002R300x300M000$it.jpg" }

    /** 平台简介里常见 HTML 实体与换行标记，统一转换为纯文本。 */
    internal fun decodeEntities(text: String): String = text
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")
        .replace(Regex("&#10;|&#xA;", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")

    /** 平台文本可能同时包含 HTML 实体与字面 Unicode 转义，统一转成可展示的纯文本。 */
    internal fun decodeDisplayText(text: String): String = decodeUnicodeEscapes(decodeEntities(text))

    /**
     * 解码字面量 \uXXXX / \UXXXXXXXX（反斜杠是文本的一部分，不是 JSON 转义）。
     * 支持 \uD800-\uDFFF 代理对；非法或孤立代理保持原样，避免误伤正常文本。
     */
    internal fun decodeUnicodeEscapes(input: String): String {
        if (!input.contains('\\')) return input
        // 平台偶发重复 JSON 转义，解析后留下 \\uXXXX（连续反斜杠）。折叠为单个反斜杠，
        // 仅在后续确为合法 \u / \U 序列时进行；普通反斜杠文本因前瞻不匹配而原样保留，
        // 折叠后仍复用下方的码点合法性、孤立代理与 8 位转义校验。
        val text = DOUBLE_ESCAPED_UNICODE_LEAD.replace(input) { "\\" }
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            if (text[i] == '\\' && i + 1 < text.length && (text[i + 1] == 'u' || text[i + 1] == 'U')) {
                val digits = if (text[i + 1] == 'u') 4 else 8
                val hexStart = i + 2
                if (hexStart + digits <= text.length) {
                    val code = text.substring(hexStart, hexStart + digits).toIntOrNull(16)
                    if (code != null && code <= 0x10FFFF) {
                        // 小写 \u 后紧跟低位代理时，合并为一个 Unicode 码点。
                        if (digits == 4 && code in 0xD800..0xDBFF) {
                            val lowStart = hexStart + digits
                            if (lowStart + 6 <= text.length &&
                                text[lowStart] == '\\' && text[lowStart + 1] == 'u'
                            ) {
                                val low = text.substring(lowStart + 2, lowStart + 6).toIntOrNull(16)
                                if (low != null && low in 0xDC00..0xDFFF) {
                                    val cp = 0x10000 + ((code - 0xD800) shl 10) + (low - 0xDC00)
                                    out.append(String(Character.toChars(cp)))
                                    i = lowStart + 6
                                    continue
                                }
                            }
                        }
                        // 孤立代理码点不解码，保持原始文本。
                        if (code !in 0xD800..0xDFFF) {
                            out.append(String(Character.toChars(code)))
                            i = hexStart + digits
                            continue
                        }
                    }
                }
            }
            out.append(text[i])
            i++
        }
        return out.toString()
    }

    /**
     * 酷我歌单详情：web 端 playListInfo 需要 csrf 校验，改用 PC 端 pl.svc 公开接口，
     * 该接口同时返回歌单标题、简介、封面、播放量与歌曲列表。
     */
    private fun fetchKuwoPlaylist(id: String): OpenedPlaylist {
        val json = getJson(
            "http://nplserver.kuwo.cn/pl.svc?op=getlistinfo&pid=$id&pn=0&rn=200&encode=utf8" +
                "&keyset=pl2012&identity=kuwo&pcmp4=1&vipver=MUSIC_9.0.5.0_W1&newver=1",
            "Referer" to "https://kuwo.cn/"
        )
        val list = json.optJSONArray("musiclist") ?: error("歌单不存在或平台未返回歌曲")
        val songs = mutableListOf<SongItem>()
        for (i in 0 until list.length()) {
            val song = list.optJSONObject(i) ?: continue
            val songId = song.optString("id", song.optString("rid"))
            val name = song.optString("name", song.optString("FSONGNAME", "")).replace("&nbsp;", " ")
            if (songId.isBlank() || name.isBlank()) continue
            songs += SongItem(
                id = songId,
                name = name,
                singer = song.optString("artist", song.optString("FARTIST", "未知歌手")).replace("&nbsp;", " "),
                album = song.optString("album", song.optString("FALBUM", "")).replace("&nbsp;", " "),
                durationMs = normalizeDurationMs(song.optLong("duration", 0L)),
                picUrl = song.optString("albumpic").takeIf(String::isNotBlank),
                source = SourceType.KW.id,
                meta = SongMeta(
                    albumId = song.optString("albumid"),
                    // formats 形如 MP3128|MP3H|ALFLAC，直接当作可用音质声明。
                    declaredQualities = song.optString("formats").split('|')
                        .map(String::trim)
                        .filter(String::isNotBlank)
                )
            )
        }
        return OpenedPlaylist(
            title = decodeEntities(json.optString("title", "歌单 $id")),
            source = SourceType.KW,
            coverUrl = json.optString("pic", ""),
            description = decodeEntities(json.optString("info", "")),
            playCount = json.optLong("playnum", 0L),
            songs = songs
        )
    }

    /**
     * 酷狗歌单详情：special/song 只返回歌曲（filename 形如「歌手 - 歌名」），
     * 标题/封面/简介/播放量由发现页卡片带过来的 seed 兜底。
     */
    private fun fetchKugouPlaylist(id: String): OpenedPlaylist {
        val json = getJson(
            "http://mobilecdn.kugou.com/api/v3/special/song?specialid=$id&page=1&pagesize=300&version=9108"
        )
        val data = json.optJSONObject("data") ?: error(json.optString("error", "歌单不存在或平台未返回数据"))
        val list = data.optJSONArray("info") ?: error("歌单不存在或平台未返回歌曲")
        val songs = mutableListOf<SongItem>()
        for (i in 0 until list.length()) {
            val song = list.optJSONObject(i) ?: continue
            val songId = song.optString("audio_id")
            val filename = song.optString("filename")
            if (songId.isBlank() || filename.isBlank()) continue
            val parts = filename.split(" - ", limit = 2)
            val singer = if (parts.size == 2) parts[0] else "未知歌手"
            val name = if (parts.size == 2) parts[1] else filename
            val album = song.optString("album_name", "")
            val qualityHashes = mapOf(
                "128k" to song.optString("hash"),
                "320k" to song.optString("320hash"),
                "flac" to song.optString("sqhash")
            ).filterValues(String::isNotBlank)
            songs += SongItem(
                id = song.optString("hash", songId),
                name = name,
                singer = singer,
                album = album,
                durationMs = normalizeDurationMs(song.optLong("duration", 0L)),
                source = SourceType.KG.id,
                meta = SongMeta(
                    hash = song.optString("hash"),
                    albumId = song.optString("album_id"),
                    albumName = album,
                    qualityHashes = qualityHashes
                )
            )
        }
        return OpenedPlaylist(
            title = "",
            source = SourceType.KG,
            songs = songs
        )
    }

    /** QQ 音乐歌单详情：fcg_ucc_getcdinfo_byids_cp 返回 cdlist[0] 的歌单信息与 songlist。 */
    /**
     * QQ 歌单详情。广场推荐的歌单在老接口上常返回 subcode 4000（check privacy error），
     * 与音源脚本一致地回退到 musicu.fcg 的 uniform_get_Dissinfo，公开歌单都能取到。
     */
    private fun fetchQqPlaylist(id: String): OpenedPlaylist =
        runCatching { fetchQqPlaylistLegacy(id) }.getOrNull()
            ?: fetchQqPlaylistUniform(id)

    private fun fetchQqPlaylistLegacy(id: String): OpenedPlaylist {
        val url = "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?type=1&json=1&utf8=1&onlysong=0" +
            "&new_format=1&disstid=$id&loginUin=0&hostUin=0&format=json&inCharset=utf8&outCharset=utf-8" +
            "&notice=0&platform=yqq.json&needNewCode=0"
        val body = getText(url, "Referer" to "https://y.qq.com/n/yqq/playsquare/$id.html", "Origin" to "https://y.qq.com")
        val json = JSONObject(body)
        check(json.optInt("code", -1) == 0) { "歌单不存在或平台未返回数据" }
        val cdlist = json.optJSONArray("cdlist")
        check(cdlist != null && cdlist.length() > 0) { "歌单不存在或平台未返回数据" }
        val cd = cdlist.getJSONObject(0)
        val list = cd.optJSONArray("songlist") ?: JSONArray()
        val songs = mutableListOf<SongItem>()
        for (i in 0 until list.length()) {
            val song = list.optJSONObject(i) ?: continue
            val songId = song.optString("id")
            val mid = song.optString("mid").ifBlank { songId }
            val name = song.optString("name", song.optString("title", ""))
            if (songId.isBlank() || name.isBlank()) continue
            val albumObj = song.optJSONObject("album")
            val album = albumObj?.optString("name", "") ?: ""
            val albumMid = albumObj?.optString("mid").orEmpty()
            songs += SongItem(
                id = songId,
                name = name,
                singer = firstArrayName(song.optJSONArray("singer")),
                album = album,
                durationMs = normalizeDurationMs(song.optLong("interval", 0L)),
                picUrl = qqAlbumCover(albumMid),
                source = SourceType.TX.id,
                meta = SongMeta(songmid = mid, strMediaMid = mid, albumName = album, albumId = albumMid)
            )
        }
        return OpenedPlaylist(
            title = decodeEntities(cd.optString("dissname", "歌单 $id")),
            source = SourceType.TX,
            coverUrl = cd.optString("logo", ""),
            description = decodeEntities(cd.optString("desc", "")),
            playCount = cd.optLong("visitnum", 0L),
            songs = songs
        )
    }

    /** uniform_get_Dissinfo 分页拉取，字段结构与 音源脚本 filterListDetail 对齐。 */
    private fun fetchQqPlaylistUniform(id: String): OpenedPlaylist {
        val songs = mutableListOf<SongItem>()
        var title = ""
        var cover = ""
        var description = ""
        var playCount = 0L
        var total = 0
        var begin = 0
        repeat(QQ_PLAYLIST_MAX_PAGES) {
            val payload = JSONObject().apply {
                put("comm", JSONObject().apply {
                    put("cv", 4747474)
                    put("ct", 24)
                    put("format", "json")
                    put("inCharset", "utf-8")
                    put("outCharset", "utf-8")
                    put("platform", "yqq.json")
                    put("needNewCode", 1)
                    put("uin", 0)
                })
                put("req_1", JSONObject().apply {
                    put("module", "music.srfDissInfo.aiDissInfo")
                    put("method", "uniform_get_Dissinfo")
                    put("param", JSONObject().apply {
                        id.toLongOrNull()?.let { put("disstid", it) } ?: put("disstid", id)
                        put("userinfo", 1)
                        put("tag", 1)
                        put("orderlist", 1)
                        put("song_begin", begin)
                        put("song_num", QQ_PLAYLIST_PAGE_SIZE)
                        put("onlysonglist", 0)
                        put("enc_host_uin", "")
                    })
                })
            }.toString()
            val request = Request.Builder()
                .url("https://u.y.qq.com/cgi-bin/musicu.fcg")
                .header("Content-Type", "application/json")
                .header("Origin", "https://y.qq.com")
                .header("Referer", "https://y.qq.com/n/yqq/playsquare/$id.html")
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            val json = httpClient.newCall(request).execute().use { response ->
                check(response.isSuccessful) { "QQ 歌单请求失败：HTTP ${response.code}" }
                JSONObject(response.body?.string() ?: error("QQ 歌单响应为空"))
            }
            val node = json.optJSONObject("req_1") ?: error("QQ 歌单响应异常")
            check(node.optInt("code", -1) == 0) { "该歌单未公开或需要登录" }
            val data = node.optJSONObject("data") ?: error("歌单不存在或平台未返回数据")
            data.optJSONObject("dirinfo")?.let { dir ->
                if (title.isBlank()) {
                    title = decodeEntities(dir.optString("title"))
                    cover = dir.optString("picurl")
                    description = decodeEntities(dir.optString("desc")).replace("<br>", "\n")
                    playCount = dir.optLong("listennum")
                }
            }
            total = data.optInt("total_song_num", total)
            val list = data.optJSONArray("songlist") ?: return@repeat
            if (list.length() == 0) return@repeat
            for (i in 0 until list.length()) {
                val song = list.optJSONObject(i) ?: continue
                val songId = song.optString("id")
                val mid = song.optString("mid").ifBlank { songId }
                val name = song.optString("title").ifBlank { song.optString("name") }
                if (songId.isBlank() || name.isBlank()) continue
                val albumObj = song.optJSONObject("album")
                val album = albumObj?.optString("name").orEmpty()
                val albumMid = albumObj?.optString("mid").orEmpty()
                songs += SongItem(
                    id = songId,
                    name = name,
                    singer = firstArrayName(song.optJSONArray("singer")),
                    album = album,
                    durationMs = normalizeDurationMs(song.optLong("interval", 0L)),
                    picUrl = qqAlbumCover(albumMid),
                    source = SourceType.TX.id,
                    meta = SongMeta(
                        songmid = mid,
                        strMediaMid = song.optJSONObject("file")?.optString("media_mid").orEmpty(),
                        albumName = album,
                        albumId = albumMid
                    )
                )
            }
            begin += list.length()
            if (total > 0 && begin >= total) return@repeat
        }
        check(songs.isNotEmpty()) { "该歌单未公开或需要登录" }
        return OpenedPlaylist(
            title = title.ifBlank { "QQ音乐歌单 $id" },
            source = SourceType.TX,
            coverUrl = cover,
            description = description,
            playCount = playCount,
            songs = songs
        )
    }

    /** 咪咕歌单详情：resource/playlist 取信息，playlist/song 分页取歌曲。 */
    private fun fetchMiguPlaylist(id: String): OpenedPlaylist {
        val detail = runCatching { getJson("https://c.musicapp.migu.cn/MIGUM3.0/resource/playlist/v2.0?playlistId=$id", *MIGU_HEADERS) }.getOrNull()
        val info = detail?.optJSONObject("data")
        val songs = mutableListOf<SongItem>()
        var pageNo = 1
        while (pageNo <= 5) {
            val page = getJson(
                "https://app.c.nf.migu.cn/MIGUM3.0/resource/playlist/song/v2.0?pageNo=$pageNo&pageSize=100&playlistId=$id",
                *MIGU_HEADERS
            )
            check(page.optString("code") == "000000") { "歌单不存在或平台未返回数据" }
            val data = page.optJSONObject("data") ?: break
            val list = data.optJSONArray("songList") ?: break
            if (list.length() == 0) break
            for (i in 0 until list.length()) {
                val song = list.optJSONObject(i) ?: continue
                val songId = song.optString("songId", song.optString("contentId"))
                val name = song.optString("songName")
                if (songId.isBlank() || name.isBlank()) continue
                val album = song.optString("album", "")
                songs += SongItem(
                    id = songId,
                    name = name,
                    singer = firstArrayName(song.optJSONArray("singerList")),
                    album = album,
                    durationMs = normalizeDurationMs(song.optLong("duration", 0L)),
                    source = SourceType.MG.id,
                    meta = SongMeta(copyrightId = song.optString("copyrightId", songId), albumName = album)
                )
            }
            val total = data.optInt("totalCount", 0)
            if (total <= songs.size) break
            pageNo++
        }
        return OpenedPlaylist(
            title = info?.optString("title", "咪咕歌单 $id") ?: "咪咕歌单 $id",
            source = SourceType.MG,
            coverUrl = info?.optJSONObject("imgItem")?.optString("img", "") ?: "",
            description = info?.optString("summary", "") ?: "",
            playCount = info?.optJSONObject("opNumItem")?.optLong("playNum", 0L) ?: 0L,
            songs = songs
        )
    }

    /** 统一的 GET 请求，附带移动端 UA；headers 用于需要 Referer/Origin 校验的平台。 */
    private fun getText(url: String, vararg headers: Pair<String, String>): String {
        val builder = Request.Builder().url(url).header("User-Agent", MOBILE_UA)
        headers.forEach { (name, value) -> builder.header(name, value) }
        return httpClient.newCall(builder.build()).execute().use { response ->
            check(response.isSuccessful) { "请求失败：HTTP ${response.code}" }
            response.body?.string() ?: error("响应为空")
        }
    }

    /** 统一的 JSON GET 请求，附带移动端 UA；headers 用于需要 Referer/Origin 校验的平台。 */
    private fun getJson(url: String, vararg headers: Pair<String, String>): JSONObject = JSONObject(getText(url, *headers))

    /**
     * 网易歌单详情：优先使用与 Aurora Music 相同的 eapi 请求；失败时回退到公开 API。
     * 两个接口返回字段名不同（playlist / result），统一由 parseNeteasePlaylist 处理。
     */
    private fun fetchNeteasePlaylist(id: String): OpenedPlaylist {
        val data = JSONObject().apply {
            put("id", id)
            put("n", 100000)
            put("s", 8)
        }.toString()
        val params = AuroraCrypto.eapi("/api/v3/playlist/detail", data)
        val eapiRequest = Request.Builder()
            .url("http://interface.music.163.com/eapi/batch")
            .header("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/60.0.3112.90 Safari/537.36")
            .header("origin", "https://music.163.com")
            .post(FormBody.Builder().add("params", params).build())
            .build()
        val eapiResult: OpenedPlaylist? = runCatching {
            httpClient.newCall(eapiRequest).execute().use { response ->
                check(response.isSuccessful) { "网易歌单 eapi 请求失败：HTTP ${response.code}" }
                val body = response.body?.string() ?: error("网易歌单 eapi 响应为空")
                DebugLogStore.add("DISCOVERY", "网易歌单 eapi 响应 ${body.length} 字节")
                parseNeteasePlaylist(JSONObject(body), id)
            }
        }.getOrNull()
        if (eapiResult != null && eapiResult.songs.isNotEmpty()) return eapiResult

        val legacyRequest = Request.Builder()
            .url("https://music.163.com/api/playlist/detail?id=$id&limit=100&offset=0")
            .header("Referer", "https://music.163.com/")
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AuroraMusic/1.0.0")
            .build()
        return httpClient.newCall(legacyRequest).execute().use { response ->
            check(response.isSuccessful) { "歌单请求失败：HTTP ${response.code}" }
            val body = response.body?.string() ?: error("歌单响应为空")
            DebugLogStore.add("DISCOVERY", "网易歌单公开 API 响应 ${body.length} 字节")
            parseNeteasePlaylist(JSONObject(body), id)
        }
    }

    internal fun parseNeteasePlaylist(json: JSONObject, playlistId: String): OpenedPlaylist {
        val playlist = json.optJSONObject("playlist") ?: json.optJSONObject("result")
            ?: error(json.optString("message", "歌单不存在或平台未返回数据"))
        val title = playlist.optString("name", "歌单 $playlistId")
        val lists = listOf(
            playlist.optJSONArray("tracks"),
            playlist.optJSONObject("tracks")?.optJSONArray("tracks")
        ).filterNotNull()
        val songs = mutableListOf<SongItem>()
        for (list in lists) {
            for (i in 0 until list.length()) {
                val song = list.optJSONObject(i) ?: continue
                val songId = song.optString("id")
                if (songId.isBlank()) continue
                val artists = song.optJSONArray("ar") ?: song.optJSONArray("artists") ?: song.optJSONArray("artist")
                val singer = firstArrayName(artists)
                val album = song.optJSONObject("al")?.optString("name", "")
                    ?: song.optJSONObject("album")?.optString("name", "") ?: ""
                val cover = song.optJSONObject("al")?.optString("picUrl")
                    ?: song.optJSONObject("album")?.optString("picUrl")
                songs += SongItem(
                    id = songId,
                    name = song.optString("name", "未知曲目"),
                    singer = singer,
                    album = album,
                    durationMs = song.optLong("dt"),
                    picUrl = cover?.takeIf(String::isNotBlank),
                    source = SourceType.WY.id
                )
            }
        }
        return OpenedPlaylist(
            title = decodeEntities(title),
            source = SourceType.WY,
            coverUrl = playlist.optString("coverImgUrl", playlist.optString("cover", "")),
            description = decodeEntities(playlist.optString("description", playlist.optString("desc", ""))),
            playCount = playlist.optLong("playCount", 0L),
            songs = songs.distinctBy { it.id }
        )
    }

    internal fun extractPlaylistId(source: SourceType, value: String): String {
        if (value.matches(Regex("[A-Za-z0-9_-]+"))) return value
        val directId = Regex("(?:id|pid|specialid|disstid|playlist)\\s*[=:]\\s*([A-Za-z0-9_-]+)", RegexOption.IGNORE_CASE)
            .find(value)?.groupValues?.getOrNull(1)
        if (directId != null) return directId
        val uri = java.net.URI(value)
        require(uri.scheme == "http" || uri.scheme == "https") { "请输入有效的歌单链接或 ID" }
        val query = uri.rawQuery.orEmpty().split('&').mapNotNull { part ->
            val pair = part.split('=', limit = 2)
            pair.firstOrNull()?.let { it to (pair.getOrNull(1).orEmpty()) }
        }.toMap()
        val lastSegment = uri.path.orEmpty().substringAfterLast('/')
        val pathId = lastSegment.takeIf { it.matches(Regex("[A-Za-z0-9_-]+")) }
            ?: Regex("([0-9]{3,})\\.html").find(lastSegment)?.groupValues?.getOrNull(1)
        val id = when (source) {
            SourceType.KW -> query["pid"] ?: pathId
            SourceType.KG -> query["specialid"] ?: query["global_collection_id"] ?: pathId
            SourceType.TX -> query["disstid"] ?: query["id"] ?: pathId
            SourceType.WY -> query["id"] ?: pathId
            SourceType.MG -> query["playlistId"] ?: query["id"] ?: pathId
            SourceType.CUSTOM -> null
        }
        return id?.takeIf { it.isNotBlank() } ?: throw IllegalArgumentException("无法从链接解析${source.displayName}歌单 ID；请检查所选平台标签")
    }

    suspend fun fetchAllPlatformPlaylists(page: Int = 1): List<PlatformPlaylists> = withContext(Dispatchers.IO) {
        listOf(SourceType.KW, SourceType.KG, SourceType.TX, SourceType.WY, SourceType.MG).map { source ->
            async {
                val result = fetchRecommendedPlaylists(source, page)
                result.fold(
                    onSuccess = { PlatformPlaylists(source, it) },
                    onFailure = { PlatformPlaylists(source, emptyList(), it.message ?: "推荐歌单暂不可用") }
                )
            }
        }.awaitAll()
    }

    /**
     * 与 Aurora Music 歌单页的默认（第一项）排序一致的公开歌单接口：
     * 酷我=最新、酷狗=推荐、QQ=推荐、网易=最热、咪咕=推荐。
     * `page` 采用 1 起始，翻页即可换一批歌单。
     */
    internal fun recommendedPlaylistUrl(source: SourceType, page: Int = 1): String {
        val p = page.coerceAtLeast(1)
        return when (source) {
            SourceType.KW -> "http://wapi.kuwo.cn/api/pc/classify/playlist/getRcmPlayList?loginUid=0&loginSid=0&appUid=76039576&pn=$p&rn=36&order=new"
            // 酷狗 sortList 第一项“推荐”对应 t=5，音源脚本 同款 yueku 接口。
            SourceType.KG -> "http://www2.kugou.kugou.com/yueku/v9/special/getSpecial?is_ajax=1&cdn=cdn&t=5&c=&p=$p"
            // QQ sortList 第一项“推荐”：PlaylistSquare/GetRecommendWhole。
            SourceType.TX -> {
                val from = (p - 1) * 36
                val data = """{"comm":{"cv":1602,"ct":20},"playlist":{"module":"music.playlist.PlaylistSquare","method":"GetRecommendWhole","param":{"IsReqFeed":true,"FeedReq":{"From":$from,"Size":36}}}}"""
                "https://u.y.qq.com/cgi-bin/musicu.fcg?loginUin=0&hostUin=0&format=json&inCharset=utf-8&outCharset=utf-8&notice=0&platform=wk_v15.json&needNewCode=0&data=${java.net.URLEncoder.encode(data, "UTF-8")}"
            }
            // 网易 sortList 第一项“最热”：cat=全部 + order=hot。
            SourceType.WY -> "https://music.163.com/api/playlist/list?cat=${java.net.URLEncoder.encode("全部", "UTF-8")}&order=hot&limit=36&offset=${(p - 1) * 36}&total=true"
            SourceType.MG -> "https://app.c.nf.migu.cn/pc/bmw/page-data/playlist-square-recommend/v1.0?templateVersion=2&pageNo=$p"
            SourceType.CUSTOM -> ""
        }
    }

    /** 「1723.1万」这类中文计数转成整数，解析失败返回 0。 */
    private fun parseChineseCount(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        val text = raw.trim()
        val number = Regex("([0-9]+(?:\\.[0-9]+)?)").find(text)?.groupValues?.get(1)?.toDoubleOrNull() ?: return 0L
        return when {
            text.contains("亿") -> (number * 100_000_000).toLong()
            text.contains("万") -> (number * 10_000).toLong()
            else -> number.toLong()
        }
    }


    /** 解析各平台推荐歌单响应，规则对齐 Aurora Music 内置音源脚本。 */
    fun parseRecommendedPlaylists(source: SourceType, jsonStr: String): List<PlaylistRecommendation> {
        val json = JSONObject(jsonStr)
        val result = mutableListOf<PlaylistRecommendation>()
        fun add(id: String, name: String, desc: String, cover: String, count: Long) {
            if (id.isNotBlank() && name.isNotBlank()) {
                result.add(PlaylistRecommendation(id, name, desc, cover.replace("{size}", "400"), count, source))
            }
        }
        when (source) {
            SourceType.KW -> {
                val list = json.optJSONObject("data")?.optJSONArray("data") ?: JSONArray()
                for (i in 0 until list.length()) {
                    val item = list.getJSONObject(i)
                    add(item.optString("id"), item.optString("name"), item.optString("info"), item.optString("img"), item.optLong("listencnt"))
                }
            }
            SourceType.KG -> {
                // 酷狗 yueku/getSpecial 返回 special_db；「推荐」另有一份 guess_special_recommend，
                // 这里用主列表即可，字段与 音源脚本 filterList 对齐。
                val list = json.optJSONArray("special_db") ?: JSONArray()
                for (i in 0 until list.length()) {
                    val item = list.getJSONObject(i)
                    add(
                        item.optString("specialid"),
                        item.optString("specialname"),
                        item.optString("intro"),
                        item.optString("img"),
                        parseChineseCount(item.optString("total_play_count").ifBlank { item.optString("play_count") })
                    )
                }
            }
            SourceType.TX -> {
                // PlaylistSquare/GetRecommendWhole：playlist.data.FeedRsp.List[].Playlist.basic
                val list = json.optJSONObject("playlist")?.optJSONObject("data")
                    ?.optJSONObject("FeedRsp")?.optJSONArray("List") ?: JSONArray()
                for (i in 0 until list.length()) {
                    val basic = list.optJSONObject(i)?.optJSONObject("Playlist")?.optJSONObject("basic") ?: continue
                    val cover = basic.optJSONObject("cover")
                    add(
                        basic.optString("tid"),
                        basic.optString("title"),
                        basic.optString("desc").replace("<br>", "\n"),
                        cover?.optString("medium_url").orEmpty().ifBlank { cover?.optString("default_url").orEmpty() },
                        basic.optLong("play_cnt")
                    )
                }
            }
            SourceType.WY -> {
                val list = json.optJSONArray("playlists") ?: JSONArray()
                for (i in 0 until list.length()) {
                    val item = list.getJSONObject(i)
                    add(item.optString("id"), item.optString("name"), item.optString("description"), item.optString("coverImgUrl"), item.optLong("playCount"))
                }
            }
            SourceType.MG -> {
                fun walk(items: JSONArray) {
                    for (i in 0 until items.length()) {
                        val item = items.optJSONObject(i) ?: continue
                        val children = item.optJSONArray("contents")
                        if (children != null) {
                            walk(children)
                        } else if (item.optString("resType") == "2021") {
                            add(item.optString("resId"), item.optString("txt"), item.optString("txt2"), item.optString("img"), 0)
                        }
                    }
                }
                json.optJSONObject("data")?.optJSONArray("contents")?.let { walk(it) }
            }
            SourceType.CUSTOM -> Unit
        }
        return result
    }

    /** Fetch public provider recommendations independently from user-installed playback sources. */
    suspend fun fetchRecommendedPlaylists(source: SourceType, page: Int = 1): Result<List<PlaylistRecommendation>> = withContext(Dispatchers.IO) {
        try {
            val url = recommendedPlaylistUrl(source, page)
            if (url.isBlank()) return@withContext Result.failure(IllegalArgumentException("${source.displayName}暂无推荐歌单接口"))
            // 各平台公开接口对 UA 有要求：带自家 App 标识的 UA 常被拒，统一用浏览器 UA。
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", DISCOVERY_UA)
                .header("Accept", "application/json,text/plain,*/*")
                .header("Referer", when (source) {
                    SourceType.KG -> "http://www.kugou.com/"
                    SourceType.TX -> "https://y.qq.com/"
                    SourceType.WY -> "https://music.163.com/"
                    SourceType.KW -> "http://www.kuwo.cn/"
                    else -> "https://m.music.migu.cn/"
                })
                .build()
            DebugLogStore.add("DISCOVERY", "请求 ${source.displayName} 推荐歌单：$url")
            val playlists = httpClient.newCall(request).execute().use { response ->
                DebugLogStore.add("DISCOVERY", "${source.displayName} 推荐歌单响应 HTTP ${response.code}")
                check(response.isSuccessful) { "推荐歌单请求失败：HTTP ${response.code}" }
                parseRecommendedPlaylists(source, response.body?.string() ?: error("推荐歌单响应为空"))
            }
            check(playlists.isNotEmpty()) { "${source.displayName}没有返回推荐歌单" }
            DebugLogStore.add("DISCOVERY", "${source.displayName} 推荐歌单解析完成：${playlists.size} 条")
            Result.success(playlists)
        } catch (error: Exception) {
            DebugLogStore.add("DISCOVERY", "${source.displayName} 推荐歌单失败：${error::class.java.simpleName}: ${error.message}")
            Result.failure(error)
        }
    }

    internal fun buildSearchUrl(query: String, source: SourceType): okhttp3.HttpUrl? = when (source) {
        SourceType.KW -> "http://search.kuwo.cn/r.s".toHttpUrl().newBuilder()
            .addQueryParameter("all", query)
            .addQueryParameter("ft", "music")
            .addQueryParameter("itemset", "web_2013")
            .addQueryParameter("client", "kt")
            .addQueryParameter("pn", "0")
            .addQueryParameter("rn", "30")
            .addQueryParameter("rformat", "json")
            .addQueryParameter("encoding", "utf8")
            .build()
        SourceType.KG -> "https://songsearch.kugou.com/song_search_v2".toHttpUrl().newBuilder()
            .addQueryParameter("keyword", query)
            .addQueryParameter("page", "1")
            .addQueryParameter("pagesize", "30")
            .addQueryParameter("userid", "0")
            .addQueryParameter("clientver", "")
            .addQueryParameter("platform", "WebFilter")
            .addQueryParameter("filter", "2")
            .addQueryParameter("iscorrection", "1")
            .addQueryParameter("privilege_filter", "0")
            .addQueryParameter("area_code", "1")
            .build()
        SourceType.TX -> "https://u.y.qq.com/cgi-bin/musics.fcg".toHttpUrl()
        SourceType.WY -> "https://music.163.com/api/search/get/web".toHttpUrl().newBuilder()
            .addQueryParameter("s", query)
            .addQueryParameter("type", "1")
            .addQueryParameter("offset", "0")
            .addQueryParameter("total", "true")
            .addQueryParameter("limit", "30")
            .build()
        SourceType.MG -> "https://jadeite.migu.cn/music_search/v3/search/searchAll".toHttpUrl().newBuilder()
            .addQueryParameter("isCorrect", "0")
            .addQueryParameter("isCopyright", "1")
            .addQueryParameter(
                "searchSwitch",
                "{\"song\":1,\"album\":0,\"singer\":0,\"tagSong\":1,\"mvSong\":0,\"bestShow\":1,\"songlist\":0,\"lyricSong\":0}"
            )
            .addQueryParameter("pageSize", "30")
            .addQueryParameter("text", query)
            .addQueryParameter("pageNo", "1")
            .addQueryParameter("sort", "0")
            .addQueryParameter("sid", "USS")
            .build()
        else -> null
    }

    internal fun buildSearchRequest(query: String, source: SourceType): Request? {
        val baseUrl = buildSearchUrl(query, source) ?: return null
        return when (source) {
            SourceType.TX -> {
                val body = JSONObject().apply {
                    put("comm", UnofficialSearchAuth.qqComm())
                    put("music.search.SearchCgiService", JSONObject().apply {
                        put("module", "music.search.SearchCgiService")
                        put("method", "DoSearchForQQMusicDesktop")
                        put("param", JSONObject().apply {
                            put("grp", 1)
                            put("num_per_page", 30)
                            put("page_num", 1)
                            put("query", query)
                            put("remoteplace", "txt.newclient.top")
                            put("search_type", 0)
                            put("searchid", java.util.UUID.randomUUID().toString().replace("-", "").uppercase(Locale.US) + (0..99999).random().toString().padStart(5, '0'))
                        })
                    })
                }.toString()
                val sign = AuroraCrypto.zzcSign(body)
                val url = baseUrl.newBuilder().addQueryParameter("sign", sign).build()
                Request.Builder().url(url)
                    .header("User-Agent", UnofficialSearchAuth.QQ_USER_AGENT)
                    .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
            }
            SourceType.KG -> Request.Builder().url(baseUrl)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AuroraMusic/1.0.0")
                .build()
            SourceType.MG -> {
                val timestamp = System.currentTimeMillis().toString()
                val deviceId = UnofficialSearchAuth.MG_DEVICE_ID
                val sign = md5Hex(
                    query + UnofficialSearchAuth.MG_SIGN_SALT_HEAD +
                        UnofficialSearchAuth.MG_SIGN_SALT_TAIL + deviceId + timestamp
                )
                Request.Builder().url(baseUrl)
                    .header("uiVersion", UnofficialSearchAuth.MG_UI_VERSION)
                    .header("deviceId", deviceId)
                    .header("timestamp", timestamp)
                    .header("sign", sign)
                    .header("channel", UnofficialSearchAuth.MG_CHANNEL)
                    .header("User-Agent", UnofficialSearchAuth.MG_USER_AGENT)
                    .build()
            }
            else -> Request.Builder().url(baseUrl)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .header("Referer", if (source == SourceType.WY) "https://music.163.com/" else "https://www.kuwo.cn/")
                .build()
        }
    }

    private fun md5Hex(text: String): String =
        ByteString.of(*MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))).hex()

    internal fun requireHttpUrl(value: String): okhttp3.HttpUrl {
        val parsed = value.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("无效的 HTTP/HTTPS URL")
        require(parsed.scheme == "http" || parsed.scheme == "https") { "仅支持 HTTP/HTTPS URL" }
        return parsed
    }

    /** 解析平台响应；不是合法 JSON 时立刻失败，避免被当成「没有搜到歌曲」。 */
    private fun searchJson(json: String, source: SourceType): JSONObject =
        try {
            JSONObject(json)
        } catch (e: Exception) {
            throw IllegalStateException("搜索解析失败（${source.displayName}）：响应不是合法 JSON", e)
        }

    /** 结构不认识或平台返回错误码：抛给上层转成「搜索失败」，不伪装成空搜索结果。 */
    private fun malformedSearch(source: SourceType, reason: String): Nothing =
        throw IllegalStateException("搜索解析失败（${source.displayName}）：$reason")

    /**
     * 解析单曲搜索响应。
     *
     * 契约与 [parsePlaylistSearchResponse] 一致：**非法 JSON、缺少容器、平台错误码都要抛
     * [IllegalStateException]**，只有「结构正确、平台确实没有命中」才返回空列表。
     * 两者若混为一谈，平台改版、限流或 WAF 拦截都会显示成「未检索到相关曲目」，
     * 用户和开发者都无法区分「关键词无命中」与「接口已失效」。
     */
    internal fun parseSearchResponse(json: String, source: SourceType): List<SongItem> {
        val results = mutableListOf<SongItem>()
        try {
            when (source) {
                SourceType.WY -> {
                    val resultObj = searchJson(json, source).optJSONObject("result")
                        ?: malformedSearch(source, "缺少 result")
                    val songsArr = resultObj.optJSONArray("songs")
                        ?: malformedSearch(source, "缺少 result.songs")
                    for (i in 0 until songsArr.length()) {
                        val s = songsArr.optJSONObject(i) ?: continue
                        val id = s.optString("id")
                        val name = s.optString("name")
                        val singer = decodeDisplayText(firstArrayName(s.optJSONArray("artists") ?: s.optJSONArray("ar")))
                        val album = s.optJSONObject("album")?.optString("name", "") ?: ""
                        val cover = s.optJSONObject("al")?.optString("picUrl")
                            ?: s.optJSONObject("album")?.optString("picUrl")
                        val duration = s.optLong("duration", 240_000L)
                        if (id.isNotBlank() && name.isNotBlank()) {
                            results.add(
                                SongItem(
                                    id = id,
                                    name = name,
                                    singer = singer,
                                    album = album,
                                    durationMs = duration,
                                    picUrl = cover?.takeIf(String::isNotBlank),
                                    source = source.id,
                                    quality = AudioQuality.LOSSLESS
                                )
                            )
                        }
                    }
                }
                SourceType.KW -> {
                    val cleaned = if (json.startsWith("{")) json else json.substringAfter("='").substringBefore("';")
                    val abslist = searchJson(cleaned, source).optJSONArray("abslist")
                        ?: malformedSearch(source, "缺少 abslist")
                    for (i in 0 until abslist.length()) {
                        val item = abslist.optJSONObject(i) ?: continue
                        val id = item.optString("DC_TARGETID", item.optString("MUSICRID", "").replace("MUSIC_", ""))
                        val name = item.optString("SONGNAME", "未知曲目").replace("&nbsp;", " ")
                        val singer = decodeDisplayText(item.optString("ARTIST", "未知歌手"))
                        val album = item.optString("ALBUM", "").replace("&nbsp;", " ")
                        val duration = normalizeDurationMs(item.optLong("DURATION", 240L))
                        if (id.isNotBlank() && name.isNotBlank()) {
                            results.add(
                                SongItem(
                                    id = id,
                                    name = name,
                                    singer = singer,
                                    album = album,
                                    durationMs = duration,
                                    picUrl = kuwoCover(item.optString("web_albumpic_short")),
                                    source = source.id,
                                    quality = AudioQuality.LOSSLESS
                                )
                            )
                        }
                    }
                }
                SourceType.KG -> {
                    val obj = searchJson(json, source)
                    val errorCode = obj.optInt("error_code", -1)
                    if (errorCode != 0) malformedSearch(source, "error_code=$errorCode")
                    val list = obj.optJSONObject("data")?.optJSONArray("lists")
                        ?: malformedSearch(source, "缺少 data.lists")
                    val seen = HashSet<String>()
                    for (i in 0 until list.length()) {
                        val item = list.optJSONObject(i) ?: continue
                        val id = item.optString("Audioid")
                        if (id.isBlank() || !seen.add(id)) continue
                        val suffix = item.optString("Suffix")
                        val name = listOf(item.optString("OriSongName", item.optString("SongName")), suffix)
                            .filter { it.isNotBlank() }.joinToString(" ")
                        val singer = decodeDisplayText(firstArrayName(item.optJSONArray("Singers")))
                        val album = item.optString("AlbumName")
                        val duration = normalizeDurationMs(item.optLong("Duration", 0L))
                        val hash = item.optString("Hash", item.optString("hash"))
                        val qualityHashes = mapOf(
                            "128k" to hash,
                            "320k" to item.optString("320Hash", item.optString("HQhash")),
                            "flac" to item.optString("SQHash", item.optString("SQhash"))
                        ).filterValues(String::isNotBlank)
                        if (name.isNotBlank()) {
                            results.add(SongItem(
                                id = hash.ifBlank { id }, name, singer, album, duration, source = source.id,
                                meta = SongMeta(hash = hash, albumName = album, qualityHashes = qualityHashes)
                            ))
                        }
                    }
                }
                SourceType.TX -> {
                    val obj = searchJson(json, source)
                    val code = obj.optInt("code", -1)
                    if (code != 0) malformedSearch(source, "code=$code")
                    val service = obj.optJSONObject("music.search.SearchCgiService") ?: obj.optJSONObject("req")
                        ?: malformedSearch(source, "缺少 music.search.SearchCgiService")
                    val serviceCode = service.optInt("code", -1)
                    if (serviceCode != 0) malformedSearch(source, "service.code=$serviceCode")
                    val list = service.optJSONObject("data")?.optJSONObject("body")?.optJSONObject("song")?.optJSONArray("list")
                        ?: malformedSearch(source, "缺少 data.body.song.list")
                    for (i in 0 until list.length()) {
                        val item = list.optJSONObject(i) ?: continue
                        val id = item.optString("id", item.optString("mid"))
                        val name = item.optString("title")
                        val singer = decodeDisplayText(firstArrayName(item.optJSONArray("singer")))
                        val album = item.optJSONObject("album")?.optString("name", "") ?: ""
                        val duration = normalizeDurationMs(item.optLong("interval", 0L))
                        val mid = item.optString("mid", id)
                        if (id.isNotBlank() && name.isNotBlank()) {
                            results.add(SongItem(
                                id, name, singer, album, duration, source = source.id,
                                meta = SongMeta(songmid = mid, albumName = album)
                            ))
                        }
                    }
                }
                SourceType.MG -> {
                    val obj = searchJson(json, source)
                    val code = obj.optString("code")
                    if (code != "000000") malformedSearch(source, "code=$code")
                    val groups = obj.optJSONObject("songResultData")?.optJSONArray("resultList")
                        ?: malformedSearch(source, "缺少 songResultData.resultList")
                    val seen = HashSet<String>()
                    for (i in 0 until groups.length()) {
                        val group = groups.optJSONArray(i) ?: continue
                        for (j in 0 until group.length()) {
                            val item = group.optJSONObject(j) ?: continue
                            val id = item.optString("songId")
                            val copyrightId = item.optString("copyrightId")
                            if (id.isBlank() || !seen.add(copyrightId.ifBlank { id })) continue
                            val name = item.optString("name")
                            val singer = decodeDisplayText(firstArrayName(item.optJSONArray("singerList")))
                            val album = item.optString("album")
                            val duration = normalizeDurationMs(item.optLong("duration", 0L))
                            if (name.isNotBlank()) {
                                results.add(SongItem(
                                    id, name, singer, album, duration, source = source.id,
                                    meta = SongMeta(copyrightId = copyrightId.ifBlank { id }, albumName = album)
                                ))
                            }
                        }
                    }
                }
                SourceType.CUSTOM -> Unit
            }
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            // 兜底：条目字段异常同样视为「解析失败」，不再静默返回已收集的部分结果。
            malformedSearch(source, e.message ?: e::class.simpleName.orEmpty())
        }
        return results
    }

    private fun fetchNeteaseLyric(id: String): cn.toside.music.nativeapp.data.engine.LyricResult? {
        val json = JSONObject(getText(
            "https://music.163.com/api/song/lyric?id=$id&lv=1&kv=1&tv=-1",
            "Referer" to "https://music.163.com/"
        ))
        val lrc = json.optJSONObject("lrc")?.optString("lyric").orEmpty()
        val tlrc = json.optJSONObject("tlyric")?.optString("lyric").orEmpty()
        return lrc.takeIf(String::isNotBlank)?.let { cn.toside.music.nativeapp.data.engine.LyricResult(it, tlrc) }
    }

    /**
     * 酷我歌词：antiserver 的 anti.s 接口已失效（恒返回 failed），
     * 改用与 Aurora Music 一致的移动端接口，返回 lrclist（time 为秒浮点），需自行拼成 LRC。
     * 歌单接口给出的 rid 与歌词接口偶有不同 id 空间，按 id 查询失败时再用歌名+歌手反查。
     */
    private fun fetchKuwoLyric(id: String, name: String, singer: String): cn.toside.music.nativeapp.data.engine.LyricResult? {
        val directRid = id.removePrefix("MUSIC_").filter(Char::isDigit)
        val rids = buildList {
            if (directRid.isNotBlank()) add(directRid)
            searchKuwoRid(name, singer)?.let { if (it != directRid) add(it) }
        }
        for (rid in rids) {
            val lrc = fetchKuwoLrcByRid(rid) ?: continue
            return cn.toside.music.nativeapp.data.engine.LyricResult(lrc)
        }
        return null
    }

    /** 移动端歌词接口，lrclist 的 time 为秒浮点，需转成标准 LRC 时间标签。 */
    private fun fetchKuwoLrcByRid(rid: String): String? {
        val json = getJson(
            "https://m.kuwo.cn/newh5/singles/songinfoandlrc?musicId=$rid",
            "Referer" to "https://m.kuwo.cn/"
        )
        val list = json.optJSONObject("data")?.optJSONArray("lrclist") ?: return null
        if (list.length() == 0) return null
        val builder = StringBuilder()
        for (index in 0 until list.length()) {
            val item = list.optJSONObject(index) ?: continue
            val text = item.optString("lineLyric")
            val seconds = item.optString("time").toDoubleOrNull() ?: continue
            builder.append('[').append(formatLrcTimestamp(seconds)).append(']').append(text).append('\n')
        }
        return builder.toString().takeIf { it.isNotBlank() }
    }

    /** 列表/详情接口偶尔不带专辑图，缺失时用一次搜索补齐；补不到就维持空值。 */
    suspend fun resolveCoverUrl(song: SongItem): String? {
        if (song.name.isBlank()) return null
        val source = SourceType.values().firstOrNull { it.id == song.source } ?: SourceType.KW
        val query = listOf(song.name, song.singer).filter(String::isNotBlank).joinToString(" ")
        val hit = runCatching { searchMusic(query, source) }.getOrDefault(emptyList())
            .firstOrNull { !it.picUrl.isNullOrBlank() && it.name.equals(song.name, ignoreCase = true) }
        return hit?.picUrl
    }

    /** 酷我图片字段只有相对路径，补齐 CDN 前缀。 */
    private fun kuwoCover(short: String?): String? =
        short?.takeIf(String::isNotBlank)?.let { "https://img1.kuwo.cn/star/albumcover/$it" }

    /** 按歌名+歌手反查酷我 rid（搜索结果按顺序取第一首匹配歌曲名的条目）。 */
    private fun searchKuwoRid(name: String, singer: String): String? = runCatching {
        val keyword = java.net.URLEncoder.encode("$singer $name", "UTF-8")
        val url = "http://search.kuwo.cn/r.s?ft=music&itemset=web_2013&client=kt" +
            "&all=$keyword&pn=0&rn=5&rformat=json&encoding=utf8"
        val cleaned = getText(url).substringAfter("(").substringBeforeLast(")").replace('\'', '"')
        val list = JSONObject(cleaned).optJSONArray("abslist") ?: return@runCatching null
        val target = name.trim().lowercase()
        (0 until list.length()).mapNotNull { list.optJSONObject(it) }
            .firstOrNull { item ->
                val songName = item.optString("SONGNAME").replace("&nbsp;", " ").trim().lowercase()
                songName.isNotBlank() && (songName.contains(target) || target.contains(songName))
            }
            ?.optString("DC_TARGETID")?.filter(Char::isDigit)?.takeIf(String::isNotBlank)
    }.onFailure { Log.w("SourceRepository", "酷我 rid 反查失败：$name/$singer", it) }.getOrNull()

    /** 秒浮点 → LRC 时间标签 mm:ss.SS。 */
    private fun formatLrcTimestamp(seconds: Double): String {
        val totalCentis = (seconds * 100).toLong().coerceAtLeast(0L)
        val minutes = totalCentis / 6000
        val secs = (totalCentis % 6000) / 100
        val centis = totalCentis % 100
        return String.format(java.util.Locale.US, "%02d:%02d.%02d", minutes, secs, centis)
    }

    private fun fetchKugouLyric(
        id: String,
        name: String,
        singer: String,
        durationMs: Long
    ): cn.toside.music.nativeapp.data.engine.LyricResult? {
        val hash = id.takeIf { it.length >= 16 && it.none { c -> c == '-' || c == '_' } }.orEmpty()
        val seconds = durationMs / 1000
        // 酷狗歌词搜索对全角括号等特殊字符很敏感（如「en（王翊恩）」直接搜不到），
        // 因此按「原歌手 → 去括号歌手 → 仅歌名」逐个变体重试。
        val stableSinger = singer.substringBefore('、').substringBefore('/').trim()
        val keywordVariants = listOf(
            "$stableSinger - $name",
            "${stableSinger.replace(Regex("[（(【\\[].*?[)）】\\]]"), "").trim()} - $name",
            name
        ).map(String::trim).filter(String::isNotBlank).distinct()

        var candidates: JSONArray? = null
        for (keyword in keywordVariants) {
            val text = buildString {
                append("http://lyrics.kugou.com/search?ver=1&man=yes&client=pc&keyword=")
                append(java.net.URLEncoder.encode(keyword, "UTF-8"))
                append("&hash=").append(hash)
                append("&timelength=").append(seconds)
                append("&lrctxt=1")
            }
            val array = runCatching { getJson(text).optJSONArray("candidates") }.getOrNull()
            if (array != null && array.length() > 0) {
                candidates = array
                break
            }
        }
        val list = candidates ?: return null
        // 搜索结果可能包含同名的翻唱/伴奏，优先选歌曲名与目标一致的条目。
        val targetName = normalizeSongName(name)
        val targetSinger = normalizeSongName(stableSinger)
        val scored = (0 until list.length()).mapNotNull { list.optJSONObject(it) }
        val first = scored.firstOrNull { item ->
            normalizeSongName(item.optString("song")) == targetName
        } ?: scored.firstOrNull { item ->
            val songName = normalizeSongName(item.optString("song"))
            val singerName = normalizeSongName(item.optString("singer"))
            songName.isNotBlank() && (songName.contains(targetName) || targetName.contains(songName)) &&
                (targetSinger.isBlank() || singerName.contains(targetSinger))
        } ?: scored.first()
        val downloadUrl = "http://lyrics.kugou.com/download?ver=1&client=pc" +
            "&id=${first.optString("id")}&accesskey=${java.net.URLEncoder.encode(first.optString("accesskey"), "UTF-8")}" +
            "&fmt=lrc&charset=utf8"
        val content = getJson(downloadUrl).optString("content")
        if (content.isBlank()) return null
        val decoded = runCatching { String(android.util.Base64.decode(content, android.util.Base64.DEFAULT), Charsets.UTF_8) }
            .getOrDefault(content)
        return cn.toside.music.nativeapp.data.engine.LyricResult(decoded)
    }

    private fun fetchQqLyric(songmid: String): cn.toside.music.nativeapp.data.engine.LyricResult? {
        val url = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg" +
            "?songmid=$songmid&g_tk=5381&loginUin=0&hostUin=0&format=json&inCharset=utf8&outCharset=utf-8&platform=yqq.json"
        val raw = getText(url, "Referer" to "https://y.qq.com/", "Cookie" to "qqmusic_key=;")
        val json = JSONObject(raw.substringAfter("(").substringBeforeLast(")"))
        val lrc = decodeBase64Text(json.optString("lyric"))
        val tlrc = decodeBase64Text(json.optString("trans"))
        return lrc.takeIf(String::isNotBlank)?.let { cn.toside.music.nativeapp.data.engine.LyricResult(it, tlrc) }
    }

    private fun fetchMiguLyric(id: String): cn.toside.music.nativeapp.data.engine.LyricResult? {
        val json = getJson(
            "https://c.musicapp.migu.cn/MIGUM3.0/v1.0/content/resourcejson/lyric?copyrightId=$id",
            *MIGU_HEADERS
        )
        val content = json.optJSONObject("data")?.optJSONArray("content") ?: return null
        val lrcLine = (0 until content.length()).mapNotNull { content.optJSONObject(it) }
            .firstOrNull { it.optString("type") == "2" || it.optString("content").contains("[") }
            ?.optString("content").orEmpty()
        return lrcLine.takeIf(String::isNotBlank)?.let { cn.toside.music.nativeapp.data.engine.LyricResult(it) }
    }

    /** 歌曲名归一化：去掉括号补充说明（(Live)/（DJ版）等）与空格，便于跨平台比对。 */
    internal fun normalizeSongName(raw: String): String = raw
        .replace(Regex("[\\(（\\[【].*?[\\)）\\]】]"), "")
        .replace("&nbsp;", " ")
        .replace(Regex("\\s+"), "")
        .trim()
        .lowercase()

    private fun decodeBase64Text(text: String): String {
        if (text.isBlank()) return ""
        return runCatching { String(android.util.Base64.decode(text, android.util.Base64.DEFAULT), Charsets.UTF_8) }
            .getOrDefault(text)
    }

    /** 平台时长字段单位不统一：秒与毫秒都归一到毫秒，避免错误放大 1000 倍。 */
    internal fun normalizeDurationMs(raw: Long): Long = when {
        raw <= 0L -> 0L
        raw < 100_000L -> raw * 1000L
        else -> raw
    }

    private fun firstArrayName(array: JSONArray?): String {
        if (array == null || array.length() == 0) return "未知歌手"
        return (0 until array.length()).mapNotNull { index ->
            array.optJSONObject(index)?.optString("name")?.takeIf { it.isNotBlank() }
        }.joinToString("、").ifBlank { "未知歌手" }
    }

    /**
     * 解析 音源脚本 音源脚本头部块注释中的 @name/@version/@author/@description，
     * 与 Aurora Music 的 matchInfo 行为保持一致：只读取首个块注释。
     */
    fun parseScriptHeader(script: String): ScriptHeaderInfo {
        val header = Regex("""^\s*/\*([\s\S]*?)\*/""").find(script)?.groupValues?.getOrNull(1) ?: return ScriptHeaderInfo()
        val values = mutableMapOf<String, String>()
        val pattern = Regex("""^\s*\*\s*@(\w+)\s+(.+)$""")
        header.lineSequence().forEach { line ->
            val match = pattern.find(line) ?: return@forEach
            val key = match.groupValues[1]
            if (key !in setOf("name", "version", "author", "description")) return@forEach
            values[key] = match.groupValues[2].trim()
        }
        return ScriptHeaderInfo(
            name = values["name"].orEmpty(),
            version = values["version"].orEmpty(),
            author = values["author"].orEmpty(),
            description = values["description"].orEmpty()
        )
    }

    fun parsePackageMetadata(jsonStr: String): SourcePackageInfo {
        return try {
            val obj = JSONObject(jsonStr)
            val name = obj.optString("name", "自定义音源")
            val version = obj.optString("version", "1.0.0")
            val author = obj.optString("author", "未知作者")
            val description = obj.optString("description", "无描述")
            val sources = mutableListOf<String>()
            val sourcesArr = obj.optJSONArray("sources")
            if (sourcesArr != null) {
                for (i in 0 until sourcesArr.length()) {
                    sources.add(sourcesArr.getString(i))
                }
            }
            SourcePackageInfo(name, version, author, description, sources)
        } catch (e: Exception) {
            SourcePackageInfo("自定义音源", "1.0.0", "未知作者", "自定义脚本", emptyList())
        }
    }

    /**
     * 设置页「清理缓存」：内存 LRU、磁盘链接缓存、换源候选与平台健康度一起清掉。
     *
     * 只清内存等于没清——磁盘里 24 小时的链接会被下次播放直接读回来，
     * 用户看到的现象就是「点了清除缓存没有任何变化」。
     */
    fun clearCache() {
        val cleared = cacheSize()
        urlCache.clear()
        runCatching {
            urlPrefs?.edit()?.clear()?.putInt(URL_CACHE_VERSION_KEY, URL_CACHE_VERSION)?.apply()
        }.onFailure { Log.w("SourceRepository", "清空磁盘链接缓存失败", it) }
        toggleCache.clear()
        platformFailures.clear()
        DebugLogStore.add("SOURCE", "已清理播放链接缓存 $cleared 条")
    }

    /**
     * 仅释放内存中的链接缓存。切源、删源、ViewModel 销毁这些场景用这个，
     * 磁盘缓存要留给下次启动继续命中，避免离线/限流时无法播放。
     */
    fun clearMemoryCache() {
        urlCache.clear()
    }

    /** 设置页展示的缓存条数：内存与磁盘取并集，同一首歌两个位置都命中只算一条。 */
    fun cacheSize(): Int {
        val memoryKeys = urlCache.snapshot().keys
        val persistedKeys = runCatching {
            urlPrefs?.all?.keys.orEmpty().filter { it != URL_CACHE_VERSION_KEY }
        }.getOrDefault(emptyList())
        return memoryKeys.union(persistedKeys).size
    }

    private companion object {
        /** QQ 歌单详情分页参数：单页 200 首，最多 25 页（5000 首）。 */
        const val QQ_PLAYLIST_PAGE_SIZE = 200
        const val QQ_PLAYLIST_MAX_PAGES = 25

        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        /** 平台连续失败后的冷却时间。 */
        const val PLATFORM_COOLDOWN_MS = 5 * 60 * 1000L

        /** 换源比对时剔除的空白与标点。 */
        val MATCH_STRIP_REGEX = Regex("[\\s'\".,，&、()（）`~\\-<>|/\\[\\]!！]")

        /** 多歌手分隔符，与 音源脚本的 singersRxp 保持一致。 */
        val SINGER_SPLIT_REGEX = Regex("[、&;；/,，|]")

        /**
         * 重复 JSON 转义遗留的连续反斜杠，仅当紧跟合法 \u / \U 序列首字符时折叠。
         * 例：酷我返回 \\\\u0026，解析后为 \\u0026，折叠成 \u0026 才能解码为 &。
         */
        val DOUBLE_ESCAPED_UNICODE_LEAD = Regex("""\\{2,}(?=[uU][0-9a-fA-F])""")

        /** 版本标记：两边必须同时出现或同时缺席，避免把伴奏/live 版当成原版换过去。 */
        val VERSION_TAGS = listOf("伴奏", "纯音乐", "remix", "live", "dj", "cover", "翻唱", "片段", "铃声")

        const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

        /** 发现页公开接口用的桌面浏览器 UA，与 音源脚本 request 默认头一致，避免被平台按客户端拒绝。 */
        const val DISCOVERY_UA =
            "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/69.0.3497.100 Safari/537.36"

        /** 持久化播放链接有效期：24 小时，避免签名过期链接长期使用。 */
        const val URL_CACHE_TTL_MS = 24L * 60 * 60 * 1000

        /** 缓存结构版本，变更后旧链接缓存整体失效。 */
        const val URL_CACHE_VERSION = 2
        const val URL_CACHE_VERSION_KEY = "cache_version"

        /** 音源脚本给出的「再试也没用」类拒绝：无账号、超额、无版权。 */
        val HARD_REJECT_MARKERS = listOf(
            "配额", "上限", "已用完", "认证", "未授权", "授权", "卡密", "密钥",
            "apikey", "api key", "无版权", "版权受限", "仅对认证", "401", "403", "429",
            "quota", "unauthorized", "forbidden", "too many requests"
        )

        /** 无歌曲音质元数据时的本地音质优先级，用于挑一个最接近的可播档位。 */
        val QUALITY_PREFERENCE = listOf("hires", "flac", "320k", "192k", "128k")

        /** 咪咕接口对 UA/Referer 有校验，与 Aurora Music 保持一致。 */
        val MIGU_HEADERS = arrayOf(
            "User-Agent" to
                "Mozilla/5.0 (iPhone; CPU iPhone OS 13_2_3 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/13.0.3 Mobile/15E148 Safari/604.1",
            "Referer" to "https://m.music.migu.cn/"
        )
    }
}

/** 与 Aurora Music 对齐的签名/加密工具，供网易歌单详情和 QQ 音乐搜索使用。 */
internal object AuroraCrypto {
    private const val EAPI_KEY = "e82ckenh8dichen8"
    private val TX_PART_1 = intArrayOf(23, 14, 6, 36, 16, 40, 7, 19)
    private val TX_PART_2 = intArrayOf(16, 1, 32, 12, 19, 27, 8, 5)
    private val TX_SCRAMBLE = intArrayOf(
        89, 39, 179, 150, 218, 82, 58, 252, 177, 52, 186, 123, 120, 64, 242, 133, 143, 161, 121, 179
    )

    fun eapi(path: String, data: String): String {
        val digest = md5("nobody${path}use${data}md5forencrypt")
        val plain = "$path-36cd479b6b5-$data-36cd479b6b5-$digest"
        val key = EAPI_KEY.encodeUtf8().base64().decodeBase64()!!.toByteArray()
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return ByteString.of(*encrypted).hex().uppercase(Locale.US)
    }

    fun zzcSign(text: String): String {
        val hash = ByteString.of(*MessageDigest.getInstance("SHA-1").digest(text.toByteArray(Charsets.UTF_8))).hex()
        val part1 = pickHash(hash, TX_PART_1)
        val part2 = pickHash(hash, TX_PART_2)
        val part3 = ByteArray(TX_SCRAMBLE.size) { index ->
            (TX_SCRAMBLE[index] xor hash.substring(index * 2, index * 2 + 2).toInt(16)).toByte()
        }
        val encoded = ByteString.of(*part3).base64().filterNot { it == '/' || it == '+' || it == '=' }
        return "zzc$part1$encoded$part2".lowercase(Locale.US)
    }

    private fun pickHash(hash: String, indexes: IntArray): String =
        indexes.filter { it < hash.length }.joinToString("") { hash[it].toString() }

    private fun md5(text: String): String =
        ByteString.of(*MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))).hex()
}

/**
 * 搜索请求的异常收敛：普通异常折叠成 [Result.failure]，协程取消原样抛出。
 *
 * 用单个 `catch (e: Exception)` 包住整个请求会把 [CancellationException] 一起吞掉，
 * 请求被新请求作废或 ViewModel 销毁后协程无法立即退出，结构化并发失效（Issue #IL1ZB6）。
 */
internal inline fun <T> guardSearchResult(
    label: String,
    query: String,
    block: () -> Result<T>
): Result<T> = try {
    block()
} catch (cancel: kotlinx.coroutines.CancellationException) {
    throw cancel
} catch (e: Exception) {
    Log.e("SourceRepository", "$label failed: $query", e)
    Result.failure(e)
}
