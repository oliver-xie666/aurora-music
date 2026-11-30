package cn.toside.music.nativeapp.domain.player.strategy

import java.util.ArrayDeque
import kotlin.random.Random

/**
 * Shuffle Strategy powered by the Fisher-Yates (Knuth) Shuffle Algorithm.
 * Guarantees uniform random distribution without immediate repeats,
 * and maintains a navigation history stack for authentic 'Previous Track' backtracking.
 */
class ShuffleStrategy(
    private val random: Random = Random.Default
) : LoopStrategy {

    private val historyStack = ArrayDeque<Int>()
    private var shuffledIndices = mutableListOf<Int>()
    private var shufflePointer = 0

    override fun nextIndex(currentIndex: Int, queueSize: Int): Int {
        if (queueSize <= 0) return -1
        if (queueSize == 1) return 0

        if (shuffledIndices.size != queueSize) {
            regenerateShufflePool(queueSize, currentIndex)
        }

        if (currentIndex in 0 until queueSize) {
            historyStack.push(currentIndex)
        }

        shufflePointer++
        if (shufflePointer >= shuffledIndices.size) {
            regenerateShufflePool(queueSize, currentIndex)
        }

        return shuffledIndices[shufflePointer]
    }

    override fun prevIndex(currentIndex: Int, queueSize: Int): Int {
        if (queueSize <= 0) return -1
        if (queueSize == 1) return 0

        // Pop last played from history if available
        while (historyStack.isNotEmpty()) {
            val prev = historyStack.pop()
            if (prev in 0 until queueSize && prev != currentIndex) {
                return prev
            }
        }

        // Fallback: step back in shuffle sequence
        shufflePointer = if (shufflePointer - 1 < 0) shuffledIndices.size - 1 else shufflePointer - 1
        return shuffledIndices.getOrElse(shufflePointer) { 0 }
    }

    override fun onQueueModified(queueSize: Int) {
        historyStack.clear()
        shuffledIndices.clear()
        shufflePointer = 0
    }

    /**
     * Fisher-Yates (Knuth) Shuffle Algorithm: O(n) in-place shuffle.
     */
    private fun regenerateShufflePool(queueSize: Int, currentToAvoid: Int) {
        val pool = (0 until queueSize).toMutableList()
        // Modern Fisher-Yates
        for (i in pool.size - 1 downTo 1) {
            val j = random.nextInt(i + 1)
            val temp = pool[i]
            pool[i] = pool[j]
            pool[j] = temp
        }

        // Avoid starting immediately with the currently playing song if queue > 1
        if (queueSize > 1 && pool.first() == currentToAvoid) {
            val swapWith = 1 + random.nextInt(queueSize - 1)
            val temp = pool[0]
            pool[0] = pool[swapWith]
            pool[swapWith] = temp
        }

        shuffledIndices = pool
        shufflePointer = 0
    }
}
