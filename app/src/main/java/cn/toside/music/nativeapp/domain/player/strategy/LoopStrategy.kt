package cn.toside.music.nativeapp.domain.player.strategy

/**
 * Strategy pattern interface for playback queue navigation algorithms
 */
interface LoopStrategy {
    fun nextIndex(currentIndex: Int, queueSize: Int): Int
    fun prevIndex(currentIndex: Int, queueSize: Int): Int
    fun onQueueModified(queueSize: Int) {}
}
