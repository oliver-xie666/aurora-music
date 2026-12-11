package cn.toside.music.nativeapp.data.repository

import cn.toside.music.nativeapp.domain.model.SongItem
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CancellationException
import org.junit.Test

/**
 * 搜索请求的错误收敛契约（Issue #IL1ZB6）。
 * 单独成文件，避免与并行改动的 SourceRepositoryTest.kt 冲突。
 */
class SearchCancellationTest {

    @Test
    fun cancellationIsRethrownInsteadOfFoldedIntoFailure() {
        val thrown = runCatching {
            guardSearchResult<List<SongItem>>("Search", "晴天") {
                throw CancellationException("request superseded")
            }
        }

        assertThat(thrown.exceptionOrNull()).isInstanceOf(CancellationException::class.java)
    }

    @Test
    fun ordinaryFailureStillBecomesResultFailure() {
        val result = guardSearchResult<List<SongItem>>("Search", "晴天") {
            throw IllegalStateException("network offline")
        }

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()).isInstanceOf(IllegalStateException::class.java)
    }
}
