package cn.toside.music.nativeapp.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.toside.music.nativeapp.domain.model.PlayMode
import cn.toside.music.nativeapp.ui.mvi.PlaybackIntent
import cn.toside.music.nativeapp.ui.mvi.PlaybackUiState
import cn.toside.music.nativeapp.ui.navigation.BottomNavBar
import cn.toside.music.nativeapp.ui.navigation.Screen
import cn.toside.music.nativeapp.ui.player.PlayQueueBottomSheet
import cn.toside.music.nativeapp.ui.theme.AuroraMusicTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ComposeInteractionTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun bottomNavigationTapSelectsDestination() {
        var selected: Screen = Screen.Leaderboard
        composeRule.setContent {
            AuroraMusicTheme {
                BottomNavBar(currentScreen = selected, onTabSelected = { selected = it })
            }
        }

        composeRule.onNodeWithText("搜索").performClick()
        composeRule.runOnIdle { assertEquals(Screen.Search, selected) }
    }

    @Test
    fun emptyQueueExplainsHowToContinueAndCloseButtonWorks() {
        var lastIntent: PlaybackIntent? = null
        composeRule.setContent {
            AuroraMusicTheme {
                PlayQueueBottomSheet(
                    uiState = PlaybackUiState(playMode = PlayMode.LIST_LOOP),
                    onIntent = { lastIntent = it }
                )
            }
        }

        composeRule.onNodeWithText("队列还是空的，去搜索添加歌曲吧。").assertExists()
        composeRule.onNodeWithContentDescription("关闭").performClick()
        composeRule.runOnIdle {
            assertEquals(PlaybackIntent.SetQueueSheetOpen(false), lastIntent)
        }
    }
}
