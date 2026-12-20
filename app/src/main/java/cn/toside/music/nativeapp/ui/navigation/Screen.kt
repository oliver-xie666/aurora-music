package cn.toside.music.nativeapp.ui.navigation

import androidx.compose.ui.graphics.vector.ImageVector
import cn.toside.music.nativeapp.ui.theme.AppIcons

/**
 * 4 Primary Root Navigation Tabs aligned with docs/design/AURORA_MUSIC_UI_SPEC.md
 */
sealed class Screen(
    val route: String,
    val title: String,
    val icon: ImageVector
) {
    data object Leaderboard : Screen("leaderboard", "发现", AppIcons.Explore)
    data object Search : Screen("search", "搜索", AppIcons.Search)
    data object My : Screen("my", "我的", AppIcons.LibraryMusic)
    data object Local : Screen("local", "本地", AppIcons.Download)
    data object Settings : Screen("settings", "设置", AppIcons.Settings)

    companion object {
        val items: List<Screen>
            get() = listOf(Leaderboard, Search, My, Local, Settings)
    }
}
