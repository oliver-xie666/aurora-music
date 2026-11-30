package cn.toside.music.nativeapp.domain.model

enum class SourceType(val id: String, val displayName: String, val tag: String) {
    KW("kw", "酷我音乐", "KW"),
    KG("kg", "酷狗音乐", "KG"),
    TX("tx", "QQ音乐", "TX"),
    WY("wy", "网易云", "WY"),
    MG("mg", "咪咕音乐", "MG"),
    CUSTOM("custom", "自定义音源", "JS");

    companion object {
        fun fromId(id: String): SourceType = entries.find { it.id.equals(id, ignoreCase = true) } ?: KW
    }
}
