package cn.toside.music.nativeapp.data.player

import cn.toside.music.nativeapp.data.repository.SourceRepository
import cn.toside.music.nativeapp.domain.model.PlayMode
import cn.toside.music.nativeapp.domain.model.PlayerStatus
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.domain.player.PlaybackQueueManager
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.mockk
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

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackEngineTest {

    private val testDispatcher = StandardTestDispatcher()
    private val testScope = CoroutineScope(testDispatcher)
    private lateinit var engine: PlaybackEngine

    private val songs = listOf(
        SongItem(id = "1", name = "Song 1", singer = "A", durationMs = 200_000L),
        SongItem(id = "2", name = "Song 2", singer = "B", durationMs = 180_000L),
        SongItem(id = "3", name = "Song 3", singer = "C", durationMs = 240_000L)
    )

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        val sourceRepository = mockk<SourceRepository>()
        coEvery { sourceRepository.resolveAudioUrl(any<String>(), any<SongItem>(), any<String>()) } returns null
        engine = PlaybackEngine(
            context = null,
            sourceRepository = sourceRepository,
            queueManager = PlaybackQueueManager(),
            scope = testScope
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun setQueuePublishesCurrentSongAndUnavailableState() = runTest(testDispatcher) {
        engine.setQueue(songs, startIndex = 0)
        testDispatcher.scheduler.advanceUntilIdle()

        val state = engine.state.value
        assertThat(state.queue).hasSize(3)
        assertThat(state.currentSong?.id).isEqualTo("1")
        assertThat(state.durationMs).isEqualTo(200_000L)
        assertThat(state.playerStatus).isEqualTo(PlayerStatus.ERROR)
    }

    @Test
    fun nextAndPreviousMoveQueueWithoutAudioPlayer() = runTest(testDispatcher) {
        engine.setQueue(songs, startIndex = 0)
        testDispatcher.scheduler.advanceUntilIdle()

        engine.next()
        testDispatcher.scheduler.advanceUntilIdle()
        assertThat(engine.state.value.currentSong?.id).isEqualTo("2")

        engine.previous()
        testDispatcher.scheduler.advanceUntilIdle()
        assertThat(engine.state.value.currentSong?.id).isEqualTo("1")
    }

    @Test
    fun playModeIsPublishedByEngine() = runTest(testDispatcher) {
        engine.setPlayMode(PlayMode.SHUFFLE)
        assertThat(engine.state.value.playMode).isEqualTo(PlayMode.SHUFFLE)
    }

    @Test
    fun seekToUpdatesPositionState() = runTest(testDispatcher) {
        engine.setQueue(songs, startIndex = 0)
        testDispatcher.scheduler.advanceUntilIdle()

        engine.seekTo(50_000L)
        assertThat(engine.state.value.currentPositionMs).isEqualTo(50_000L)
    }
}
