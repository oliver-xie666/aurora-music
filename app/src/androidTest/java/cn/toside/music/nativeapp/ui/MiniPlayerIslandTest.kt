package cn.toside.music.nativeapp.ui

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.toside.music.nativeapp.domain.model.PlayerStatus
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.ui.mvi.PlaybackIntent
import cn.toside.music.nativeapp.ui.mvi.PlaybackUiState
import cn.toside.music.nativeapp.ui.player.MiniPlayerIsland
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 迷你播放栏的交互契约：上一首 / 下一首按钮只切歌，不应误触整个胶囊的「打开全屏」。
 */
@RunWith(AndroidJUnit4::class)
class MiniPlayerIslandTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun render(intents: MutableList<PlaybackIntent>) {
        val song = SongItem(id = "1", name = "测试歌曲", singer = "测试歌手")
        composeRule.setContent {
            MiniPlayerIsland(
                uiState = PlaybackUiState(
                    currentSong = song,
                    playerStatus = PlayerStatus.PLAYING
                ),
                onIntent = { intents += it }
            )
        }
    }

    @Test
    fun nextButtonSkipsTrackWithoutOpeningFullPlayer() {
        val intents = mutableListOf<PlaybackIntent>()
        render(intents)

        composeRule.onNodeWithContentDescription("下一首").performClick()

        composeRule.runOnIdle {
            assertEquals(listOf(PlaybackIntent.Next), intents)
        }
    }

    @Test
    fun previousButtonGoesBackWithoutOpeningFullPlayer() {
        val intents = mutableListOf<PlaybackIntent>()
        render(intents)

        composeRule.onNodeWithContentDescription("上一首").performClick()

        composeRule.runOnIdle {
            assertEquals(listOf(PlaybackIntent.Previous), intents)
        }
    }

    @Test
    fun transportButtonsDispatchOnlyTheirOwnIntent() {
        val intents = mutableListOf<PlaybackIntent>()
        render(intents)

        composeRule.onNodeWithContentDescription("上一首").performClick()
        composeRule.onNodeWithContentDescription("下一首").performClick()

        composeRule.runOnIdle {
            assertEquals(listOf(PlaybackIntent.Previous, PlaybackIntent.Next), intents)
        }
    }

    /**
     * 三枚触控控件必须达到无障碍最小触控区（Material 3 为 48dp）：
     * 底栏只有 58dp 高，若按钮按图标 20dp / 视觉 32dp 给命中区，
     * 单手握持时极易点空或点错相邻控件。
     */
    @Test
    fun transportButtonsMeetMinimumTouchTarget() {
        render(mutableListOf())

        // 播放中显示的是「暂停」图标，三枚控件的描述因此是 上一首 / 暂停 / 下一首。
        listOf("上一首", "暂停", "下一首").forEach { label ->
            composeRule.onNodeWithContentDescription(label)
                .assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp)
        }
    }
}
