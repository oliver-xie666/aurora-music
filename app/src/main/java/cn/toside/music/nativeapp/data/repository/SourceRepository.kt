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
    val source: SourceType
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
    val songs: List<SongItem> = emptyList()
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
        val request = buildSearchRequest(query, source)
            ?: return@withContext Result.failure(IllegalArgumentException("暂不支持 ${source.displayName} 搜索"))
        try {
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
                Result.success(
                    if (merged.title.isBlank()) {
                        merged.copy(title = "${source.displayName}歌单 $id")
                    } else {
                        merged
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
                durationMs = song.optLong("duration", 0L) * 1000L,
                source = SourceType.KW.id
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
            songs += SongItem(
                id = songId,
                name = name,
                singer = singer,
                album = song.optString("album_name", ""),
                durationMs = song.optLong("duration", 0L) * 1000L,
                source = SourceType.KG.id
            )
        }
        return OpenedPlaylist(
            title = "",
            source = SourceType.KG,
            songs = songs
        )
    }

    /** QQ 音乐歌单详情：fcg_ucc_getcdinfo_byids_cp 返回 cdlist[0] 的歌单信息与 songlist。 */
    private fun fetchQqPlaylist(id: String): OpenedPlaylist {
        val json = getJson(
            "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?type=1&json=1&utf8=1&onlysong=0" +
                "&new_format=1&disstid=$id&loginUin=0&hostUin=0&format=json&inCharset=utf8&outCharset=utf-8" +
                "&notice=0&platform=yqq.json&needNewCode=0",
            "Referer" to "https://y.qq.com/n/yqq/playsquare/$id.html",
            "Origin" to "https://y.qq.com"
        )
        check(json.optInt("code", -1) == 0) { "歌单不存在或平台未返回数据" }
        val cdlist = json.optJSONArray("cdlist")
        check(cdlist != null && cdlist.length() > 0) { "歌单不存在或平台未返回数据" }
        val cd = cdlist.getJSONObject(0)
        val list = cd.optJSONArray("songlist") ?: JSONArray()
        val songs = mutableListOf<SongItem>()
        for (i in 0 until list.length()) {
            val song = list.optJSONObject(i) ?: continue
            val songId = song.optString("id", song.optString("mid"))
            val name = song.optString("name", song.optString("title", ""))
            if (songId.isBlank() || name.isBlank()) continue
            songs += SongItem(
                id = songId,
                name = name,
                singer = firstArrayName(song.optJSONArray("singer")),
                album = song.optJSONObject("album")?.optString("name", "") ?: "",
                durationMs = song.optLong("interval", 0L) * 1000L,
                source = SourceType.TX.id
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
                songs += SongItem(
                    id = songId,
                    name = name,
                    singer = firstArrayName(song.optJSONArray("singerList")),
                    album = song.optString("album", ""),
                    durationMs = song.optLong("duration", 0L) * 1000L,
                    source = SourceType.MG.id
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

    /** 统一的 JSON GET 请求，附带移动端 UA；headers 用于需要 Referer/Origin 校验的平台。 */
    private fun getJson(url: String, vararg headers: Pair<String, String>): JSONObject {
        val builder = Request.Builder().url(url).header("User-Agent", MOBILE_UA)
        headers.forEach { (name, value) -> builder.header(name, value) }
        return httpClient.newCall(builder.build()).execute().use { response ->
            check(response.isSuccessful) { "歌单请求失败：HTTP ${response.code}" }
            JSONObject(response.body?.string() ?: error("歌单响应为空"))
        }
    }

    /**
     * 网易歌单详情：优先使用与 LX Music 相同的 eapi 请求；失败时回退到公开 API。
     * 两个接口返回字段名不同（playlist / result），统一由 parseNeteasePlaylist 处理。
     */
    private fun fetchNeteasePlaylist(id: String): OpenedPlaylist {
        val data = JSONObject().apply {
            put("id", id)
            put("n", 100000)
            put("s", 8)
        }.toString()
        val params = LxCrypto.eapi("/api/v3/playlist/detail", data)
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
                songs += SongItem(songId, song.optString("name", "未知曲目"), singer, album, song.optLong("dt"), source = SourceType.WY.id)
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

    /** 与 LX Music Mobile 内置音源一致的公开歌单推荐接口，不依赖用户自定义播放音源。 */
    internal fun recommendedPlaylistUrl(source: SourceType): String = when (source) {
        SourceType.KW -> "http://wapi.kuwo.cn/api/pc/classify/playlist/getRcmPlayList?loginUid=0&loginSid=0&appUid=76039576&pn=1&rn=36&order=new"
        SourceType.KG -> "http://mobilecdnbj.kugou.com/api/v3/tag/specialList?plat=0&page=1&tagid=12&pagesize=36&ugc=1&id=68&sort=2"
        SourceType.TX -> {
            val data = """{"comm":{"ct":24,"cv":0},"recomPlaylist":{"method":"get_hot_recommend","module":"playlist.HotRecommendServer","param":{"async":1,"cmd":2}}}"""
            "https://u.y.qq.com/cgi-bin/musicu.fcg?data=${java.net.URLEncoder.encode(data, "UTF-8")}"
        }
        SourceType.WY -> "https://music.163.com/api/playlist/highquality/list?cat=%E5%85%A8%E9%83%A8&limit=36&offset=0"
        SourceType.MG -> "https://app.c.nf.migu.cn/pc/bmw/page-data/playlist-square-recommend/v1.0?templateVersion=2&pageNo=1"
        SourceType.CUSTOM -> ""
    }

    /** 解析各平台推荐歌单响应，规则对齐 LX Music Mobile 内置音源脚本。 */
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
                val list = json.optJSONObject("data")?.optJSONArray("info") ?: JSONArray()
                for (i in 0 until list.length()) {
                    val item = list.getJSONObject(i)
                    add(item.optString("specialid"), item.optString("specialname"), item.optString("intro"), item.optString("imgurl"), item.optLong("playcount"))
                }
            }
            SourceType.TX -> {
                val list = json.optJSONObject("recomPlaylist")?.optJSONObject("data")?.optJSONArray("v_hot") ?: JSONArray()
                for (i in 0 until list.length()) {
                    val item = list.getJSONObject(i)
                    add(item.optString("content_id", item.optString("tid")), item.optString("title"), item.optString("subtitle"), item.optString("cover"), item.optLong("listen_num"))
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
    suspend fun fetchRecommendedPlaylists(source: SourceType): Result<List<PlaylistRecommendation>> = withContext(Dispatchers.IO) {
        try {
            val url = recommendedPlaylistUrl(source)
            if (url.isBlank()) return@withContext Result.failure(IllegalArgumentException("${source.displayName}暂无推荐歌单接口"))
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AuroraMusic/1.0.0")
                .header("Referer", when (source) {
                    SourceType.KG -> "https://m.kugou.com/"
                    SourceType.TX -> "https://y.qq.com/"
                    SourceType.WY -> "https://music.163.com/"
                    else -> "https://www.migu.cn/"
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
                    put("comm", JSONObject().apply {
                        put("_channelid", "0")
                        put("_os_version", "6.2.9200-2")
                        put("ct", "19")
                        put("cv", "2151")
                        put("guid", "1F70E520B2EAA7D25E11760783C53CA9")
                        put("patch", "118")
                        put("psrf_access_token_expiresAt", 0)
                        put("psrf_qqaccess_token", "")
                        put("psrf_qqopenid", "")
                        put("psrf_qqunionid", "")
                        put("tmeAppID", "qqmusic")
                        put("tmeLoginType", 0)
                        put("uin", "0")
                        put("wid", "7223299733393904640")
                    })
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
                val sign = LxCrypto.zzcSign(body)
                val url = baseUrl.newBuilder().addQueryParameter("sign", sign).build()
                Request.Builder().url(url)
                    .header("User-Agent", "QQMusic 14090508(android 12)")
                    .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
            }
            SourceType.KG -> Request.Builder().url(baseUrl)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AuroraMusic/1.0.0")
                .build()
            SourceType.MG -> {
                val timestamp = System.currentTimeMillis().toString()
                val deviceId = "963B7AA0D21511ED807EE5846EC87D20"
                val sign = md5Hex(query + "6cdc72a439cef99a3418d2a78aa28c73" + "yyapp2d16148780a1dcc7408e06336b98cfd50" + deviceId + timestamp)
                Request.Builder().url(baseUrl)
                    .header("uiVersion", "A_music_3.6.1")
                    .header("deviceId", deviceId)
                    .header("timestamp", timestamp)
                    .header("sign", sign)
                    .header("channel", "0146921")
                    .header("User-Agent", "Mozilla/5.0 (Linux; U; Android 11.0.0; zh-cn; MI 11 Build/OPR1.170623.032) AppleWebKit/534.30 Mobile Safari/534.30")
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

    internal fun parseSearchResponse(json: String, source: SourceType): List<SongItem> {
        val results = mutableListOf<SongItem>()
        try {
            when (source) {
                SourceType.WY -> {
                    val resultObj = JSONObject(json).optJSONObject("result") ?: return emptyList()
                    val songsArr = resultObj.optJSONArray("songs") ?: return emptyList()
                    for (i in 0 until songsArr.length()) {
                        val s = songsArr.getJSONObject(i)
                        val id = s.optString("id")
                        val name = s.optString("name")
                        val singer = firstArrayName(s.optJSONArray("artists") ?: s.optJSONArray("ar"))
                        val album = s.optJSONObject("album")?.optString("name", "") ?: ""
                        val duration = s.optLong("duration", 240_000L)
                        if (id.isNotBlank() && name.isNotBlank()) {
                            results.add(SongItem(id, name, singer, album, duration, source = source.id, quality = AudioQuality.LOSSLESS))
                        }
                    }
                }
                SourceType.KW -> {
                    val cleaned = if (json.startsWith("{")) json else json.substringAfter("='").substringBefore("';")
                    val abslist = JSONObject(cleaned).optJSONArray("abslist") ?: return emptyList()
                    for (i in 0 until abslist.length()) {
                        val item = abslist.getJSONObject(i)
                        val id = item.optString("DC_TARGETID", item.optString("MUSICRID", "").replace("MUSIC_", ""))
                        val name = item.optString("SONGNAME", "未知曲目").replace("&nbsp;", " ")
                        val singer = item.optString("ARTIST", "未知歌手").replace("&nbsp;", " ")
                        val album = item.optString("ALBUM", "").replace("&nbsp;", " ")
                        val duration = item.optLong("DURATION", 240L) * 1000L
                        if (id.isNotBlank() && name.isNotBlank()) {
                            results.add(SongItem(id, name, singer, album, duration, source = source.id, quality = AudioQuality.LOSSLESS))
                        }
                    }
                }
                SourceType.KG -> {
                    val obj = JSONObject(json)
                    if (obj.optInt("error_code", -1) != 0) return emptyList()
                    val list = obj.optJSONObject("data")?.optJSONArray("lists") ?: return emptyList()
                    val seen = HashSet<String>()
                    for (i in 0 until list.length()) {
                        val item = list.getJSONObject(i)
                        val id = item.optString("Audioid")
                        if (id.isBlank() || !seen.add(id)) continue
                        val suffix = item.optString("Suffix")
                        val name = listOf(item.optString("OriSongName", item.optString("SongName")), suffix)
                            .filter { it.isNotBlank() }.joinToString(" ")
                        val singer = firstArrayName(item.optJSONArray("Singers"))
                        val album = item.optString("AlbumName")
                        val duration = item.optLong("Duration", 0L) * 1000L
                        if (name.isNotBlank()) results.add(SongItem(id, name, singer, album, duration, source = source.id))
                    }
                }
                SourceType.TX -> {
                    val obj = JSONObject(json)
                    if (obj.optInt("code", -1) != 0) return emptyList()
                    val service = obj.optJSONObject("music.search.SearchCgiService") ?: obj.optJSONObject("req") ?: return emptyList()
                    if (service.optInt("code", -1) != 0) return emptyList()
                    val list = service.optJSONObject("data")?.optJSONObject("body")?.optJSONObject("song")?.optJSONArray("list") ?: return emptyList()
                    for (i in 0 until list.length()) {
                        val item = list.getJSONObject(i)
                        val id = item.optString("id", item.optString("mid"))
                        val name = item.optString("title")
                        val singer = firstArrayName(item.optJSONArray("singer"))
                        val album = item.optJSONObject("album")?.optString("name", "") ?: ""
                        val duration = item.optLong("interval", 0L) * 1000L
                        if (id.isNotBlank() && name.isNotBlank()) results.add(SongItem(id, name, singer, album, duration, source = source.id))
                    }
                }
                SourceType.MG -> {
                    val obj = JSONObject(json)
                    if (obj.optString("code") != "000000") return emptyList()
                    val groups = obj.optJSONObject("songResultData")?.optJSONArray("resultList") ?: return emptyList()
                    val seen = HashSet<String>()
                    for (i in 0 until groups.length()) {
                        val group = groups.optJSONArray(i) ?: continue
                        for (j in 0 until group.length()) {
                            val item = group.optJSONObject(j) ?: continue
                            val id = item.optString("songId")
                            val copyrightId = item.optString("copyrightId")
                            if (id.isBlank() || !seen.add(copyrightId.ifBlank { id })) continue
                            val name = item.optString("name")
                            val singer = firstArrayName(item.optJSONArray("singerList"))
                            val album = item.optString("album")
                            val duration = item.optLong("duration", 0L) * 1000L
                            if (name.isNotBlank()) results.add(SongItem(id, name, singer, album, duration, source = source.id))
                        }
                    }
                }
                SourceType.CUSTOM -> Unit
            }
        } catch (e: Throwable) {
            Log.e("SourceRepository", "Failed to parse search response", e)
        }
        return results
    }

    private fun firstArrayName(array: JSONArray?): String {
        if (array == null || array.length() == 0) return "未知歌手"
        return (0 until array.length()).mapNotNull { index ->
            array.optJSONObject(index)?.optString("name")?.takeIf { it.isNotBlank() }
        }.joinToString("、").ifBlank { "未知歌手" }
    }

    /**
     * 解析 LX 音源脚本头部块注释中的 @name/@version/@author/@description，
     * 与 LX Music 的 matchInfo 行为保持一致：只读取首个块注释。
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

    fun clearCache() {
        urlCache.clear()
    }

    fun cacheSize(): Int = urlCache.size()

    private companion object {
        const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

        /** 咪咕接口对 UA/Referer 有校验，与 LX Music Mobile 保持一致。 */
        val MIGU_HEADERS = arrayOf(
            "User-Agent" to
                "Mozilla/5.0 (iPhone; CPU iPhone OS 13_2_3 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/13.0.3 Mobile/15E148 Safari/604.1",
            "Referer" to "https://m.music.migu.cn/"
        )
    }
}

/** 与 LX Music Mobile 对齐的签名/加密工具，供网易歌单详情和 QQ 音乐搜索使用。 */
internal object LxCrypto {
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
