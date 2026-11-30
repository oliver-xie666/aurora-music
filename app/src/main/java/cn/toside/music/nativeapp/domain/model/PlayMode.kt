package cn.toside.music.nativeapp.domain.model

enum class PlayMode(val label: String, val iconName: String) {
    LIST_LOOP("列表循环", "repeat"),
    SINGLE_LOOP("单曲循环", "repeat_one"),
    SHUFFLE("随机播放", "shuffle");

    fun next(): PlayMode = when (this) {
        LIST_LOOP -> SINGLE_LOOP
        SINGLE_LOOP -> SHUFFLE
        SHUFFLE -> LIST_LOOP
    }
}
