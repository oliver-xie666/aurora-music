package cn.toside.music.nativeapp.domain.player

import cn.toside.music.nativeapp.domain.model.PlayMode
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.domain.player.strategy.ListLoopStrategy
import cn.toside.music.nativeapp.domain.player.strategy.LoopStrategy
import cn.toside.music.nativeapp.domain.player.strategy.ShuffleStrategy
import cn.toside.music.nativeapp.domain.player.strategy.SingleLoopStrategy

/**
 * Playback Queue Scheduler applying the Strategy Pattern for loop modes.
 * Manages atomic playlist modifications, drag-and-drop reordering, and track hopping.
 */
class PlaybackQueueManager(
    private val shuffleStrategy: LoopStrategy = ShuffleStrategy()
) {
    private val _queue = mutableListOf<SongItem>()
    val queue: List<SongItem> get() = _queue.toList()

    var currentIndex: Int = -1
        private set

    var playMode: PlayMode = PlayMode.LIST_LOOP
        private set

    private val listLoopStrategy = ListLoopStrategy()
    private val singleLoopStrategy = SingleLoopStrategy()

    private val currentStrategy: LoopStrategy
        get() = when (playMode) {
            PlayMode.LIST_LOOP -> listLoopStrategy
            PlayMode.SINGLE_LOOP -> singleLoopStrategy
            PlayMode.SHUFFLE -> shuffleStrategy
        }

    val currentSong: SongItem?
        get() = if (currentIndex in _queue.indices) _queue[currentIndex] else null

    fun setPlayMode(mode: PlayMode) {
        this.playMode = mode
    }

    fun setQueue(songs: List<SongItem>, startIndex: Int = 0) {
        _queue.clear()
        _queue.addAll(songs)
        currentIndex = if (_queue.isNotEmpty()) startIndex.coerceIn(0, _queue.lastIndex) else -1
        currentStrategy.onQueueModified(_queue.size)
    }

    fun next(): SongItem? {
        if (_queue.isEmpty()) return null
        val nextIdx = currentStrategy.nextIndex(currentIndex, _queue.size)
        currentIndex = nextIdx
        return currentSong
    }

    fun previous(): SongItem? {
        if (_queue.isEmpty()) return null
        val prevIdx = currentStrategy.prevIndex(currentIndex, _queue.size)
        currentIndex = prevIdx
        return currentSong
    }

    fun selectIndex(index: Int): SongItem? {
        if (index !in _queue.indices) return null
        currentIndex = index
        return currentSong
    }

    /**
     * Inserts [song] immediately after current playing track ("Play Next")
     */
    fun insertNext(song: SongItem) {
        if (_queue.isEmpty()) {
            _queue.add(song)
            currentIndex = 0
        } else {
            val insertAt = (currentIndex + 1).coerceAtMost(_queue.size)
            _queue.add(insertAt, song)
        }
        currentStrategy.onQueueModified(_queue.size)
    }

    fun append(song: SongItem) {
        _queue.add(song)
        if (currentIndex == -1) {
            currentIndex = 0
        }
        currentStrategy.onQueueModified(_queue.size)
    }

    fun removeAt(index: Int): Boolean {
        if (index !in _queue.indices) return false
        _queue.removeAt(index)
        when {
            _queue.isEmpty() -> {
                currentIndex = -1
            }
            index < currentIndex -> {
                currentIndex--
            }
            currentIndex >= _queue.size -> {
                currentIndex = _queue.lastIndex
            }
        }
        currentStrategy.onQueueModified(_queue.size)
        return true
    }

    fun move(fromIndex: Int, toIndex: Int) {
        if (fromIndex !in _queue.indices || toIndex !in _queue.indices || fromIndex == toIndex) return
        val currentPlaying = currentSong
        val item = _queue.removeAt(fromIndex)
        _queue.add(toIndex, item)
        // Maintain active playing song index
        if (currentPlaying != null) {
            currentIndex = _queue.indexOfFirst { it.id == currentPlaying.id }
        }
        currentStrategy.onQueueModified(_queue.size)
    }

    fun clear() {
        _queue.clear()
        currentIndex = -1
        currentStrategy.onQueueModified(0)
    }
}
