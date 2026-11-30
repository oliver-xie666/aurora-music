package cn.toside.music.nativeapp.domain.model

enum class PlayerStatus {
    IDLE,
    PREPARING,
    BUFFERING,
    PLAYING,
    PAUSED,
    STOPPED,
    ERROR;

    val isPlaying: Boolean
        get() = this == PLAYING

    val isBufferingOrPreparing: Boolean
        get() = this == BUFFERING || this == PREPARING
}
