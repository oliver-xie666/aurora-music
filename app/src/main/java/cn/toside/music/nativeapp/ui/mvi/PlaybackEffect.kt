package cn.toside.music.nativeapp.ui.mvi

/**
 * Single-fire side-effects observed by the UI layer (Toasts, scroll animations, etc.)
 */
sealed interface PlaybackEffect {
    data class ShowToast(val message: String) : PlaybackEffect
    data class ScrollLyricTo(val lineIndex: Int) : PlaybackEffect
    data class NavigateTo(val route: String) : PlaybackEffect

    /** 需要重建界面以让新解锁的入口生效。 */
    data object RelaunchApp : PlaybackEffect
}
