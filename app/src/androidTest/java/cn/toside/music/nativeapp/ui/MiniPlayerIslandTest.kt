package cn.toside.music.nativeapp.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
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
 * 迷你播放栏的交互契约：新增的“下一首”按钮只切歌，不应误触整个胶囊的“打开全屏”。
 */
@RunWith(AndroidJUnit4::class)
class MiniPlayerIslandTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun nextButtonSkipsTrackWithoutOpeningFullPlayer() {
        val intents = mutableListOf<PlaybackIntent>()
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

        composeRule.onNodeWithContentDescription("下一首").performClick()

        composeRule.runOnIdle {
            assertEquals(listOf(PlaybackIntent.Next), intents)
        }
    }
}
