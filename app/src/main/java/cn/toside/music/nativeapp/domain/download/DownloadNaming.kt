package cn.toside.music.nativeapp.domain.download

import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.SongItem

/**
 * 下载文件命名与类型判定。抽成纯 Kotlin，便于在 JVM 单测中覆盖边界情况。
 */
object DownloadNaming {

    /** 各平台音质与容器格式无关，真正的扩展名以音频地址为准，这里只做兜底。 */
    private val KNOWN_EXTENSIONS = setOf("mp3", "flac", "m4a", "aac", "wav", "ogg", "ape")

    private val INVALID_CHARS = Regex("""[\\/:*?"<>|\u0000-\u001F]""")

    fun sanitize(raw: String): String {
        val cleaned = raw.replace(INVALID_CHARS, " ").replace(Regex("\\s+"), " ").trim().trim('.')
        return if (cleaned.length > 80) cleaned.substring(0, 80).trim() else cleaned
    }

    /** 文件名统一为「歌手 - 歌名.扩展名」，缺歌手时只用歌名。 */
    fun buildFileName(song: SongItem, extension: String): String {
        val name = sanitize(song.name).ifBlank { "未命名歌曲" }
        val singer = sanitize(song.singer)
        val base = if (singer.isBlank()) name else "$singer - $name"
        return "$base.$extension"
    }

    /**
     * 优先取音频地址里的扩展名：平台直链常是 m4a/aac，而音质标签只说明码率档次。
     * 地址无法判断时按音质兜底。
     */
    fun resolveExtension(url: String, quality: AudioQuality): String {
        val path = url.substringBefore('?').substringBefore('#')
        val candidate = path.substringAfterLast('.', "").lowercase()
        if (candidate in KNOWN_EXTENSIONS) return candidate
        return if (quality == AudioQuality.LOSSLESS || quality == AudioQuality.HI_RES) "flac" else "mp3"
    }

    fun mimeType(extension: String): String = when (extension.lowercase()) {
        "flac" -> "audio/flac"
        "m4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "wav" -> "audio/x-wav"
        "ogg" -> "audio/ogg"
        else -> "audio/mpeg"
    }

    /** 同名文件追加序号，避免覆盖已有下载。 */
    fun dedupe(fileName: String, exists: (String) -> Boolean): String {
        if (!exists(fileName)) return fileName
        val dot = fileName.lastIndexOf('.')
        val base = if (dot > 0) fileName.substring(0, dot) else fileName
        val ext = if (dot > 0) fileName.substring(dot) else ""
        var index = 1
        while (index < 1000) {
            val candidate = "$base ($index)$ext"
            if (!exists(candidate)) return candidate
            index++
        }
        return "$base (${System.currentTimeMillis()})$ext"
    }
}
