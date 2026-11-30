package cn.toside.music.nativeapp

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test

class HarnessSmokeTest {
    @Test
    fun testHarnessIsWorking() = runTest {
        val greeting = "aurora-music-Native"
        assertThat(greeting).isEqualTo("aurora-music-Native")
    }
}

