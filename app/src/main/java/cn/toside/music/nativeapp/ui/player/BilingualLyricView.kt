package cn.toside.music.nativeapp.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.domain.model.LyricLine
import cn.toside.music.nativeapp.domain.player.LyricScrollPlanner
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/**
 * Immersive Bilingual Synchronized Lyric Stream (Screen 04).
 * Features smooth auto-scrolling to active line, neon glow styling, and tap-to-switch.
 */
@Composable
fun BilingualLyricView(
    lyrics: List<LyricLine>,
    activeLyricIndex: Int,
    onLyricClick: (Long) -> Unit,
    onSwitchToVinyl: () -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    var lastScrolledIndex by remember { mutableStateOf<Int?>(null) }

    // 当前行跟随：首次进入瞬时定位，之后逐行推进才用动画，远距离跳转也瞬时定位。
    LaunchedEffect(activeLyricIndex, lyrics.size) {
        val targetIndex = LyricScrollPlanner.targetIndex(activeLyricIndex, lyrics.size)
        if (targetIndex == LyricScrollPlanner.NO_TARGET) return@LaunchedEffect
        when {
            LyricScrollPlanner.shouldAnimate(lastScrolledIndex, targetIndex) ->
                listState.animateScrollToItem(targetIndex)

            lastScrolledIndex != targetIndex -> listState.scrollToItem(targetIndex)
        }
        lastScrolledIndex = targetIndex
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clickable(onClick = onSwitchToVinyl),
        contentAlignment = Alignment.Center
    ) {
        if (lyrics.isEmpty()) {
            Text(
                text = "纯音乐，请欣赏\n(轻触切换唱片视界)",
                color = AuroraTheme.colors.textSecondary,
                fontSize = 15.sp,
                textAlign = TextAlign.Center
            )
        } else {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(vertical = 120.dp, horizontal = 24.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(
                    items = lyrics,
                    key = { index, line -> "lyric_${line.timeMs}_$index" },
                    contentType = { _, _ -> "lyric_line" }
                ) { index, line ->
                    val isActive = index == activeLyricIndex

                    val textColor by animateColorAsState(
                        targetValue = if (isActive) AuroraTheme.colors.accentPrimary else AuroraTheme.colors.textSecondary.copy(alpha = 0.45f),
                        animationSpec = tween(250),
                        label = "lyricTextColor"
                    )

                    val fontSize = if (isActive) 19.sp else 15.sp
                    val fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onLyricClick(line.timeMs) },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = line.text,
                            color = textColor,
                            fontSize = fontSize,
                            fontWeight = fontWeight,
                            textAlign = TextAlign.Center
                        )
                        if (!line.translation.isNullOrBlank()) {
                            Text(
                                text = line.translation,
                                color = textColor.copy(alpha = if (isActive) 0.8f else 0.35f),
                                fontSize = if (isActive) 14.sp else 12.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
