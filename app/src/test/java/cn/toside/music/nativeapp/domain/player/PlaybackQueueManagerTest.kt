package cn.toside.music.nativeapp.domain.player

import cn.toside.music.nativeapp.domain.model.PlayMode
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.domain.player.strategy.ShuffleStrategy
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import kotlin.random.Random

class PlaybackQueueManagerTest {

    private lateinit var queueManager: PlaybackQueueManager
    private val mockSongs = (1..5).map { i ->
        SongItem(
            id = "song_$i",
            name = "Song $i",
            singer = "Singer $i",
            durationMs = 180_000L
        )
    }

    @Before
    fun setup() {
        val deterministicShuffle = ShuffleStrategy(random = Random(42))
        queueManager = PlaybackQueueManager(shuffleStrategy = deterministicShuffle)
        queueManager.setQueue(mockSongs, startIndex = 0)
    }

    @Test
    fun testListLoopNavigation() {
        queueManager.setPlayMode(PlayMode.LIST_LOOP)
        assertThat(queueManager.currentIndex).isEqualTo(0)
        assertThat(queueManager.currentSong?.id).isEqualTo("song_1")

        // Step forward
        val s2 = queueManager.next()
        assertThat(s2?.id).isEqualTo("song_2")
        assertThat(queueManager.currentIndex).isEqualTo(1)

        // Jump to last song
        queueManager.selectIndex(4)
        assertThat(queueManager.currentSong?.id).isEqualTo("song_5")

        // Next wraps around to index 0
        val s1 = queueManager.next()
        assertThat(s1?.id).isEqualTo("song_1")
        assertThat(queueManager.currentIndex).isEqualTo(0)

        // Previous wraps around to index 4
        val s5 = queueManager.previous()
        assertThat(s5?.id).isEqualTo("song_5")
        assertThat(queueManager.currentIndex).isEqualTo(4)
    }

    @Test
    fun testSingleLoopNavigation() {
        queueManager.setPlayMode(PlayMode.SINGLE_LOOP)
        queueManager.selectIndex(2)
        assertThat(queueManager.currentSong?.id).isEqualTo("song_3")

        // next() keeps current song in SINGLE_LOOP
        val next = queueManager.next()
        assertThat(next?.id).isEqualTo("song_3")
        assertThat(queueManager.currentIndex).isEqualTo(2)

        // previous() keeps current song in SINGLE_LOOP
        val prev = queueManager.previous()
        assertThat(prev?.id).isEqualTo("song_3")
        assertThat(queueManager.currentIndex).isEqualTo(2)
    }

    @Test
    fun testShuffleModeNavigationAndBacktrack() {
        queueManager.setPlayMode(PlayMode.SHUFFLE)
        queueManager.selectIndex(0)

        val nextSong = queueManager.next()
        assertThat(nextSong).isNotNull()
        assertThat(nextSong?.id).isNotEqualTo("song_1") // Must not repeat current

        // Backtrack should return the song we just came from
        val backtracked = queueManager.previous()
        assertThat(backtracked?.id).isEqualTo("song_1")
    }

    @Test
    fun testInsertNext() {
        queueManager.selectIndex(1) // Playing song_2
        val bonus = SongItem(id = "bonus_1", name = "Bonus", singer = "VIP", durationMs = 120_000L)
        queueManager.insertNext(bonus)

        assertThat(queueManager.queue).hasSize(6)
        assertThat(queueManager.queue[2].id).isEqualTo("bonus_1")

        // Moving to next should play bonus_1
        val next = queueManager.next()
        assertThat(next?.id).isEqualTo("bonus_1")
    }

    @Test
    fun testRemoveAt() {
        queueManager.selectIndex(2) // Playing song_3 (index 2)

        // Remove song at index 0 (before active)
        queueManager.removeAt(0)
        assertThat(queueManager.queue).hasSize(4)
        // Active index should decrement to 1 to stay on song_3
        assertThat(queueManager.currentIndex).isEqualTo(1)
        assertThat(queueManager.currentSong?.id).isEqualTo("song_3")

        // Remove active song
        queueManager.removeAt(1)
        assertThat(queueManager.queue).hasSize(3)
        // Active song becomes the one that shifted into index 1 (song_4)
        assertThat(queueManager.currentSong?.id).isEqualTo("song_4")
    }

    @Test
    fun testMoveReorder() {
        queueManager.selectIndex(0) // Playing song_1
        // Move song_1 to index 3
        queueManager.move(0, 3)
        assertThat(queueManager.currentSong?.id).isEqualTo("song_1")
        assertThat(queueManager.currentIndex).isEqualTo(3)
    }

    @Test
    fun testClear() {
        queueManager.clear()
        assertThat(queueManager.queue).isEmpty()
        assertThat(queueManager.currentIndex).isEqualTo(-1)
        assertThat(queueManager.currentSong).isNull()
        assertThat(queueManager.next()).isNull()
        assertThat(queueManager.previous()).isNull()
    }
}
