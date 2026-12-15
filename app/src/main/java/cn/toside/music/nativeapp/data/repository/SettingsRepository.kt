package cn.toside.music.nativeapp.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import cn.toside.music.nativeapp.domain.download.DownloadFolder
import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.FavoritePlaylist
import cn.toside.music.nativeapp.domain.model.FavoriteSongs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.domain.model.SongMeta
import cn.toside.music.nativeapp.domain.model.SourceType

enum class ThemeMode(val label: String, val desc: String) {
    DARK_GLASS("暗黑玻璃", "经典深空黑微透明毛玻璃"),
    OLED_BLACK("纯黑极夜", "纯黑省电低功耗模式"),
    AUTO_SYSTEM("跟随系统", "跟随系统深浅模式切换"),
    LIGHT("纯白通透", "现代清新通透模式")
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.DARK_GLASS,
    val accentColorHex: Long = 0xFF00E676, // Neon Aurora Green
    val preferredQuality: AudioQuality = AudioQuality.HIGH,
    val isVisualMotionEnabled: Boolean = true,
    val sleepTimerMinutes: Int = 0,
    val webDavEndpoint: String = "",
    val webDavUsername: String = "",
    val isDesktopLyricEnabled: Boolean = false,
    /** 下载能力是否已解锁；未解锁时界面不展示任何下载入口。 */
    val downloadsUnlocked: Boolean = false,
    /** 同时下载的任务数上限，取值 1~5。 */
    val downloadConcurrency: Int = 1,
    /** 下载落盘目录（相对外部存储），默认 Music/Aurora。 */
    val downloadFolder: String = "Music/Aurora"
)

/**
 * Repository managing user preferences, themes, audio quality priority and sync configs.
 * Persists user choices to SharedPreferences so selections survive app restarts.
 */
class SettingsRepository(
    private val context: Context? = null,
    initialSettings: AppSettings? = null
) {
    private val prefs: SharedPreferences? = try {
        context?.getSharedPreferences("aurora_settings_prefs", Context.MODE_PRIVATE)
    } catch (e: Throwable) {
        Log.w("SettingsRepository", "Failed to access SharedPreferences", e)
        null
    }

    private val _favoriteSongs: MutableStateFlow<List<SongItem>>
    val favoriteSongs: StateFlow<List<SongItem>>
        get() = _favoriteSongs.asStateFlow()

    /** 收藏的歌单（歌单本体，不含其曲目）。 */
    private val _favoritePlaylists: MutableStateFlow<List<FavoritePlaylist>>
    val favoritePlaylists: StateFlow<List<FavoritePlaylist>>
        get() = _favoritePlaylists.asStateFlow()

    private val _settings: MutableStateFlow<AppSettings>

    init {
        val loaded = if (prefs != null) {
            val modeName = prefs.getString("theme_mode", null)
            val themeMode = try {
                if (modeName != null) ThemeMode.valueOf(modeName) else ThemeMode.DARK_GLASS
            } catch (e: Throwable) {
                ThemeMode.DARK_GLASS
            }
            val accentHex = prefs.getLong("accent_hex", 0xFF00E676)
            val qualityName = prefs.getString("pref_quality", null)
            val preferredQuality = try {
                if (qualityName != null) AudioQuality.valueOf(qualityName) else AudioQuality.HIGH
            } catch (e: Throwable) {
                AudioQuality.HIGH
            }
            val visualMotion = prefs.getBoolean("visual_motion", true)
            val sleepTimer = prefs.getInt("sleep_timer", 0)
            val webDavEp = prefs.getString("webdav_endpoint", "") ?: ""
            val webDavUser = prefs.getString("webdav_user", "") ?: ""
            val desktopLyric = prefs.getBoolean("desktop_lyric", false)
            val downloadsUnlocked = prefs.getBoolean("downloads_unlocked", false)
            val downloadConcurrency = prefs.getInt("download_concurrency", 1)
            val downloadFolder = prefs.getString("download_folder", "Music/Aurora") ?: "Music/Aurora"

            AppSettings(
                themeMode = themeMode,
                accentColorHex = accentHex,
                preferredQuality = preferredQuality,
                isVisualMotionEnabled = visualMotion,
                sleepTimerMinutes = sleepTimer,
                webDavEndpoint = webDavEp,
                webDavUsername = webDavUser,
                isDesktopLyricEnabled = desktopLyric,
                downloadsUnlocked = downloadsUnlocked,
                downloadConcurrency = downloadConcurrency,
                downloadFolder = downloadFolder
            )
        } else {
            initialSettings ?: AppSettings()
        }
        _settings = MutableStateFlow(loaded)
        _favoriteSongs = MutableStateFlow(readFavoriteSongs())
        _favoritePlaylists = MutableStateFlow(readFavoritePlaylists())
    }

    private fun readFavoriteSongs(): List<SongItem> =
        decodeFavoriteSongs(prefs?.getString("favorite_songs", "[]"))

    fun toggleFavorite(song: SongItem) {
        val current = _favoriteSongs.value.toMutableList()
        val index = current.indexOfFirst { it.id == song.id && it.source == song.source }
        if (index >= 0) current.removeAt(index) else current.add(song.copy(isLiked = true))
        applyFavoriteSongs(current)
    }

    /**
     * 批量取消收藏曲目：只动 [favoriteSongs]，一次写入。
     *
     * 走域层纯函数按 `source + id` 匹配，因此调用方传进来的副本不必与列表条目完全一致。
     * 没有命中任何曲目时直接返回，避免无意义地重写整个 JSON。
     */
    fun removeLikedSongs(songs: List<SongItem>) {
        if (songs.isEmpty()) return
        val current = _favoriteSongs.value
        val updated = FavoriteSongs.removeAll(current, songs)
        if (updated.size == current.size) return
        applyFavoriteSongs(updated)
    }

    private fun applyFavoriteSongs(current: List<SongItem>) {
        _favoriteSongs.value = current
        prefs?.edit()?.putString("favorite_songs", encodeFavoriteSongs(current))?.apply()
    }

    private fun readFavoritePlaylists(): List<FavoritePlaylist> =
        decodeFavoritePlaylists(prefs?.getString("favorite_playlists", "[]"))

    /**
     * 收藏 / 取消收藏整张歌单。只动 [FavoritePlaylist] 列表，
     * 不会把歌单里的曲子写进 [favoriteSongs]——两者是彼此独立的收藏维度。
     */
    fun toggleFavoritePlaylist(playlist: FavoritePlaylist) {
        val updated = FavoritePlaylist.toggle(_favoritePlaylists.value, playlist)
        applyFavoritePlaylists(updated)
    }

    /** 批量取消收藏歌单：按 `source + id` 匹配移除，一次写入。 */
    fun removeFavoritePlaylists(playlists: List<FavoritePlaylist>) {
        if (playlists.isEmpty()) return
        val current = _favoritePlaylists.value
        val updated = FavoritePlaylist.removeAll(current, playlists)
        if (updated.size == current.size) return
        applyFavoritePlaylists(updated)
    }

    private fun applyFavoritePlaylists(playlists: List<FavoritePlaylist>) {
        _favoritePlaylists.value = playlists
        prefs?.edit()?.putString("favorite_playlists", encodeFavoritePlaylists(playlists))?.apply()
    }

    /** 判断歌单是否已收藏，供详情页渲染红心状态。 */
    fun isFavoritePlaylist(source: SourceType, id: String): Boolean =
        FavoritePlaylist.contains(_favoritePlaylists.value, source, id)


    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun updateThemeMode(mode: ThemeMode) {
        _settings.value = _settings.value.copy(themeMode = mode)
        prefs?.edit()?.putString("theme_mode", mode.name)?.apply()
    }

    fun updateAccentColor(colorHex: Long) {
        _settings.value = _settings.value.copy(accentColorHex = colorHex)
        prefs?.edit()?.putLong("accent_hex", colorHex)?.apply()
    }

    fun updatePreferredQuality(quality: AudioQuality) {
        _settings.value = _settings.value.copy(preferredQuality = quality)
        prefs?.edit()?.putString("pref_quality", quality.name)?.apply()
    }

    fun toggleVisualMotion(enabled: Boolean) {
        _settings.value = _settings.value.copy(isVisualMotionEnabled = enabled)
        prefs?.edit()?.putBoolean("visual_motion", enabled)?.apply()
    }

    fun setSleepTimer(minutes: Int) {
        val mins = minutes.coerceAtLeast(0)
        _settings.value = _settings.value.copy(sleepTimerMinutes = mins)
        prefs?.edit()?.putInt("sleep_timer", mins)?.apply()
    }

    fun updateWebDav(endpoint: String, username: String) {
        val ep = endpoint.trim()
        val user = username.trim()
        _settings.value = _settings.value.copy(
            webDavEndpoint = ep,
            webDavUsername = user
        )
        prefs?.edit()
            ?.putString("webdav_endpoint", ep)
            ?.putString("webdav_user", user)
            ?.apply()
    }

    fun toggleDesktopLyric(enabled: Boolean) {
        _settings.value = _settings.value.copy(isDesktopLyricEnabled = enabled)
        prefs?.edit()?.putBoolean("desktop_lyric", enabled)?.apply()
    }

    fun setDownloadsUnlocked(unlocked: Boolean) {
        _settings.value = _settings.value.copy(downloadsUnlocked = unlocked)
        prefs?.edit()?.putBoolean("downloads_unlocked", unlocked)?.apply()
    }

    /** 并发上限夹紧到 1~5，越界值不写入。 */
    fun setDownloadConcurrency(count: Int) {
        val safe = count.coerceIn(MIN_DOWNLOAD_CONCURRENCY, MAX_DOWNLOAD_CONCURRENCY)
        if (safe == _settings.value.downloadConcurrency) return
        _settings.value = _settings.value.copy(downloadConcurrency = safe)
        prefs?.edit()?.putInt("download_concurrency", safe)?.apply()
    }

    fun setDownloadFolder(folder: String) {
        val safe = DownloadFolder.normalize(folder) ?: return
        if (safe == _settings.value.downloadFolder) return
        _settings.value = _settings.value.copy(downloadFolder = safe)
        prefs?.edit()?.putString("download_folder", safe)?.apply()
    }

    companion object {
        const val MIN_DOWNLOAD_CONCURRENCY = 1
        const val MAX_DOWNLOAD_CONCURRENCY = 5
    }
}

// 收藏歌单的 JSON 编解码。
// 与收藏曲目（favorite_songs）并列存一份独立 key：歌单不是曲目，字段与生命周期都不同，
// 混在一个数组里会让「取消收藏歌单」误伤它下面的歌。
/**
 * 收藏曲目的持久化编解码。
 *
 * 取链关键字段（QQ 的 songmid、酷狗的 hash、咪咕的 copyrightId、各音质 hash）必须落盘：
 * 否则杀进程后从收藏再播同一首，音源脚本拿到的是纯数字 id，直接报「音源未能解析播放链接」。
 * 播放直链（playUrl）有意不写盘，避免过期链接被长期沿用。
 */
internal fun decodeFavoriteSongs(json: String?): List<SongItem> = runCatching {
    val array = JSONArray(json ?: "[]")
    buildList {
        for (index in 0 until array.length()) {
            val song = array.optJSONObject(index) ?: continue
            val id = song.optString("id")
            if (id.isBlank()) continue
            val meta = song.optJSONObject("meta")
            add(
                SongItem(
                    id = id,
                    name = song.optString("name"),
                    singer = song.optString("singer"),
                    album = song.optString("album"),
                    durationMs = song.optLong("durationMs"),
                    picUrl = song.optString("picUrl").takeIf(String::isNotBlank),
                    source = song.optString("source", "kw"),
                    playUrl = null,
                    quality = AudioQuality.fromString(song.optString("quality", "128k")),
                    meta = SongMeta(
                        songmid = meta?.optString("songmid").orEmpty(),
                        strMediaMid = meta?.optString("strMediaMid").orEmpty(),
                        albumId = meta?.optString("albumId").orEmpty(),
                        hash = meta?.optString("hash").orEmpty(),
                        copyrightId = meta?.optString("copyrightId").orEmpty(),
                        albumName = meta?.optString("albumName").orEmpty(),
                        interval = meta?.optString("interval").orEmpty(),
                        qualityHashes = meta?.optJSONObject("qualityHashes")?.let { hashes ->
                            buildMap {
                                for (key in hashes.keys()) {
                                    hashes.optString(key).takeIf(String::isNotBlank)?.let { put(key, it) }
                                }
                            }
                        }.orEmpty(),
                        // 旧版数据把声明音质写在顶层 qualities，继续兼容。
                        declaredQualities = meta?.optJSONArray("declaredQualities")?.let { arr ->
                            List(arr.length()) { arr.optString(it) }
                        }?.takeIf { it.isNotEmpty() }
                            ?: song.optJSONArray("qualities")?.let { arr ->
                                List(arr.length()) { arr.optString(it) }
                            }.orEmpty()
                    ),
                    isLiked = true
                )
            )
        }
    }
}.getOrDefault(emptyList())

internal fun encodeFavoriteSongs(songs: List<SongItem>): String {
    val array = JSONArray()
    songs.forEach { item ->
        array.put(
            JSONObject().apply {
                put("id", item.id)
                put("name", item.name)
                put("singer", item.singer)
                put("album", item.album)
                put("durationMs", item.durationMs)
                put("picUrl", item.picUrl)
                put("source", item.source)
                put("quality", item.quality.label)
                put(
                    "meta",
                    JSONObject().apply {
                        put("songmid", item.meta.songmid)
                        put("strMediaMid", item.meta.strMediaMid)
                        put("albumId", item.meta.albumId)
                        put("hash", item.meta.hash)
                        put("copyrightId", item.meta.copyrightId)
                        put("albumName", item.meta.albumName)
                        put("interval", item.meta.interval)
                        if (item.meta.qualityHashes.isNotEmpty()) {
                            put(
                                "qualityHashes",
                                JSONObject().apply {
                                    item.meta.qualityHashes.forEach { (key, value) -> put(key, value) }
                                }
                            )
                        }
                        if (item.meta.declaredQualities.isNotEmpty()) {
                            put("declaredQualities", JSONArray(item.meta.declaredQualities))
                        }
                    }
                )
                // 旧版 qualities 顶层字段继续写一份，兼容尚未升级的读取方。
                if (item.meta.declaredQualities.isNotEmpty()) {
                    put("qualities", JSONArray(item.meta.declaredQualities))
                }
            }
        )
    }
    return array.toString()
}

internal fun decodeFavoritePlaylists(json: String?): List<FavoritePlaylist> = runCatching {
    val array = JSONArray(json ?: "[]")
    buildList {
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            // 没有平台 ID 就无法重新打开，直接丢弃这条脏数据，不影响其余收藏。
            val id = item.optString("id")
            if (id.isBlank()) continue
            add(
                FavoritePlaylist(
                    id = id,
                    title = item.optString("title").ifBlank { "未命名歌单" },
                    // 旧数据 / 未知来源退到 KW，宁可展示错平台也不要丢收藏。
                    source = SourceType.fromId(item.optString("source", SourceType.KW.id)),
                    coverUrl = item.optString("coverUrl"),
                    description = item.optString("description"),
                    playCount = item.optLong("playCount", 0L),
                    songCount = item.optInt("songCount", 0),
                    savedAtMillis = item.optLong("savedAtMillis", 0L)
                )
            )
        }
    }
}.getOrDefault(emptyList())

internal fun encodeFavoritePlaylists(playlists: List<FavoritePlaylist>): String {
    val array = JSONArray()
    playlists.forEach { playlist ->
        array.put(
            JSONObject().apply {
                put("id", playlist.id)
                put("title", playlist.title)
                put("source", playlist.source.id)
                put("coverUrl", playlist.coverUrl)
                put("description", playlist.description)
                put("playCount", playlist.playCount)
                put("songCount", playlist.songCount)
                put("savedAtMillis", playlist.savedAtMillis)
            }
        )
    }
    return array.toString()
}

/**
 * 把打开着的歌单折成可持久化的收藏记录。
 * 曲目列表有意不落盘：歌单内容会变，重新打开时由平台详情接口取最新一份。
 */
internal fun OpenedPlaylist.toFavoritePlaylist(nowMillis: Long = System.currentTimeMillis()): FavoritePlaylist =
    FavoritePlaylist(
        id = id,
        title = title,
        source = source,
        coverUrl = coverUrl,
        description = description,
        playCount = playCount,
        songCount = songs.size,
        savedAtMillis = nowMillis
    )
