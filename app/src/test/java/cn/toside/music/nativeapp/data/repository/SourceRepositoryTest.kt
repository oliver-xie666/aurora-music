package cn.toside.music.nativeapp.data.repository

import cn.toside.music.nativeapp.data.cache.LruMemoryCache
import cn.toside.music.nativeapp.data.engine.SourceEngine
import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.SourceType
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import io.mockk.every
import org.junit.Before
import org.junit.Test

class SourceRepositoryTest {

    private lateinit var mockEngine: MockSourceEngine
    private lateinit var cache: LruMemoryCache<String, String>
    private lateinit var repository: SourceRepository
    private lateinit var settingsRepository: SettingsRepository

    private class MockSourceEngine : SourceEngine {
        override var isReady: Boolean = true
        override var currentSourceName: String = "Mock Engine"
        override val supportedSources: List<String> = listOf("kw", "kg", "tx")
        var resolveCount = 0

        override suspend fun loadScript(scriptContent: String): Boolean {
            isReady = true
            return true
        }

        override suspend fun resolveUrl(source: String, songId: String, quality: String): String? {
            resolveCount++
            return "https://mock.cdn/$source/$songId/$quality.flac"
        }

        override fun close() {
            isReady = false
        }
    }

    @Before
    fun setup() {
        mockEngine = MockSourceEngine()
        cache = LruMemoryCache(maxEntries = 2)
        repository = SourceRepository(mockEngine, cache)
        settingsRepository = SettingsRepository()
    }

    @Test
    fun testLruMemoryCacheEviction() {
        val lru = LruMemoryCache<String, String>(maxEntries = 2)
        lru.put("A", "Alpha")
        lru.put("B", "Beta")
        assertThat(lru.size()).isEqualTo(2)

        // Access "A" to mark it recently used (making "B" eldest)
        assertThat(lru.get("A")).isEqualTo("Alpha")

        // Put "C" -> should evict "B"
        lru.put("C", "Gamma")
        assertThat(lru.size()).isEqualTo(2)
        assertThat(lru.get("B")).isNull()
        assertThat(lru.get("A")).isEqualTo("Alpha")
        assertThat(lru.get("C")).isEqualTo("Gamma")
    }

    @Test
    fun importedScriptsAreKeptAsSeparatePackagesWhenContextIsAvailable() = runTest {
        val context = io.mockk.mockk<android.content.Context>(relaxed = true)
        val filesDir = kotlin.io.path.createTempDirectory().toFile()
        every { context.filesDir } returns filesDir
        val prefs = io.mockk.mockk<android.content.SharedPreferences>(relaxed = true)
        val editor = io.mockk.mockk<android.content.SharedPreferences.Editor>(relaxed = true)
        every { context.getSharedPreferences(any(), any()) } returns prefs
        every { prefs.getString("installed_sources", "[]") } returns "[]"
        every { prefs.edit() } returns editor
        every { editor.putString(any(), any()) } returns editor
        every { editor.apply() } returns Unit

        val repo = SourceRepository(mockEngine, LruMemoryCache(maxEntries = 10), context)
        assertThat(repo.loadScript("first script")).isTrue()
        assertThat(repo.loadScript("second script")).isTrue()

        assertThat(repo.installedSources.value).hasSize(2)
        assertThat(repo.installedSources.value.map { it.packageInfo.name }).containsExactly("Mock Engine", "Mock Engine").inOrder()
    }

    @Test
    fun testPackageMetadataJsonParsing() {
        val json = """
            {
                "name": "六音音源v3",
                "version": "3.1.0",
                "author": "SixSounds",
                "description": "高质量全网音源",
                "sources": ["kw", "kg", "tx", "wy", "mg"]
            }
        """.trimIndent()

        val info = repository.parsePackageMetadata(json)
        assertThat(info).isNotNull()
        assertThat(info?.name).isEqualTo("六音音源v3")
        assertThat(info?.version).isEqualTo("3.1.0")
        assertThat(info?.author).isEqualTo("SixSounds")
        assertThat(info?.sources).containsExactly("kw", "kg", "tx", "wy", "mg")
    }

    @Test
    fun clearActiveSourceRemovesMetadataUrlAndCachedPlaybackUrls() = runTest {
        repository.updateSubscriptionUrl("https://example.com/source.js")
        repository.loadScript("// active source")
        repository.resolveAudioUrl("kw", "123", "320k")
        assertThat(repository.currentPackageInfo.value).isNotNull()
        assertThat(repository.cacheSize()).isEqualTo(1)

        repository.clearActiveSource()

        assertThat(repository.currentPackageInfo.value).isNull()
        assertThat(repository.subscriptionUrl.value).isEmpty()
        assertThat(repository.cacheSize()).isEqualTo(0)
        assertThat(mockEngine.isReady).isFalse()
    }

    @Test
    fun testResolveUrlCaching() = runTest {
        // First request -> cache miss, calls engine
        val url1 = repository.resolveAudioUrl("kw", "1001", "320k")
        assertThat(url1).isEqualTo("https://mock.cdn/kw/1001/320k.flac")
        assertThat(mockEngine.resolveCount).isEqualTo(1)

        // Second request -> cache hit, does not call engine
        val url2 = repository.resolveAudioUrl("kw", "1001", "320k")
        assertThat(url2).isEqualTo("https://mock.cdn/kw/1001/320k.flac")
        assertThat(mockEngine.resolveCount).isEqualTo(1)

        // Reload script -> invalidates cache
        repository.loadScript("// new script")
        assertThat(repository.cacheSize()).isEqualTo(0)

        // Third request -> cache miss again
        val url3 = repository.resolveAudioUrl("kw", "1001", "320k")
        assertThat(url3).isNotNull()
        assertThat(mockEngine.resolveCount).isEqualTo(2)
    }

    @Test
    fun testSettingsRepositoryState() {
        settingsRepository.updateThemeMode(ThemeMode.OLED_BLACK)
        assertThat(settingsRepository.settings.value.themeMode).isEqualTo(ThemeMode.OLED_BLACK)

        settingsRepository.updateAccentColor(0xFF2979FF)
        assertThat(settingsRepository.settings.value.accentColorHex).isEqualTo(0xFF2979FF)

        settingsRepository.updatePreferredQuality(AudioQuality.HI_RES)
        assertThat(settingsRepository.settings.value.preferredQuality).isEqualTo(AudioQuality.HI_RES)

        settingsRepository.setSleepTimer(45)
        assertThat(settingsRepository.settings.value.sleepTimerMinutes).isEqualTo(45)
    }

    @Test
    fun searchUrlEncodesQueryAsSingleParameter() {
        val url = repository.buildSearchUrl("a & b + 音乐", SourceType.KW)

        assertThat(url?.queryParameter("all")).isEqualTo("a & b + 音乐")
        assertThat(url.toString()).contains("all=a%20%26%20b%20%2B%20%E9%9F%B3%E4%B9%90")
    }

    @Test
    fun searchOnlyAdvertisesImplementedProviders() {
        assertThat(repository.buildSearchUrl("song", SourceType.WY)?.queryParameter("s")).isEqualTo("song")
        assertThat(repository.buildSearchUrl("song", SourceType.KG)).isNull()
        assertThat(repository.buildSearchUrl("song", SourceType.TX)).isNull()
        assertThat(repository.buildSearchUrl("song", SourceType.MG)).isNull()
        assertThat(repository.buildSearchUrl("song", SourceType.CUSTOM)).isNull()
    }

    @Test
    fun importedUrlValidationAcceptsOnlyHttpAndHttps() {
        assertThat(repository.requireHttpUrl("https://example.com/script.js").scheme).isEqualTo("https")
        assertThat(repository.requireHttpUrl("http://example.com/script.js").scheme).isEqualTo("http")
        assertThat(runCatching { repository.requireHttpUrl("file:///etc/passwd") }.isFailure).isTrue()
        assertThat(runCatching { repository.requireHttpUrl("javascript:alert(1)") }.isFailure).isTrue()
    }

    @Test
    fun malformedSearchResponseReturnsNoResults() {
        assertThat(repository.parseSearchResponse("not json", SourceType.KW)).isEmpty()
        assertThat(repository.parseSearchResponse("{}", SourceType.WY)).isEmpty()
    }

    @Test
    fun testSubscriptionUrlEmptyByDefaultAndUpdatable() {
        assertThat(repository.subscriptionUrl.value).isEmpty()
        repository.updateSubscriptionUrl("https://custom.source/feed.json")
        assertThat(repository.subscriptionUrl.value).isEqualTo("https://custom.source/feed.json")
    }
}
