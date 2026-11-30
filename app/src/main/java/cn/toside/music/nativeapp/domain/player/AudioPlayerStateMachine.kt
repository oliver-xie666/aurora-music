package cn.toside.music.nativeapp.domain.player

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Robust State Machine guarding against native Android MediaPlayer invalid state crashes (-38).
 * Manages valid state transition matrix and queues asynchronous playback commands.
 */
class AudioPlayerStateMachine(
    private val onExecutePlay: () -> Unit = {},
    private val onExecutePause: () -> Unit = {},
    private val onExecuteSeek: (Long) -> Unit = {},
    private val onExecuteStop: () -> Unit = {}
) {
    enum class State {
        IDLE,
        INITIALIZING,
        PREPARING,
        READY,
        PLAYING,
        PAUSED,
        COMPLETED,
        STOPPED,
        ERROR
    }

    private val _currentState = AtomicReference(State.IDLE)
    val currentState: State get() = _currentState.get()

    private val _autoPlayWhenReady = AtomicBoolean(false)
    val autoPlayWhenReady: Boolean get() = _autoPlayWhenReady.get()

    private var pendingSeekPositionMs: Long? = null

    // Allowed transition mapping
    private val validTransitions = mapOf(
        State.IDLE to setOf(State.INITIALIZING, State.PREPARING, State.ERROR),
        State.INITIALIZING to setOf(State.PREPARING, State.ERROR, State.IDLE),
        State.PREPARING to setOf(State.READY, State.PLAYING, State.ERROR, State.IDLE, State.STOPPED),
        State.READY to setOf(State.PREPARING, State.PLAYING, State.PAUSED, State.STOPPED, State.ERROR, State.IDLE),
        State.PLAYING to setOf(State.PREPARING, State.PAUSED, State.COMPLETED, State.STOPPED, State.ERROR, State.IDLE),
        State.PAUSED to setOf(State.PREPARING, State.PLAYING, State.STOPPED, State.ERROR, State.IDLE),
        State.COMPLETED to setOf(State.PLAYING, State.PREPARING, State.STOPPED, State.IDLE),
        State.STOPPED to setOf(State.PREPARING, State.INITIALIZING, State.IDLE),
        State.ERROR to setOf(State.IDLE, State.PREPARING)
    )

    @Synchronized
    fun transitionTo(newState: State): Boolean {
        val current = _currentState.get()
        if (current == newState) return true

        val allowedTargets = validTransitions[current] ?: emptySet()
        if (newState !in allowedTargets) {
            // Illegal state transition intercepted! Prevents native -38 crash
            return false
        }

        _currentState.set(newState)

        if (newState == State.READY) {
            // Apply pending seek if queued
            pendingSeekPositionMs?.let { seekPos ->
                pendingSeekPositionMs = null
                onExecuteSeek(seekPos)
            }

            // Auto-trigger play if requested while preparing
            if (_autoPlayWhenReady.compareAndSet(true, false)) {
                _currentState.set(State.PLAYING)
                onExecutePlay()
            }
        } else if (newState == State.IDLE || newState == State.ERROR) {
            _autoPlayWhenReady.set(false)
            pendingSeekPositionMs = null
        }

        return true
    }

    /**
     * Request play safely:
     * - If in READY or PAUSED: starts playback immediately
     * - If in PREPARING or INITIALIZING: queues autoPlayWhenReady = true without crashing
     * - Returns true if command accepted or queued, false if impossible
     */
    @Synchronized
    fun requestPlay(): Boolean {
        return when (currentState) {
            State.READY, State.PAUSED, State.COMPLETED -> {
                if (transitionTo(State.PLAYING)) {
                    onExecutePlay()
                    true
                } else false
            }
            State.INITIALIZING, State.PREPARING -> {
                _autoPlayWhenReady.set(true)
                true
            }
            State.PLAYING -> true
            else -> false
        }
    }

    /**
     * Request pause safely:
     * - If PLAYING: pauses immediately
     * - If PREPARING: cancels pending autoPlay
     */
    @Synchronized
    fun requestPause(): Boolean {
        return when (currentState) {
            State.PLAYING -> {
                if (transitionTo(State.PAUSED)) {
                    onExecutePause()
                    true
                } else false
            }
            State.INITIALIZING, State.PREPARING -> {
                _autoPlayWhenReady.set(false)
                true
            }
            State.PAUSED -> true
            else -> false
        }
    }

    /**
     * Request seek safely:
     * - If READY, PLAYING, or PAUSED: executes seek immediately
     * - If PREPARING: queues seek to be executed upon READY
     */
    @Synchronized
    fun requestSeek(positionMs: Long): Boolean {
        return when (currentState) {
            State.READY, State.PLAYING, State.PAUSED, State.COMPLETED -> {
                onExecuteSeek(positionMs)
                true
            }
            State.PREPARING, State.INITIALIZING -> {
                pendingSeekPositionMs = positionMs
                true
            }
            else -> false
        }
    }

    @Synchronized
    fun requestStop(): Boolean {
        _autoPlayWhenReady.set(false)
        pendingSeekPositionMs = null
        if (currentState == State.IDLE || currentState == State.STOPPED) return true
        val result = transitionTo(State.STOPPED)
        if (result) onExecuteStop()
        return result
    }

    @Synchronized
    fun reset() {
        _autoPlayWhenReady.set(false)
        pendingSeekPositionMs = null
        _currentState.set(State.IDLE)
    }
}
