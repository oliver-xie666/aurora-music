package cn.toside.music.nativeapp.data.player

import cn.toside.music.nativeapp.data.repository.SourceRepository
import cn.toside.music.nativeapp.domain.model.PlayerStatus
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.domain.player.PlaybackQueueManager
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

/**
 * 真机复现（2026-12-15）：播放 A 时点 B，取链/换源期间底栏与通知已显示 B，
 * 但 ExoPlayer 仍在播 A；onPlayerProgress 把 A 的进度持续写进 B 的状态，
 * MediaSession 停在 BUFFERING 且 position 一路增长。#IL31JS 只修了「取链返回 null」
 * 时的回滚，没覆盖取链进行中的窗口，也没覆盖播放准备失败/换源重试路径。
 *
 * 约定：只有 URL 真正交给播放器那一刻，界面才能把新歌当作「在播曲目」。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackResolveWindowTest {

    private val dispatcher = StandardTestDispatcher()
    private val scope = CoroutineScope(dispatcher)
    private lateinit var repository: SourceRepository
    private lateinit var player: NativeAudioPlayer
    private lateinit var engine: PlaybackEngine

    private val songA = SongItem(id = "1", name = "在播的歌", singer = "A", source = "kw", durationMs = 200_000L)
    private val songB = SongItem(id = "2", name = "新点的歌", singer = "B", source = "kg", durationMs = 263_000L)
    private val songC = SongItem(id = "3", name = "又点一首", singer = "C", source = "mg", durationMs = 240_000L)

    @Before
    fun setup() {
        Dispatchers.setMain(dispatcher)
        repository = mockk()
        every { repository.lastToggledSource } returns null
        player = mockk(relaxed = true)
        every { player.isPlaying() } returns true
        engine = PlaybackEngine(
            context = null,
            sourceRepository = repository,
            queueManager = PlaybackQueueManager(),
            scope = scope,
            audioPlayer = player
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun startPlayingA() {
        coEvery { repository.resolveAudioUrl(any<String>(), any<SongItem>(), any<String>()) } returns "https://cdn.example/a.mp3"
        engine.setQueue(listOf(songA, songB, songC), 0)
        dispatcher.scheduler.advanceUntilIdle()
        assertThat(engine.state.value.currentSong?.id).isEqualTo("1")
        verify(exactly = 1) { player.play(any()) }
    }

    @Test
    fun resolvingNewSongKeepsAudibleSongOnScreen() = runTest(dispatcher) {
        startPlayingA()
        val pending = CompletableDeferred<String?>()
        coEvery { repository.resolveAudioUrl(any<String>(), any<SongItem>(), any<String>()) } coAnswers { pending.await() }

        engine.playAt(2) // 用户点 songC，取链挂起（真机上可能长达数十秒）
        dispatcher.scheduler.advanceUntilIdle()

        val state = engine.state.value
        assertThat(state.currentSong?.id).isEqualTo("1")
        assertThat(state.pendingSong?.id).isEqualTo("3")
        assertThat(state.playerStatus).isEqualTo(PlayerStatus.PREPARING)
        verify(exactly = 1) { player.play(any()) }
    }

    @Test
    fun successfulResolvePublishesNewSongRightBeforePlay() = runTest(dispatcher) {
        startPlayingA()
        val pending = CompletableDeferred<String?>()
        coEvery { repository.resolveAudioUrl(any<String>(), any<SongItem>(), any<String>()) } coAnswers { pending.await() }

        engine.playAt(2)
        dispatcher.scheduler.advanceUntilIdle()
        assertThat(engine.state.value.currentSong?.id).isEqualTo("1")

        pending.complete("https://cdn.example/c.mp3")
        dispatcher.scheduler.advanceUntilIdle()

        val state = engine.state.value
        assertThat(state.currentSong?.id).isEqualTo("3")
        assertThat(state.pendingSong).isNull()
        assertThat(state.currentPositionMs).isEqualTo(0L)
        assertThat(state.durationMs).isEqualTo(240_000L)
        verify(exactly = 1) { player.play("https://cdn.example/c.mp3") }
    }

    @Test
    fun failedResolveClearsPendingAndKeepsAudibleSong() = runTest(dispatcher) {
        startPlayingA()
        val pending = CompletableDeferred<String?>()
        coEvery { repository.resolveAudioUrl(any<String>(), any<SongItem>(), any<String>()) } coAnswers { pending.await() }

        engine.playAt(2)
        dispatcher.scheduler.advanceUntilIdle()
        pending.complete(null)
        dispatcher.scheduler.advanceUntilIdle()

        val state = engine.state.value
        assertThat(state.currentSong?.id).isEqualTo("1")
        assertThat(state.pendingSong).isNull()
        assertThat(state.queue.map { it.id }).containsExactly("1", "2", "3").inOrder()
        verify(exactly = 1) { player.play(any()) }
    }

    @Test
    fun firstPlayFromIdleStillShowsNewSongImmediately() = runTest(dispatcher) {
        val pending = CompletableDeferred<String?>()
        coEvery { repository.resolveAudioUrl(any<String>(), any<SongItem>(), any<String>()) } coAnswers { pending.await() }

        engine.setQueue(listOf(songB), 0)
        dispatcher.scheduler.advanceUntilIdle()

        // 没有旧歌在出声，界面可以立即宣称新歌，避免点击后毫无反馈。
        assertThat(engine.state.value.currentSong?.id).isEqualTo("2")
        assertThat(engine.state.value.pendingSong).isNull()
    }

    @Test
    fun switchingSongsDuringResolveReplacesPendingSong() = runTest(dispatcher) {
        startPlayingA()
        val first = CompletableDeferred<String?>()
        val second = CompletableDeferred<String?>()
        var resolveCall = 0
        coEvery { repository.resolveAudioUrl(any<String>(), any<SongItem>(), any<String>()) } coAnswers {
            if (resolveCall++ == 0) first.await() else second.await()
        }

        engine.playAt(1)
        dispatcher.scheduler.advanceUntilIdle()
        assertThat(engine.state.value.pendingSong?.id).isEqualTo("2")

        engine.playAt(2)
        dispatcher.scheduler.advanceUntilIdle()
        assertThat(engine.state.value.pendingSong?.id).isEqualTo("3")
        assertThat(engine.state.value.currentSong?.id).isEqualTo("1")

        // 旧请求即便晚到也不能把界面切成已被放弃的歌。
        first.complete("https://cdn.example/b.mp3")
        dispatcher.scheduler.advanceUntilIdle()
        assertThat(engine.state.value.currentSong?.id).isEqualTo("1")
        verify(exactly = 1) { player.play(any()) }
    }

    @Test
    fun stopClearsPendingSong() = runTest(dispatcher) {
        startPlayingA()
        val pending = CompletableDeferred<String?>()
        coEvery { repository.resolveAudioUrl(any<String>(), any<SongItem>(), any<String>()) } coAnswers { pending.await() }

        engine.playAt(2)
        dispatcher.scheduler.advanceUntilIdle()
        engine.stop()
        pending.complete("https://cdn.example/c.mp3")
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(engine.state.value.currentSong).isNull()
        assertThat(engine.state.value.pendingSong).isNull()
        verify(exactly = 1) { player.play(any()) }
    }
}
