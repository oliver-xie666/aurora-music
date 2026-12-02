package cn.toside.music.nativeapp.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import cn.toside.music.nativeapp.domain.model.AudioQuality
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import cn.toside.music.nativeapp.domain.model.SongItem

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
    val downloadsUnlocked: Boolean = false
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

            AppSettings(
                themeMode = themeMode,
                accentColorHex = accentHex,
                preferredQuality = preferredQuality,
                isVisualMotionEnabled = visualMotion,
                sleepTimerMinutes = sleepTimer,
                webDavEndpoint = webDavEp,
                webDavUsername = webDavUser,
                isDesktopLyricEnabled = desktopLyric,
                downloadsUnlocked = downloadsUnlocked
            )
        } else {
            initialSettings ?: AppSettings()
        }
        _settings = MutableStateFlow(loaded)
        _favoriteSongs = MutableStateFlow(readFavoriteSongs())
    }

    private fun readFavoriteSongs(): List<SongItem> = runCatching {
        val array = JSONArray(prefs?.getString("favorite_songs", "[]") ?: "[]")
        List(array.length()) { index ->
            val song = array.getJSONObject(index)
            SongItem(
                id = song.getString("id"),
                name = song.getString("name"),
                singer = song.optString("singer"),
                album = song.optString("album"),
                durationMs = song.optLong("durationMs"),
                picUrl = song.optString("picUrl").takeIf(String::isNotBlank),
                source = song.optString("source", "kw"),
                // Stream URLs may expire; re-resolve when a favorite is played.
                playUrl = null,
                quality = AudioQuality.fromString(song.optString("quality", "128k")),
                isLiked = true
            )
        }
    }.getOrDefault(emptyList())

    fun toggleFavorite(song: SongItem) {
        val current = _favoriteSongs.value.toMutableList()
        val index = current.indexOfFirst { it.id == song.id && it.source == song.source }
        if (index >= 0) current.removeAt(index) else current.add(song.copy(isLiked = true))
        _favoriteSongs.value = current
        val array = JSONArray().apply {
            current.forEach { item ->
                put(JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    put("singer", item.singer)
                    put("album", item.album)
                    put("durationMs", item.durationMs)
                    put("picUrl", item.picUrl)
                    put("source", item.source)
                    put("quality", item.quality.label)
                })
            }
        }
        prefs?.edit()?.putString("favorite_songs", array.toString())?.apply()
    }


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
}
