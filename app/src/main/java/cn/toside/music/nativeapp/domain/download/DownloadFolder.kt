package cn.toside.music.nativeapp.domain.download

/**
 * 下载目录的规范形态。
 *
 * 只接受相对外部存储的路径（如 `Music/Aurora`）。绝对路径与 `..` 段一律拒绝，
 * 避免把文件写到用户预期之外的位置，也避免 MediaStore 的 RELATIVE_PATH 拒绝写入。
 */
object DownloadFolder {

    const val DEFAULT = "Music/Aurora"

    /** 设置页给出的常用位置，第一个为默认。 */
    val presets: List<String> = listOf(
        DEFAULT,
        "Music",
        "Music/极光音乐",
        "Download/Aurora"
    )

    /**
     * 规范化目录；非法输入返回 null，由界面给出原因。
     */
    fun normalize(raw: String?): String? {
        if (raw == null) return null
        val cleaned = raw.trim()
            .replace('\\', '/')
            .trim('/')
            .split('/')
            .filter { it.isNotBlank() }
            .joinToString("/")
        if (cleaned.isEmpty()) return null
        if (cleaned.split('/').any { it == "." || it == ".." }) return null
        return cleaned
    }

    /** 目录的第一段决定低版本落在哪个公共目录（Music / Download …）。 */
    fun topSegment(folder: String): String = folder.substringBefore('/')

    /** 去掉第一段后的子路径，低版本用它拼出与高版本一致的层级。 */
    fun childPath(folder: String): String {
        val index = folder.indexOf('/')
        return if (index < 0) "" else folder.substring(index + 1)
    }
}
