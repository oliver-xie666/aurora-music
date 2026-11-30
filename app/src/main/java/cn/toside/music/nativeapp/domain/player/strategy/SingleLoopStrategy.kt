package cn.toside.music.nativeapp.domain.player.strategy

class SingleLoopStrategy : LoopStrategy {
    override fun nextIndex(currentIndex: Int, queueSize: Int): Int {
        if (queueSize <= 0) return -1
        return currentIndex.coerceIn(0, queueSize - 1)
    }

    override fun prevIndex(currentIndex: Int, queueSize: Int): Int {
        if (queueSize <= 0) return -1
        return currentIndex.coerceIn(0, queueSize - 1)
    }
}
