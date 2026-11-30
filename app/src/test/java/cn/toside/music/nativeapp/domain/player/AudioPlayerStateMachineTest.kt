package cn.toside.music.nativeapp.domain.player

import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test

class AudioPlayerStateMachineTest {

    private var playTriggered = false
    private var pauseTriggered = false
    private var seekPosition: Long? = null
    private var stopTriggered = false

    private lateinit var stateMachine: AudioPlayerStateMachine

    @Before
    fun setup() {
        playTriggered = false
        pauseTriggered = false
        seekPosition = null
        stopTriggered = false

        stateMachine = AudioPlayerStateMachine(
            onExecutePlay = { playTriggered = true },
            onExecutePause = { pauseTriggered = true },
            onExecuteSeek = { pos -> seekPosition = pos },
            onExecuteStop = { stopTriggered = true }
        )
    }

    @Test
    fun testValidLifecycleTransitions() {
        assertThat(stateMachine.currentState).isEqualTo(AudioPlayerStateMachine.State.IDLE)

        assertThat(stateMachine.transitionTo(AudioPlayerStateMachine.State.INITIALIZING)).isTrue()
        assertThat(stateMachine.transitionTo(AudioPlayerStateMachine.State.PREPARING)).isTrue()
        assertThat(stateMachine.transitionTo(AudioPlayerStateMachine.State.READY)).isTrue()
        assertThat(stateMachine.transitionTo(AudioPlayerStateMachine.State.PLAYING)).isTrue()
        assertThat(stateMachine.transitionTo(AudioPlayerStateMachine.State.PAUSED)).isTrue()
        assertThat(stateMachine.transitionTo(AudioPlayerStateMachine.State.PLAYING)).isTrue()
        assertThat(stateMachine.transitionTo(AudioPlayerStateMachine.State.COMPLETED)).isTrue()
        assertThat(stateMachine.transitionTo(AudioPlayerStateMachine.State.IDLE)).isTrue()
    }

    @Test
    fun testInterceptIllegalTransitionPreventsNativeCrash() {
        // IDLE cannot directly jump to PAUSED or COMPLETED
        assertThat(stateMachine.currentState).isEqualTo(AudioPlayerStateMachine.State.IDLE)
        val illegalPause = stateMachine.transitionTo(AudioPlayerStateMachine.State.PAUSED)
        assertThat(illegalPause).isFalse()
        assertThat(stateMachine.currentState).isEqualTo(AudioPlayerStateMachine.State.IDLE)

        val illegalCompleted = stateMachine.transitionTo(AudioPlayerStateMachine.State.COMPLETED)
        assertThat(illegalCompleted).isFalse()
        assertThat(stateMachine.currentState).isEqualTo(AudioPlayerStateMachine.State.IDLE)
    }

    @Test
    fun testAutoPlayQueuedDuringPreparing() {
        stateMachine.transitionTo(AudioPlayerStateMachine.State.PREPARING)
        assertThat(stateMachine.currentState).isEqualTo(AudioPlayerStateMachine.State.PREPARING)

        // User clicks play while track is still buffering/preparing
        val queued = stateMachine.requestPlay()
        assertThat(queued).isTrue()
        assertThat(stateMachine.autoPlayWhenReady).isTrue()
        assertThat(playTriggered).isFalse() // Not executed yet to avoid -38

        // Audio engine signals track is ready
        stateMachine.transitionTo(AudioPlayerStateMachine.State.READY)

        // State machine should automatically transition to PLAYING and trigger onExecutePlay
        assertThat(playTriggered).isTrue()
        assertThat(stateMachine.currentState).isEqualTo(AudioPlayerStateMachine.State.PLAYING)
        assertThat(stateMachine.autoPlayWhenReady).isFalse()
    }

    @Test
    fun testAutoPlayCancelledByPauseDuringPreparing() {
        stateMachine.transitionTo(AudioPlayerStateMachine.State.PREPARING)
        stateMachine.requestPlay()
        assertThat(stateMachine.autoPlayWhenReady).isTrue()

        // User changes mind before ready and clicks pause
        stateMachine.requestPause()
        assertThat(stateMachine.autoPlayWhenReady).isFalse()

        // Engine becomes ready
        stateMachine.transitionTo(AudioPlayerStateMachine.State.READY)
        assertThat(playTriggered).isFalse()
        assertThat(stateMachine.currentState).isEqualTo(AudioPlayerStateMachine.State.READY)
    }

    @Test
    fun testPendingSeekExecutedUponReady() {
        stateMachine.transitionTo(AudioPlayerStateMachine.State.PREPARING)

        // User drags seekbar while preparing
        stateMachine.requestSeek(45_000L)
        assertThat(seekPosition).isNull()

        // Track completes preparation
        stateMachine.transitionTo(AudioPlayerStateMachine.State.READY)
        assertThat(seekPosition).isEqualTo(45_000L)
    }

    @Test
    fun testResetClearsAllPendingOperations() {
        stateMachine.transitionTo(AudioPlayerStateMachine.State.PREPARING)
        stateMachine.requestPlay()
        stateMachine.requestSeek(10_000L)

        stateMachine.reset()
        assertThat(stateMachine.currentState).isEqualTo(AudioPlayerStateMachine.State.IDLE)
        assertThat(stateMachine.autoPlayWhenReady).isFalse()
    }
}
