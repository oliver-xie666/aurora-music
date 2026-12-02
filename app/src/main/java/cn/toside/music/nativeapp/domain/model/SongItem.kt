package cn.toside.music.nativeapp.domain.model

enum class AudioQuality(val label: String, val badge: String) {
    STANDARD("128k", "SD"),
    HIGH("320k", "HQ"),
    LOSSLESS("flac", "SQ"),
    HI_RES("hires", "Hi-Res");

    /** 列表里使用的音质短标签：Hi-Res 保留官方写法，其余按 320K / FLAC 展示。 */
    val tag: String get() = if (this == HI_RES) badge else label.uppercase()

    companion object {
        fun fromString(value: String): AudioQuality = when (value.lowercase()) {
            "320k" -> HIGH
            "flac" -> LOSSLESS
            "hires" -> HI_RES
            else -> STANDARD
        }
    }
}

/**
 * 音源脚本需要的平台补充字段，按 LX 契约的扁平 musicInfo 结构组织。
 */
data class SongMeta(
    val songmid: String = "",
    val albumId: String = "",
    val hash: String = "",
    val strMediaMid: String = "",
    val copyrightId: String = "",
    val albumName: String = "",
    val interval: String = "",
    val qualityHashes: Map<String, String> = emptyMap()
)

/**
 * Immutable Core Domain Song Entity
 */
data class SongItem(
    val id: String,
    val name: String,
    val singer: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val picUrl: String? = null,
    val source: String = "kw",
    val playUrl: String? = null,
    val quality: AudioQuality = AudioQuality.STANDARD,
    val isLiked: Boolean = false,
    val meta: SongMeta = SongMeta()
) {
    val formattedDuration: String
        get() = formatDuration(durationMs)

    companion object {
        fun formatDuration(ms: Long): String {
            if (ms <= 0L) return "00:00"
            val totalSeconds = ms / 1000
            val hours = totalSeconds / 3600
            val minutes = (totalSeconds % 3600) / 60
            val seconds = totalSeconds % 60
            return if (hours > 0) {
                String.format("%02d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format("%02d:%02d", minutes, seconds)
            }
        }
    }
}
