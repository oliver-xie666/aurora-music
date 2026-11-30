package cn.toside.music.nativeapp.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import cn.toside.music.nativeapp.data.cache.LruMemoryCache
import cn.toside.music.nativeapp.data.engine.SourceEngine
import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.domain.model.SourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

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
    val source: SourceType
)

data class PlatformPlaylists(
    val source: SourceType,
    val playlists: List<PlaylistRecommendation>,
    val error: String? = null
)

enum class SourceOrigin(val label: String) {
    LOCAL("本地脚本"), ONLINE("在线订阅")
}

/**
 * Sound Source Repository managing online subscriptions, local scripts, music search, and LRU cache.
 * Fully persists subscriptions and loaded package metadata to survive app restarts.
 */
class SourceRepository(
    private val sourceEngine: SourceEngine,
    private val urlCache: LruMemoryCache<String, String> = LruMemoryCache(maxEntries = 200),
    private val context: Context? = null
) {
    private val prefs: SharedPreferences? = try {
        context?.getSharedPreferences("aurora_source_prefs", Context.MODE_PRIVATE)
    } catch (e: Throwable) {
        Log.w("SourceRepository", "Failed to access SharedPreferences", e)
        null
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
                ?: "脚本执行失败或未完成 LX 音源初始化"
            DebugLogStore.add("SOURCE", "音源脚本加载失败：$lastSourceError")
        }
        if (success) {
            DebugLogStore.add("SOURCE", "音源初始化成功：${sourceEngine.currentSourceName}，平台=${sourceEngine.supportedSources.joinToString()}")
            val meta = if (!packageMetaJson.isNullOrBlank()) {
                parsePackageMetadata(packageMetaJson)
            } else {
                SourcePackageInfo(
                    name = if (sourceEngine.currentSourceName.isNotBlank() && sourceEngine.currentSourceName != "未加载音源") {
                        sourceEngine.currentSourceName
                    } else "自定义音源",
                    version = "1.0.0",
                    author = "自定义音源",
                    description = "用户自定义脚本",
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

            // Only interpret an explicit manifest as metadata. LX Mobile subscriptions commonly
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
                Result.failure(IllegalStateException(lastSourceError ?: "脚本执行失败或未完成 LX 音源初始化"))
            }
        } catch (e: Throwable) {
            DebugLogStore.add("SOURCE", "在线音源下载/解析失败：${e::class.java.simpleName}: ${e.message}")
            Result.failure(e)
        }
    }

    /**
     * High-speed direct native streaming audio resolver.
     * Guaranteed playback fallback for KW (Kuwo) and WY (Netease).
     */
    suspend fun resolveDirectAudioUrl(source: String, songId: String, quality: String): String? = withContext(Dispatchers.IO) {
        try {
            val src = source.lowercase().trim()
            val cleanId = songId.trim()
            when (src) {
                "kw" -> {
                    // Kuwo Anti.s Direct High-Bitrate MP3 URL Generator
                    val kwRid = if (cleanId.startsWith("MUSIC_")) cleanId else "MUSIC_$cleanId"
                    val requestUrl = "http://antiserver.kuwo.cn/anti.s?type=convert_url&rid=$kwRid&format=mp3&response=url"
                    val request = Request.Builder()
                        .url(requestUrl)
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                        .build()
                    val response = httpClient.newCall(request).execute()
                    val rawBody = response.body?.string()?.trim() ?: ""
                    if (rawBody.startsWith("http://") || rawBody.startsWith("https://")) {
                        Log.i("SourceRepository", "Resolved direct KW MP3 stream: $rawBody")
                        return@withContext rawBody
                    }
                }
                "wy" -> {
                    // Netease Direct 320kbps MP3 Media Stream (Auto-redirect supported by MediaPlayer)
                    val wyId = cleanId.replace(Regex("[^0-9]"), "")
                    if (wyId.isNotBlank()) {
                        val directStreamUrl = "http://music.163.com/song/media/outer/url?id=$wyId.mp3"
                        Log.i("SourceRepository", "Resolved direct WY stream: $directStreamUrl")
                        return@withContext directStreamUrl
                    }
                }
            }
            null
        } catch (e: Throwable) {
            Log.e("SourceRepository", "Failed in resolveDirectAudioUrl for source=$source id=$songId", e)
            null
        }
    }

    suspend fun resolveAudioUrl(source: String, songId: String, quality: String): String? {
        val cacheKey = "$source:$songId:$quality"
        val cached = urlCache.get(cacheKey)
        if (!cached.isNullOrBlank()) {
            return cached
        }

        // 1. Try script resolution first
        var resolved = try {
            sourceEngine.resolveUrl(source, songId, quality)
        } catch (e: Throwable) {
            Log.w("SourceRepository", "sourceEngine.resolveUrl exception", e)
            null
        }

        // 2. If null, invoke high-speed direct native resolver fallback
        if (resolved.isNullOrBlank()) {
            resolved = resolveDirectAudioUrl(source, songId, quality)
        }

        if (!resolved.isNullOrBlank()) {
            urlCache.put(cacheKey, resolved)
        } else {
            Log.w("SourceRepository", "Unable to resolve audio url for song $songId ($source)")
        }
        return resolved
    }

    /**
     * Fetch real online music search results across platforms.
     */
    suspend fun searchMusic(query: String, source: SourceType = SourceType.KW): List<SongItem> =
        searchMusicResult(query, source).getOrDefault(emptyList())

    suspend fun searchMusicResult(query: String, source: SourceType = SourceType.KW): Result<List<SongItem>> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext Result.success(emptyList())
        val url = buildSearchUrl(query, source)
            ?: return@withContext Result.failure(IllegalArgumentException("暂不支持 ${source.displayName} 搜索"))
        try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .build()
            val songs = httpClient.newCall(request).execute().use { response ->
                check(response.isSuccessful) { "搜索请求失败：HTTP ${response.code}" }
                val json = response.body?.string() ?: error("搜索响应为空")
                parseSearchResponse(json, source)
            }
            Result.success(songs)
        } catch (e: Exception) {
            Log.e("SourceRepository", "Search failed for query: $query", e)
            Result.failure(e)
        }
    }

    /**
     * Fetch real leaderboard songs for the active platform.
     */
    suspend fun fetchLeaderboard(source: SourceType = SourceType.KW): List<SongItem> =
        fetchLeaderboardResult(source).getOrDefault(emptyList())

    suspend fun fetchLeaderboardResult(source: SourceType = SourceType.KW): Result<List<SongItem>> =
        searchMusicResult("热歌", source)

    suspend fun openPlaylist(source: SourceType, linkOrId: String): Result<Pair<String, List<SongItem>>> = withContext(Dispatchers.IO) {
        try {
            val value = linkOrId.trim()
            require(value.isNotEmpty()) { "请输入歌单链接或 ID" }
            val id = extractPlaylistId(source, value)
            val request = when (source) {
                SourceType.KW -> Request.Builder().url("https://kuwo.cn/api/www/playlist/playListInfo?pid=$id&pn=1&rn=100&httpsStatus=1")
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AuroraMusic/1.0.0").build()
                SourceType.WY -> Request.Builder().url("https://music.163.com/api/playlist/detail?id=$id&limit=100&offset=0")
                    .header("Referer", "https://music.163.com/").build()
                else -> return@withContext Result.failure(IllegalArgumentException("${source.displayName}暂未接入歌单详情接口"))
            }
            val result = httpClient.newCall(request).execute().use { response ->
                check(response.isSuccessful) { "歌单请求失败：HTTP ${response.code}" }
                val json = JSONObject(response.body?.string() ?: error("歌单响应为空"))
                val songs = mutableListOf<SongItem>()
                val title: String
                if (source == SourceType.KW) {
                    val data = json.optJSONObject("data") ?: error(json.optString("msg", "歌单不存在或平台未返回数据"))
                    title = data.optString("name", data.optString("title", "歌单 $id"))
                    val list = data.optJSONArray("musicList") ?: data.optJSONArray("musiclist") ?: data.optJSONArray("data") ?: JSONArray()
                    for (i in 0 until list.length()) {
                        val song = list.optJSONObject(i) ?: continue
                        val songId = song.optString("rid", song.optString("id"))
                        if (songId.isNotBlank()) songs += SongItem(songId, song.optString("name", song.optString("title", "未知曲目")), song.optString("artist", song.optString("artistName", "未知歌手")), song.optString("album", ""), song.optLong("duration", 0L) * 1000L, source = source.id)
                    }
                } else {
                    val playlist = json.optJSONObject("playlist") ?: error(json.optString("message", "歌单不存在或平台未返回数据"))
                    title = playlist.optString("name", "歌单 $id")
                    val list = playlist.optJSONObject("tracks")?.optJSONArray("tracks") ?: playlist.optJSONArray("tracks") ?: JSONArray()
                    for (i in 0 until list.length()) {
                        val song = list.optJSONObject(i) ?: continue
                        val artists = song.optJSONArray("ar") ?: song.optJSONArray("artists")
                        val singer = artists?.optJSONObject(0)?.optString("name", "未知歌手") ?: "未知歌手"
                        songs += SongItem(song.optString("id"), song.optString("name", "未知曲目"), singer, song.optJSONObject("al")?.optString("name", "") ?: "", song.optLong("dt"), source = source.id)
                    }
                }
                title to songs
            }
            if (result.second.isEmpty()) Result.failure(IllegalStateException("歌单已打开，但平台没有返回歌曲")) else Result.success(result)
        } catch (error: Exception) { Result.failure(error) }
    }

    private fun extractPlaylistId(source: SourceType, value: String): String {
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
        val pathId = uri.path.orEmpty().substringAfterLast('/').takeIf { it.matches(Regex("[A-Za-z0-9_-]+")) }
        val id = when (source) {
            SourceType.KW -> query["pid"] ?: pathId
            SourceType.WY -> query["id"] ?: pathId
            else -> null
        }
        return id?.takeIf { it.isNotBlank() } ?: throw IllegalArgumentException("无法从链接解析${source.displayName}歌单 ID；请检查所选平台标签")
    }

    suspend fun fetchAllPlatformPlaylists(): List<PlatformPlaylists> = withContext(Dispatchers.IO) {
        listOf(SourceType.KW, SourceType.KG, SourceType.TX, SourceType.WY, SourceType.MG).map { source ->
            async {
                val result = fetchRecommendedPlaylists(source)
                result.fold(
                    onSuccess = { PlatformPlaylists(source, it) },
                    onFailure = { PlatformPlaylists(source, emptyList(), it.message ?: "推荐歌单暂不可用") }
                )
            }
        }.awaitAll()
    }

    /** Fetch public provider recommendations independently from user-installed playback sources. */
    suspend fun fetchRecommendedPlaylists(source: SourceType): Result<List<PlaylistRecommendation>> = withContext(Dispatchers.IO) {
        try {
            val request = when (source) {
                SourceType.KW -> return@withContext Result.failure(IllegalStateException("酷我推荐接口当前拒绝匿名请求，暂无推荐数据。可使用“打开歌单”输入已有歌单链接或 ID。"))
                SourceType.KG -> Request.Builder()
                    .url("https://mobilecdnbj.kugou.com/api/v3/tag/specialList?plat=0&page=1&tagid=12&pagesize=12&ugc=1&id=68&sort=2")
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AuroraMusic/1.0.0")
                    .header("Referer", "https://m.kugou.com/").build()
                SourceType.TX -> {
                    val data = """{"comm":{"ct":24,"cv":0},"recomPlaylist":{"method":"get_hot_recommend","module":"playlist.HotRecommendServer","param":{"async":1,"cmd":2}}}"""
                    Request.Builder().url("https://u.y.qq.com/cgi-bin/musicu.fcg?data=${java.net.URLEncoder.encode(data, "UTF-8")}")
                        .header("Referer", "https://y.qq.com/").header("User-Agent", "Mozilla/5.0").build()
                }
                SourceType.WY -> Request.Builder()
                    .url("https://music.163.com/api/playlist/highquality/list?cat=%E5%85%A8%E9%83%A8&limit=12&")
                    .header("Referer", "https://music.163.com/").build()
                SourceType.MG, SourceType.CUSTOM -> return@withContext Result.failure(IllegalArgumentException("${source.displayName}暂无推荐歌单接口"))
            }
            DebugLogStore.add("DISCOVERY", "请求 ${source.displayName} 推荐歌单")
            val playlists = httpClient.newCall(request).execute().use { response ->
                DebugLogStore.add("DISCOVERY", "${source.displayName} 推荐歌单响应 HTTP ${response.code}")
                check(response.isSuccessful) { "推荐歌单请求失败：HTTP ${response.code}" }
                val json = JSONObject(response.body?.string() ?: error("推荐歌单响应为空"))
                when (source) {
                    SourceType.KW -> {
                        val data = json.optJSONObject("data")
                        val list = data?.optJSONArray("data") ?: data?.optJSONArray("list") ?: JSONArray()
                        if (list.length() == 0 && (json.has("success") || json.has("message"))) error(json.optString("message", "酷我没有返回推荐歌单"))
                        List(list.length()) { index ->
                            val item = list.getJSONObject(index)
                            PlaylistRecommendation(
                                id = item.optString("id", item.optString("pid")),
                                name = item.optString("name", item.optString("title", "未命名歌单")),
                                description = item.optString("intro", item.optString("description")),
                                coverUrl = item.optString("pic", item.optString("cover")),
                                playCount = item.optLong("listencnt", item.optLong("playCount")),
                                source = source
                            )
                        }
                    }
                    SourceType.KG -> {
                        val data = json.optJSONObject("data")
                        val list = data?.optJSONArray("info") ?: data?.optJSONArray("special_list") ?: data?.optJSONArray("list") ?: JSONArray()
                        List(list.length()) { index ->
                            val item = list.getJSONObject(index)
                            PlaylistRecommendation(
                                id = item.optString("specialid", item.optString("special_id")),
                                name = item.optString("specialname", item.optString("name")),
                                description = item.optString("intro"), coverUrl = item.optString("imgurl").replace("{size}", "400"),
                                playCount = item.optLong("playcount"), source = source
                            )
                        }
                    }
                    SourceType.TX -> {
                        val list = json.optJSONObject("recomPlaylist")?.optJSONObject("data")?.optJSONArray("v_hot") ?: JSONArray()
                        if (list.length() == 0) error("QQ音乐没有返回推荐歌单（API code=${json.optInt("code", -1)}）")
                        List(list.length()) { index ->
                            val item = list.getJSONObject(index)
                            PlaylistRecommendation(
                                id = item.optString("content_id", item.optString("tid")),
                                name = item.optString("title", item.optString("name")),
                                description = item.optString("subtitle"), coverUrl = item.optString("cover"),
                                playCount = item.optLong("listen_num"), source = source
                            )
                        }
                    }
                    SourceType.WY -> {
                        val list = json.optJSONArray("playlists")
                            ?: json.optJSONObject("playlists")?.optJSONArray("playlists")
                            ?: JSONArray()
                        List(list.length()) { index ->
                            val item = list.getJSONObject(index)
                            PlaylistRecommendation(
                                id = item.optString("id"), name = item.optString("name"),
                                description = item.optString("description"), coverUrl = item.optString("coverImgUrl"),
                                playCount = item.optLong("playCount"), source = source
                            )
                        }
                    }
                    else -> emptyList()
                }.filter { it.id.isNotBlank() && it.name.isNotBlank() }
            }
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
        SourceType.WY -> "https://music.163.com/api/search/get/web".toHttpUrl().newBuilder()
            .addQueryParameter("s", query)
            .addQueryParameter("type", "1")
            .addQueryParameter("offset", "0")
            .addQueryParameter("total", "true")
            .addQueryParameter("limit", "30")
            .build()
        else -> null
    }

    internal fun requireHttpUrl(value: String): okhttp3.HttpUrl {
        val parsed = value.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("无效的 HTTP/HTTPS URL")
        require(parsed.scheme == "http" || parsed.scheme == "https") { "仅支持 HTTP/HTTPS URL" }
        return parsed
    }

    internal fun parseSearchResponse(json: String, source: SourceType): List<SongItem> {
        val results = mutableListOf<SongItem>()
        try {
            if (source == SourceType.WY) {
                val obj = JSONObject(json)
                val resultObj = obj.optJSONObject("result") ?: return emptyList()
                val songsArr = resultObj.optJSONArray("songs") ?: return emptyList()
                for (i in 0 until songsArr.length()) {
                    val s = songsArr.getJSONObject(i)
                    val id = s.optString("id")
                    val name = s.optString("name")
                    val artistsArr = s.optJSONArray("artists")
                    val singer = if (artistsArr != null && artistsArr.length() > 0) {
                        artistsArr.getJSONObject(0).optString("name", "未知歌手")
                    } else "未知歌手"
                    val album = s.optJSONObject("album")?.optString("name", "") ?: ""
                    val duration = s.optLong("duration", 240_000L)

                    results.add(
                        SongItem(
                            id = id,
                            name = name,
                            singer = singer,
                            album = album,
                            durationMs = duration,
                            source = source.id,
                            quality = AudioQuality.LOSSLESS
                        )
                    )
                }
            } else {
                // Kuwo / Default parser
                val cleaned = if (json.startsWith("{")) json else json.substringAfter("='").substringBefore("';")
                val obj = JSONObject(cleaned)
                val abslist = obj.optJSONArray("abslist")
                if (abslist != null) {
                    for (i in 0 until abslist.length()) {
                        val item = abslist.getJSONObject(i)
                        val id = item.optString("DC_TARGETID", item.optString("MUSICRID", "").replace("MUSIC_", ""))
                        val name = item.optString("SONGNAME", "未知曲目").replace("&nbsp;", " ")
                        val singer = item.optString("ARTIST", "未知歌手").replace("&nbsp;", " ")
                        val album = item.optString("ALBUM", "").replace("&nbsp;", " ")
                        val duration = item.optLong("DURATION", 240L) * 1000L

                        if (id.isNotBlank() && name.isNotBlank()) {
                            results.add(
                                SongItem(
                                    id = id,
                                    name = name,
                                    singer = singer,
                                    album = album,
                                    durationMs = duration,
                                    source = source.id,
                                    quality = AudioQuality.LOSSLESS
                                )
                            )
                        }
                    }
                }
            }
        } catch (e: Throwable) {
            Log.e("SourceRepository", "Failed to parse search response", e)
        }
        return results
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

    fun clearCache() {
        urlCache.clear()
    }

    fun cacheSize(): Int = urlCache.size()
}
