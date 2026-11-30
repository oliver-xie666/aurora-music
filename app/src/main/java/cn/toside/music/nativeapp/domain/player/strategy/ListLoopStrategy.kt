package cn.toside.music.nativeapp.domain.player.strategy

class ListLoopStrategy : LoopStrategy {
    override fun nextIndex(currentIndex: Int, queueSize: Int): Int {
        if (queueSize <= 0) return -1
        return (currentIndex + 1) % queueSize
    }

    override fun prevIndex(currentIndex: Int, queueSize: Int): Int {
        if (queueSize <= 0) return -1
        return if (currentIndex <= 0) queueSize - 1 else currentIndex - 1
    }
}
