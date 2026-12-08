package cn.toside.music.nativeapp.ui.player

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.data.repository.DebugLogStore
import cn.toside.music.nativeapp.domain.model.PlayMode
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.domain.ui.PlayerLayout
import cn.toside.music.nativeapp.domain.ui.ResponsiveLayoutResolver
import cn.toside.music.nativeapp.ui.mvi.PlaybackIntent
import cn.toside.music.nativeapp.ui.mvi.PlaybackUiState
import cn.toside.music.nativeapp.ui.theme.AppIcons
import cn.toside.music.nativeapp.ui.theme.AuroraTheme
import cn.toside.music.nativeapp.ui.theme.MonoTimeStyle
import kotlin.math.roundToInt

/**
 * Full Screen Immersive Vinyl & Lyric Player Modal Container (Z: 400).
 * Supports Android system edge back gesture, downward swipe dismissal, and fluid spring animations.
 *
 * 响应式布局（详见 [ResponsiveLayoutResolver]）：
 * - [PlayerLayout.STACKED]：手机竖屏，封面在上、控制在下，与改造前一致；
 * - [PlayerLayout.SPLIT]：平板 / 车机 / 电视，左封面、右控制。车机 1920×720 折算仅约 480dp 高，
 *   单列堆叠会把 310dp 唱片挤到溢出，分栏后垂直空间宽裕。
 *
 * 唱片直径随可用高度收缩：矮屏 190dp、分栏 280dp、常规 310dp。
 */
@Composable
fun FullPlayerSheet(
    uiState: PlaybackUiState,
    onIntent: (PlaybackIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val song = uiState.currentSong ?: return
    val context = LocalContext.current
    var isLyricMode by remember { mutableStateOf(false) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    // Intercept Android System Predictive Back Gesture
    BackHandler(enabled = true) {
        onIntent(PlaybackIntent.SetFullPlayerOpen(false))
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .offset { IntOffset(0, offsetY.roundToInt()) }
            .draggable(
                state = rememberDraggableState { delta ->
                    if (delta > 0 || offsetY > 0) {
                        offsetY = (offsetY + delta).coerceAtLeast(0f)
                    }
                },
                orientation = Orientation.Vertical,
                onDragStopped = { velocity ->
                    if (offsetY > 300f || velocity > 1000f) {
                        onIntent(PlaybackIntent.SetFullPlayerOpen(false))
                    } else {
                        offsetY = 0f
                    }
                }
            )
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        AuroraTheme.colors.playerBackground,
                        AuroraTheme.colors.bgBase,
                        AuroraTheme.colors.bgSurface
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val layoutSpec = ResponsiveLayoutResolver.resolve(maxWidth.value, maxHeight.value)
            val isSplit = layoutSpec.playerLayout == PlayerLayout.SPLIT
            val discSize: Dp = when {
                layoutSpec.isCompactHeight -> 190.dp
                isSplit -> 280.dp
                else -> 310.dp
            }

            if (isSplit) {
                SplitPlayerContent(
                    song = song,
                    uiState = uiState,
                    isLyricMode = isLyricMode,
                    onIntent = onIntent,
                    onEnterLyric = { isLyricMode = true },
                    onSwitchToVinyl = { isLyricMode = false },
                    discSize = discSize,
                    context = context
                )
            } else {
                StackedPlayerContent(
                    song = song,
                    uiState = uiState,
                    isLyricMode = isLyricMode,
                    onIntent = onIntent,
                    onEnterLyric = { isLyricMode = true },
                    onSwitchToVinyl = { isLyricMode = false },
                    discSize = discSize,
                    context = context
                )
            }
        }
    }
}

/** 手机竖屏：单列纵向堆叠，保持改造前的布局与间距。 */
@Composable
private fun StackedPlayerContent(
    song: SongItem,
    uiState: PlaybackUiState,
    isLyricMode: Boolean,
    onIntent: (PlaybackIntent) -> Unit,
    onEnterLyric: () -> Unit,
    onSwitchToVinyl: () -> Unit,
    discSize: Dp,
    context: Context
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        PlayerTopBar(
            song = song,
            isLiked = song.isLiked,
            onCollapse = { onIntent(PlaybackIntent.SetFullPlayerOpen(false)) },
            onToggleLike = { onIntent(PlaybackIntent.ToggleLike(song.id)) }
        )

        PlayerErrorBlock(uiState = uiState, context = context)

        Spacer(modifier = Modifier.height(10.dp))

        HeroArea(
            uiState = uiState,
            isLyricMode = isLyricMode,
            onIntent = onIntent,
            onEnterLyric = onEnterLyric,
            onSwitchToVinyl = onSwitchToVinyl,
            discSize = discSize,
            modifier = Modifier.weight(1f).fillMaxWidth()
        )

        PlayerSeekBlock(uiState = uiState, onIntent = onIntent)

        Spacer(modifier = Modifier.height(12.dp))

        PlayerControlsBlock(
            uiState = uiState,
            onIntent = onIntent,
            modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)
        )
    }
}

/** 平板 / 车机 / 电视：左封面、右信息与控制。 */
@Composable
private fun SplitPlayerContent(
    song: SongItem,
    uiState: PlaybackUiState,
    isLyricMode: Boolean,
    onIntent: (PlaybackIntent) -> Unit,
    onEnterLyric: () -> Unit,
    onSwitchToVinyl: () -> Unit,
    discSize: Dp,
    context: Context
) {
    Row(
        modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HeroArea(
            uiState = uiState,
            isLyricMode = isLyricMode,
            onIntent = onIntent,
            onEnterLyric = onEnterLyric,
            onSwitchToVinyl = onSwitchToVinyl,
            discSize = discSize,
            modifier = Modifier.weight(1.15f).fillMaxHeight()
        )

        Spacer(modifier = Modifier.width(40.dp))

        Column(
            modifier = Modifier.weight(1f).fillMaxHeight().padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            PlayerTopBar(
                song = song,
                isLiked = song.isLiked,
                onCollapse = { onIntent(PlaybackIntent.SetFullPlayerOpen(false)) },
                onToggleLike = { onIntent(PlaybackIntent.ToggleLike(song.id)) }
            )

            PlayerErrorBlock(uiState = uiState, context = context)

            Spacer(modifier = Modifier.weight(1f))

            PlayerSeekBlock(uiState = uiState, onIntent = onIntent)

            Spacer(modifier = Modifier.height(12.dp))

            PlayerControlsBlock(
                uiState = uiState,
                onIntent = onIntent,
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
            )
        }
    }
}

/** 封面 / 歌词切换区，两种布局共用。 */
@Composable
private fun HeroArea(
    uiState: PlaybackUiState,
    isLyricMode: Boolean,
    onIntent: (PlaybackIntent) -> Unit,
    onEnterLyric: () -> Unit,
    onSwitchToVinyl: () -> Unit,
    discSize: Dp,
    modifier: Modifier = Modifier
) {
    val spinDegrees = rememberVinylSpinDegrees(isPlaying = uiState.isPlaying)

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = isLyricMode,
            transitionSpec = { heroSwitchTransition(toLyric = targetState) },
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize(),
            label = "vinylLyricToggle"
        ) { showLyric ->
            if (showLyric) {
                BilingualLyricView(
                    lyrics = uiState.lyrics,
                    activeLyricIndex = uiState.activeLyricIndex,
                    onLyricClick = { targetMs -> onIntent(PlaybackIntent.SeekTo(targetMs)) },
                    onSwitchToVinyl = onSwitchToVinyl
                )
            } else {
                // 两种状态统一铺满切换区：容器尺寸恒定，切换时不会先塌陷再弹出，这是「生硬」的主因。
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    VinylHeroView(
                        isPlaying = uiState.isPlaying,
                        coverSong = uiState.currentSong,
                        onVinylClick = onEnterLyric,
                        spinDegrees = spinDegrees,
                        discSize = discSize
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "轻触唱片切换双语歌词 (下滑收起)",
                        color = AuroraTheme.colors.textTertiary,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

/** 收起 / 曲目信息 / 收藏，两种布局共用。 */
@Composable
private fun PlayerTopBar(
    song: SongItem,
    isLiked: Boolean,
    onCollapse: () -> Unit,
    onToggleLike: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth().height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(onClick = onCollapse) {
            Icon(
                imageVector = AppIcons.KeyboardArrowDown,
                contentDescription = "收起播放器",
                tint = AuroraTheme.colors.textPrimary,
                modifier = Modifier.size(32.dp)
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = song.name,
                color = AuroraTheme.colors.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${song.singer} • ${song.source.uppercase()}",
                color = AuroraTheme.colors.textSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        IconButton(onClick = onToggleLike) {
            Icon(
                imageVector = if (isLiked) AppIcons.Favorite else AppIcons.FavoriteBorder,
                contentDescription = "收藏",
                tint = if (isLiked) Color(0xFFFF5252) else AuroraTheme.colors.textSecondary,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

/** 播放错误提示与排障日志复制入口。 */
@Composable
private fun PlayerErrorBlock(uiState: PlaybackUiState, context: Context) {
    if (uiState.errorMessage.isNullOrBlank()) return
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = uiState.errorMessage.orEmpty(),
            color = AuroraTheme.colors.accentPrimary,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
        )
        androidx.compose.material3.TextButton(onClick = {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Aurora Playback Debug Log", DebugLogStore.snapshot("PLAYER")))
            Toast.makeText(context, "播放调试日志已复制", Toast.LENGTH_SHORT).show()
        }) { Text("复制播放排障日志", fontSize = 11.sp) }
    }
}

/** 进度条与时间。 */
@Composable
private fun PlayerSeekBlock(
    uiState: PlaybackUiState,
    onIntent: (PlaybackIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Slider(
            value = uiState.progressRatio,
            onValueChange = { ratio ->
                val targetMs = (ratio * uiState.durationMs).toLong()
                onIntent(PlaybackIntent.SeekTo(targetMs))
            },
            colors = SliderDefaults.colors(
                thumbColor = AuroraTheme.colors.accentPrimary,
                activeTrackColor = AuroraTheme.colors.accentPrimary,
                inactiveTrackColor = AuroraTheme.colors.borderGlass
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = SongItem.formatDuration(uiState.currentPositionMs),
                style = MonoTimeStyle,
                color = AuroraTheme.colors.textSecondary
            )
            Text(
                text = SongItem.formatDuration(uiState.durationMs),
                style = MonoTimeStyle,
                color = AuroraTheme.colors.textSecondary
            )
        }
    }
}

/** 循环模式 / 上一首 / 播放暂停 / 下一首 / 队列。 */
@Composable
private fun PlayerControlsBlock(
    uiState: PlaybackUiState,
    onIntent: (PlaybackIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val modeIcon = when (uiState.playMode) {
            PlayMode.LIST_LOOP -> AppIcons.Repeat
            PlayMode.SINGLE_LOOP -> AppIcons.RepeatOne
            PlayMode.SHUFFLE -> AppIcons.Shuffle
        }
        IconButton(onClick = { onIntent(PlaybackIntent.TogglePlayMode) }) {
            Icon(
                imageVector = modeIcon,
                contentDescription = "循环模式",
                tint = AuroraTheme.colors.textSecondary,
                modifier = Modifier.size(24.dp)
            )
        }

        IconButton(onClick = { onIntent(PlaybackIntent.Previous) }) {
            Icon(
                imageVector = AppIcons.SkipPrevious,
                contentDescription = "上一首",
                tint = AuroraTheme.colors.textPrimary,
                modifier = Modifier.size(36.dp)
            )
        }

        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(AuroraTheme.colors.accentPrimary)
                .clickable { onIntent(PlaybackIntent.TogglePlayPause) },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (uiState.isPlaying) AppIcons.Pause else AppIcons.PlayArrow,
                contentDescription = if (uiState.isPlaying) "暂停" else "播放",
                tint = Color.Black,
                modifier = Modifier.size(34.dp)
            )
        }

        IconButton(onClick = { onIntent(PlaybackIntent.Next) }) {
            Icon(
                imageVector = AppIcons.SkipNext,
                contentDescription = "下一首",
                tint = AuroraTheme.colors.textPrimary,
                modifier = Modifier.size(36.dp)
            )
        }

        IconButton(onClick = { onIntent(PlaybackIntent.SetQueueSheetOpen(true)) }) {
            Icon(
                imageVector = AppIcons.QueueMusic,
                contentDescription = "播放队列",
                tint = AuroraTheme.colors.textSecondary,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

/** 进场时长：略长于出场，保证有重叠、中间不空拍。 */
private const val HeroEnterDurationMs = 280

/** 出场时长：短促退出，让用户立刻看到新内容。 */
private const val HeroExitDurationMs = 160

/**
 * 封面 / 歌词切换的过渡：淡入淡出叠加小幅纵向位移（Material「共享轴」思路）。
 *
 * 进场内容从下方推上来后停稳，退场内容向上让位；回到封面时方向相反。
 * 全程容器尺寸不变（两个分支都铺满），所以不会再出现原先那种「先塌陷再弹出」的硬切。
 */
private fun heroSwitchTransition(toLyric: Boolean): ContentTransform {
    val incoming = fadeIn(tween(HeroEnterDurationMs, easing = FastOutSlowInEasing)) +
        slideInVertically(tween(HeroEnterDurationMs, easing = FastOutSlowInEasing)) { height ->
            if (toLyric) height / 10 else -height / 10
        }
    val outgoing = fadeOut(tween(HeroExitDurationMs, easing = FastOutLinearInEasing)) +
        slideOutVertically(tween(HeroExitDurationMs, easing = FastOutLinearInEasing)) { height ->
            if (toLyric) -height / 14 else height / 14
        }

    return incoming togetherWith outgoing
}
