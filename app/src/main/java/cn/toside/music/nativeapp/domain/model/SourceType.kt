package cn.toside.music.nativeapp.domain.model

enum class SourceType(val id: String, val displayName: String, val tag: String) {
    KW("kw", "酷我音乐", "KW"),
    KG("kg", "酷狗音乐", "KG"),
    TX("tx", "QQ音乐", "TX"),
    WY("wy", "网易云", "WY"),
    MG("mg", "咪咕音乐", "MG"),
    CUSTOM("custom", "自定义音源", "JS");

    companion object {
        /** 本地已下载曲目使用的来源标识，与在线平台并列但不参与发现与换源。 */
        const val LOCAL_ID = "local"

        fun fromId(id: String): SourceType = entries.find { it.id.equals(id, ignoreCase = true) } ?: KW

        /** 界面上的来源短标签；本地曲目不冒充任何平台。 */
        fun tagOf(id: String): String =
            if (id.equals(LOCAL_ID, ignoreCase = true)) "本地" else fromId(id).tag

        fun isLocal(id: String): Boolean = id.equals(LOCAL_ID, ignoreCase = true)
    }
}
