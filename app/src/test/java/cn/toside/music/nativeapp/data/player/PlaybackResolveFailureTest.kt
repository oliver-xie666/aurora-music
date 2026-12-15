package cn.toside.music.nativeapp.data.player

import cn.toside.music.nativeapp.data.repository.SourceRepository
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.domain.player.PlaybackQueueManager
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.every
import io.mockk.verify
import io.mockk.mockk
import io.mockk.verify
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
 * Issue #IL31JS：取链失败时底栏显示的歌名必须与真正在播的音频一致。
 *
 * playAt 先把新歌写进界面再异步取链；取链失败时底层播放器从未切歌（仍播旧歌），
 * 因此界面必须回滚到旧歌，而不是把取链失败的歌留在底栏冒充正在播放。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackResolveFailureTest {

    private val dispatcher = StandardTestDispatcher()
    private val scope = CoroutineScope(dispatcher)
    private lateinit var repository: SourceRepository
    private lateinit var player: NativeAudioPlayer
    private lateinit var engine: PlaybackEngine

    private val songA = SongItem(id = "1", name = "歌单里的歌", singer = "A", source = "kw", durationMs = 200_000L)
    private val songB = SongItem(id = "2", name = "收藏里的歌", singer = "B", source = "tx", durationMs = 180_000L)

    @Before
    fun setup() {
        Dispatchers.setMain(dispatcher)
        repository = mockk()
        every { repository.lastToggledSource } returns null
        player = mockk(relaxed = true)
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

    @Test
    fun failedResolveKeepsPreviouslyPlayingSongOnScreen() = runTest(dispatcher) {
        coEvery { repository.resolveAudioUrl(any<String>(), any<SongItem>(), any<String>()) } returns "https://cdn.example/a.mp3"
        engine.setQueue(listOf(songA, songB), 0)
        dispatcher.scheduler.advanceUntilIdle()
        assertThat(engine.state.value.currentSong?.id).isEqualTo("1")

        // 切到收藏里那首取链失败的歌：替换整条队列并请求播放。
        coEvery { repository.resolveAudioUrl(any<String>(), any<SongItem>(), any<String>()) } returns null
        engine.setQueue(listOf(songB), 0)
        dispatcher.scheduler.advanceUntilIdle()

        // 底层播放器从未收到新 URL，旧歌仍在播——底栏必须继续显示旧歌。
        assertThat(engine.state.value.currentSong?.id).isEqualTo("1")
        assertThat(engine.state.value.queue.map { it.id }).containsExactly("1", "2").inOrder()
        verify(exactly = 1) { player.play(any()) }
    }

    @Test
    fun failedResolveFromIdleLeavesNoSongClaimedAsPlaying() = runTest(dispatcher) {
        coEvery { repository.resolveAudioUrl(any<String>(), any<SongItem>(), any<String>()) } returns null

        engine.setQueue(listOf(songB), 0)
        dispatcher.scheduler.advanceUntilIdle()

        assertThat(engine.state.value.currentSong).isNull()
        verify(exactly = 0) { player.play(any()) }
    }
}
