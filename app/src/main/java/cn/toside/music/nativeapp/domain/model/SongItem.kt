package cn.toside.music.nativeapp.domain.model

enum class AudioQuality(val label: String, val badge: String) {
    STANDARD("128k", "SD"),
    HIGH("320k", "HQ"),
    LOSSLESS("flac", "SQ"),
    HI_RES("hires", "Hi-Res");

    /** 列表里使用的音质短标签：Hi-Res 保留官方写法，其余按 320K / FLAC 展示。 */
    val tag: String get() = if (this == HI_RES) badge else label.uppercase()

    /** 平台与脚本使用的音质标识，与 [label] 一致但单独成函数方便映射。 */
    val token: String get() = label

    companion object {
        fun fromString(value: String): AudioQuality = fromToken(value) ?: STANDARD

        /**
         * 把平台/脚本的音质标识映射成枚举；无法识别时返回 null，
         * 让调用方能区分「不认识」与「就是 128k」。
         */
        fun fromToken(value: String): AudioQuality? = when (value.trim().lowercase()) {
            "128k", "128", "mp3128", "standard" -> STANDARD
            "192k", "192" -> HIGH
            "320k", "320", "mp3h", "high" -> HIGH
            "flac", "alflac", "lossless", "sq" -> LOSSLESS
            "flac24bit", "hires", "hi-res", "hi_res", "master" -> HI_RES
            else -> null
        }
    }
}

/**
 * 音源脚本需要的平台补充字段，按 音源脚本 契约的扁平 musicInfo 结构组织。
 */
data class SongMeta(
    val songmid: String = "",
    val albumId: String = "",
    val hash: String = "",
    val strMediaMid: String = "",
    val copyrightId: String = "",
    val albumName: String = "",
    val interval: String = "",
    val qualityHashes: Map<String, String> = emptyMap(),
    /** 平台直接声明的可用音质标识（如酷我歌单的 formats），与 [qualityHashes] 互为补充。 */
    val declaredQualities: List<String> = emptyList()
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

    /**
     * 该曲目在当前平台实际可选的音质，按从高到低排列。
     *
     * 空列表表示平台没有声明能力，界面此时回退到全部四档：
     * 宁可为用户保留一个可能失败的选项，也不要凭猜测砍掉能用的音质。
     */
    val availableQualities: List<AudioQuality>
        get() {
            val tokens = meta.qualityHashes.keys + meta.declaredQualities
            val mapped = tokens.mapNotNull(AudioQuality::fromToken).distinct()
            if (mapped.isEmpty()) return emptyList()
            // 酷我能把无损资源供给 Hi-Res 通道，声明了无损就同时保留 Hi-Res。
            val withHiRes = if (AudioQuality.LOSSLESS in mapped) mapped + AudioQuality.HI_RES else mapped
            return AudioQuality.entries.filter { it in withHiRes }
        }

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
