package cn.toside.music.nativeapp.data.engine

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QuickJsSourceEngineTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var engine: QuickJsSourceEngine

    @Before
    fun setup() {
        engine = QuickJsSourceEngine(dispatcher = testDispatcher, timeoutMs = 3000L)
    }

    @After
    fun tearDown() = engine.close()

    @Test
    fun initialEngineStateIsNotReady() {
        assertThat(engine.isReady).isFalse()
        assertThat(engine.supportedSources).containsAtLeast("kw", "kg", "tx", "wy", "mg")
    }

    @Test
    fun nativeRuntimeUnavailableDoesNotMasqueradeAsSuccessfulLoad() = runTest(testDispatcher) {
        val loaded = engine.loadScript("lx.send('inited', {name:'mock'});")
        if (!engine.isRuntimeAvailable) {
            assertThat(loaded).isFalse()
            assertThat(engine.isReady).isFalse()
            assertThat(engine.resolveUrl("kw", "12345", "320k")).isNull()
        }
    }

    @Test
    fun invalidScriptIsRejected() = runTest(testDispatcher) {
        assertThat(engine.loadScript("function broken( {" )).isFalse()
        assertThat(engine.isReady).isFalse()
    }

    @Test
    fun scriptRequestAndPromiseHandlerResolveMusicUrl() = runTest(testDispatcher) {
        val script = """
            lx.send(lx.EVENT_NAMES.inited, { name: 'Aurora test', sources: ['kw'] });
            lx.on(lx.EVENT_NAMES.request, async ({ source, action, info }) => {
                if (source === 'kw' && action === 'musicUrl' && info.songId === '12345' && info.quality === '320k') {
                    return 'https://cdn.example/song.mp3';
                }
                return null;
            });
        """.trimIndent()
        val loaded = engine.loadScript(script)
        if (engine.isRuntimeAvailable) {
            assertThat(loaded).isTrue()
            assertThat(engine.isReady).isTrue()
            assertThat(engine.currentSourceName).isEqualTo("音源脚本 test")
            assertThat(engine.supportedSources).containsExactly("kw")
            assertThat(engine.resolveUrl("kw", "12345", "320k")).isEqualTo("https://cdn.example/song.mp3")
        } else {
            assertThat(loaded).isFalse()
            assertThat(engine.resolveUrl("kw", "12345", "320k")).isNull()
        }
    }

    @Test
    fun initializationMayBeDeferredBySetTimeout() = runTest(testDispatcher) {
        val script = "setTimeout(() => lx.send(lx.EVENT_NAMES.inited, { name: 'deferred', sources: { kw: {} } }), 5);"
        val loaded = engine.loadScript(script)
        if (engine.isRuntimeAvailable) {
            assertThat(loaded).isTrue()
            assertThat(engine.currentSourceName).isEqualTo("deferred")
        }
    }

    @Test
    fun closeResetsReadyState() = runTest(testDispatcher) {
        engine.loadScript("lx.on('request', async () => 'https://cdn.example/song.mp3');")
        engine.close()
        assertThat(engine.isReady).isFalse()
        assertThat(engine.resolveUrl("kw", "12345", "320k")).isNull()
    }
}
