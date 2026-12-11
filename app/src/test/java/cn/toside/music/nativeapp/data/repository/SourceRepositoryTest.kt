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
import org.junit.Assert.assertThrows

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
        var lastSong: cn.toside.music.nativeapp.domain.model.SongItem? = null

        override suspend fun loadScript(scriptContent: String): Boolean {
            isReady = true
            return true
        }

        override suspend fun resolveUrl(source: String, songId: String, quality: String): String? {
            resolveCount++
            return "https://mock.cdn/$source/$songId/$quality.flac"
        }

        override suspend fun resolveUrl(
            source: String,
            song: cn.toside.music.nativeapp.domain.model.SongItem,
            quality: String
        ): String? {
            lastSong = song
            return resolveUrl(source, song.id, quality)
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
    fun searchAdvertisesSameProvidersAsDiscovery() {
        assertThat(repository.buildSearchUrl("song", SourceType.WY)?.queryParameter("s")).isEqualTo("song")
        assertThat(repository.buildSearchUrl("song", SourceType.KG)?.queryParameter("keyword")).isEqualTo("song")
        assertThat(repository.buildSearchUrl("song", SourceType.TX)?.toString()).contains("musics.fcg")
        assertThat(repository.buildSearchUrl("song", SourceType.MG)?.queryParameter("text")).isEqualTo("song")
        assertThat(repository.buildSearchUrl("song", SourceType.CUSTOM)).isNull()
    }

    @Test
    fun searchRequestsMatchProviders() {
        val kgRequest = repository.buildSearchRequest("晴天", SourceType.KG)!!
        assertThat(kgRequest.url.queryParameter("platform")).isEqualTo("WebFilter")

        val txRequest = repository.buildSearchRequest("晴天", SourceType.TX)!!
        assertThat(txRequest.method).isEqualTo("POST")
        assertThat(txRequest.url.queryParameter("sign")).startsWith("zzc")

        val mgRequest = repository.buildSearchRequest("晴天", SourceType.MG)!!
        assertThat(mgRequest.header("sign")).isNotEmpty()
        assertThat(mgRequest.header("deviceId")).isEqualTo("963B7AA0D21511ED807EE5846EC87D20")
    }

    @Test
    fun searchResponseParsersMatchProviderFields() {
        val kg = repository.parseSearchResponse(
            """{"error_code":0,"data":{"lists":[{"Audioid":"123","OriSongName":"晴天","Suffix":"Live","Singers":[{"name":"周杰伦"}],"AlbumName":"叶惠美","Duration":269}]}}""",
            SourceType.KG
        )
        assertThat(kg).hasSize(1)
        assertThat(kg[0].id).isEqualTo("123")
        assertThat(kg[0].name).isEqualTo("晴天 Live")
        assertThat(kg[0].singer).isEqualTo("周杰伦")

        val tx = repository.parseSearchResponse(
            """{"code":0,"music.search.SearchCgiService":{"code":0,"data":{"body":{"song":{"list":[{"id":456,"title":"夜曲","singer":[{"name":"周杰伦"}],"album":{"name":"十一月的萧邦"},"interval":263}]}}}}}}""",
            SourceType.TX
        )
        assertThat(tx).hasSize(1)
        assertThat(tx[0].id).isEqualTo("456")
        assertThat(tx[0].album).isEqualTo("十一月的萧邦")

        val mg = repository.parseSearchResponse(
            """{"code":"000000","songResultData":{"resultList":[[{"songId":"789","copyrightId":"c1","name":"红豆","singerList":[{"name":"王菲"}],"album":"寓言","duration":240}]]}}""",
            SourceType.MG
        )
        assertThat(mg).hasSize(1)
        assertThat(mg[0].id).isEqualTo("789")
        assertThat(mg[0].singer).isEqualTo("王菲")
    }

    @Test
    fun neteasePlaylistParserAcceptsLegacyResultField() {
        val json = org.json.JSONObject(
            """{"code":200,"result":{"name":"摇滚是生命的特效药","tracks":[{"id":17811079424,"name":"测试歌曲","ar":[{"name":"测试歌手"}],"al":{"name":"测试专辑"},"dt":123000}]}}"""
        )
        val result = repository.parseNeteasePlaylist(json, "17811079424")
        assertThat(result.title).isEqualTo("摇滚是生命的特效药")
        assertThat(result.songs).hasSize(1)
        assertThat(result.songs[0].source).isEqualTo("wy")
    }

    @Test
    fun neteasePlaylistParserExtractsCoverAndDescription() {
        val json = org.json.JSONObject(
            """{"playlist":{"name":"测试歌单","coverImgUrl":"https://p.example.com/c.jpg","description":"歌单简介","playCount":250000,"tracks":[{"id":"1","name":"歌曲","ar":[{"name":"歌手"}],"dt":1000}]}}"""
        )
        val result = repository.parseNeteasePlaylist(json, "1")
        assertThat(result.title).isEqualTo("测试歌单")
        assertThat(result.coverUrl).isEqualTo("https://p.example.com/c.jpg")
        assertThat(result.description).isEqualTo("歌单简介")
        assertThat(result.playCount).isEqualTo(250000L)
    }

    @Test
    fun auroraCryptoMatchesKnownEapiShape() {
        val params = AuroraCrypto.eapi("/api/v3/playlist/detail", """{"id":"17811079424","n":100000,"s":8}""")
        assertThat(params).startsWith("8DC1BDC42724718D65298B7ED2FDA170E14D621EB896C63E8E0FBC1DFA867E56D80D0846CF6ECFC9")
        assertThat(params).doesNotContain("=")
        assertThat(AuroraCrypto.zzcSign("test")).startsWith("zzc")
    }

    @Test
    fun importedUrlValidationAcceptsOnlyHttpAndHttps() {
        assertThat(repository.requireHttpUrl("https://example.com/script.js").scheme).isEqualTo("https")
        assertThat(repository.requireHttpUrl("http://example.com/script.js").scheme).isEqualTo("http")
        assertThat(runCatching { repository.requireHttpUrl("file:///etc/passwd") }.isFailure).isTrue()
        assertThat(runCatching { repository.requireHttpUrl("javascript:alert(1)") }.isFailure).isTrue()
    }

    @Test
    fun searchParsersCarryAlbumCoverForBackfill() {
        val kw = repository.parseSearchResponse(
            """{'abslist':[{'DC_TARGETID':'72742818','SONGNAME':'需要人陪','ARTIST':'王力宏','ALBUM':'十八般武艺','DURATION':'252','web_albumpic_short':'120/s4s15/47/939624580.jpg'}]}""",
            SourceType.KW
        )
        assertThat(kw).hasSize(1)
        // 相对路径要补成可用地址，否则请求会落到无效域名。
        assertThat(kw[0].picUrl).isEqualTo("https://img1.kuwo.cn/star/albumcover/120/s4s15/47/939624580.jpg")

        val wy = repository.parseSearchResponse(
            """{"result":{"songs":[{"id":1,"name":"红豆","artists":[{"name":"王菲"}],"al":{"name":"寓言","picUrl":"https://p1.music.126.net/cover.jpg"},"duration":240000}]}}""",
            SourceType.WY
        )
        assertThat(wy[0].picUrl).isEqualTo("https://p1.music.126.net/cover.jpg")
    }

    @Test
    fun malformedSearchResponseThrowsInsteadOfReturningEmpty() {
        // 契约变更（#IL1Z89）：非法 JSON 与缺容器不再伪装成空结果，改为抛解析失败。
        assertFailsWithSearchError("not json", SourceType.KW)
        assertFailsWithSearchError("{}", SourceType.WY)
    }

    private fun assertFailsWithSearchError(json: String, source: SourceType) {
        val thrown = runCatching { repository.parseSearchResponse(json, source) }
        assertThat(thrown.exceptionOrNull()).isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun testSubscriptionUrlEmptyByDefaultAndUpdatable() {
        assertThat(repository.subscriptionUrl.value).isEmpty()
        repository.updateSubscriptionUrl("https://custom.source/feed.json")
        assertThat(repository.subscriptionUrl.value).isEqualTo("https://custom.source/feed.json")
    }

    @Test
    fun scriptHeaderNameIsParsedFromScript() {
        val script = """
            /*
             * @name 小秋音乐
             * @description 全网音乐音源
             * @author 小秋
             * @version 2.3.1
             */
            function getMusicUrl() { return '' }
        """.trimIndent()

        val info = repository.parseScriptHeader(script)
        assertThat(info.name).isEqualTo("小秋音乐")
        assertThat(info.description).isEqualTo("全网音乐音源")
        assertThat(info.author).isEqualTo("小秋")
        assertThat(info.version).isEqualTo("2.3.1")
    }

    @Test
    fun scriptHeaderNameFallsBackWhenMissing() {
        val info = repository.parseScriptHeader("function getMusicUrl() { return '' }")
        assertThat(info.name).isEmpty()
    }

    @Test
    fun parseKuwoRecommendationsFromProviderApi() {
        val json = """
            {"code":200,"data":{"total":9090,"data":[{"id":"3678442295","name":"测试歌单","info":"简介","img":"http://img/cover.jpg","listencnt":"2466755"}]}}
        """.trimIndent()
        val list = repository.parseRecommendedPlaylists(SourceType.KW, json)
        assertThat(list).hasSize(1)
        assertThat(list[0].id).isEqualTo("3678442295")
        assertThat(list[0].name).isEqualTo("测试歌单")
        assertThat(list[0].source).isEqualTo(SourceType.KW)
    }

    @Test
    fun parseMiguRecommendationsFromProviderApi() {
        val json = """
            {"code":"000000","data":{"contents":[{"contents":[{"resType":"2021","resId":"232781909","txt":"场景歌单","txt2":"描述","img":"https://img/cover.jpg"}]}]}}
        """.trimIndent()
        val list = repository.parseRecommendedPlaylists(SourceType.MG, json)
        assertThat(list).hasSize(1)
        assertThat(list[0].id).isEqualTo("232781909")
        assertThat(list[0].source).isEqualTo(SourceType.MG)
    }

    @Test
    fun parseKugouRecommendationsUseHttpCover() {
        val json = """
            {"status":1,"special_db":[{"specialid":9960225,"specialname":"老歌","intro":"介绍","img":"http://c1.kgimg.com/custom/{size}/cover.jpg","total_play_count":"1723.1万"}]}
        """.trimIndent()
        val list = repository.parseRecommendedPlaylists(SourceType.KG, json)
        assertThat(list).hasSize(1)
        assertThat(list[0].coverUrl).isEqualTo("http://c1.kgimg.com/custom/400/cover.jpg")
        assertThat(list[0].playCount).isEqualTo(17_231_000L)
    }

    @Test
    fun playlistDescriptionEntitiesAreDecoded() {
        assertThat(repository.decodeEntities("R&amp;B&#10;第二行&nbsp;结束")).isEqualTo("R&B\n第二行 结束")
    }

    @Test
    fun playlistIdExtractionSupportsFivePlatformLinks() {
        assertThat(
            repository.extractPlaylistId(
                SourceType.WY,
                "https://music.163.com/m/playlist?id=17811079424&creatorId=14113836900&uiPlaylistType=UGC"
            )
        ).isEqualTo("17811079424")
        assertThat(
            repository.extractPlaylistId(SourceType.KW, "https://www.kuwo.cn/playlist_detail/3678442295")
        ).isEqualTo("3678442295")
        assertThat(
            repository.extractPlaylistId(SourceType.KG, "https://www.kugou.com/yy/special/single/9961792.html")
        ).isEqualTo("9961792")
        assertThat(
            repository.extractPlaylistId(SourceType.TX, "https://y.qq.com/n/ryqq/playlist/8075336924")
        ).isEqualTo("8075336924")
        assertThat(
            repository.extractPlaylistId(
                SourceType.MG,
                "https://h5.nf.migu.cn/app/v4/p/share/playlist/index.html?id=233213741&channel=0146921"
            )
        ).isEqualTo("233213741")
    }

    @Test
    fun durationIsNormalizedFromSecondsAndMilliseconds() {
        assertThat(repository.normalizeDurationMs(263L)).isEqualTo(263_000L)
        assertThat(repository.normalizeDurationMs(263_000L)).isEqualTo(263_000L)
        assertThat(repository.normalizeDurationMs(0L)).isEqualTo(0L)
    }

    @Test
    fun resolveAudioUrlPassesFullSongToSourceEngine() = runTest {
        val song = cn.toside.music.nativeapp.domain.model.SongItem(
            id = "123",
            name = "测试歌曲",
            singer = "测试歌手",
            source = "tx",
            meta = cn.toside.music.nativeapp.domain.model.SongMeta(songmid = "mid123")
        )
        val url = repository.resolveAudioUrl("tx", song, "320k")
        assertThat(url).isEqualTo("https://mock.cdn/tx/123/320k.flac")
        assertThat(mockEngine.lastSong?.meta?.songmid).isEqualTo("mid123")
    }

    private fun song(
        id: String,
        name: String,
        singer: String,
        album: String = "",
        durationMs: Long = 0L,
        source: String = "kg"
    ) = cn.toside.music.nativeapp.domain.model.SongItem(
        id = id, name = name, singer = singer, album = album, durationMs = durationMs, source = source
    )

    @Test
    fun toggleCandidatePicksSameSongFromOtherPlatform() {
        val target = song("kg1", "晴天", "周杰伦", "叶惠美", 269_000L)
        val candidates = listOf(
            song("wy1", "晴天", "周杰伦", "叶惠美", 269_000L, "wy"),
            song("wy2", "晴天", "某翻唱歌手", "翻唱合集", 210_000L, "wy")
        )
        val picked = repository.pickToggleCandidate(target, candidates)
        assertThat(picked?.id).isEqualTo("wy1")
    }

    @Test
    fun toggleCandidateRejectsDifferentSingerAndWrongLength() {
        val target = song("kg1", "晴天", "周杰伦", "", 269_000L)
        val candidates = listOf(song("wy9", "晴天", "别人", "", 180_000L, "wy"))
        assertThat(repository.pickToggleCandidate(target, candidates)).isNull()
    }

    @Test
    fun toggleCandidateRejectsInstrumentalVersion() {
        val target = song("kg1", "晴天", "周杰伦", "", 269_000L)
        val candidates = listOf(song("wy9", "晴天 伴奏", "周杰伦", "", 269_000L, "wy"))
        assertThat(repository.pickToggleCandidate(target, candidates)).isNull()
    }

    @Test
    fun toggleCandidateAcceptsReorderedSingerList() {
        val target = song("kg1", "只要平凡", "张杰、张碧晨", "", 240_000L)
        val candidates = listOf(song("wy9", "只要平凡", "张碧晨/张杰", "", 241_000L, "wy"))
        assertThat(repository.pickToggleCandidate(target, candidates)?.id).isEqualTo("wy9")
    }

    @Test
    fun toggleScorePrefersExactMatch() {
        val target = song("kg1", "晴天", "周杰伦", "叶惠美", 269_000L)
        val exact = song("wy1", "晴天", "周杰伦", "叶惠美", 269_000L, "wy")
        val loose = song("wy2", "晴天", "周杰伦", "", 300_000L, "wy")
        assertThat(repository.toggleMatchScore(target, exact))
            .isGreaterThan(repository.toggleMatchScore(target, loose))
    }

    // ---- 歌单搜索（docs/features/11-playlist-search.md） ----

    @Test
    fun playlistSearchUrlsMatchProviders() {
        val wy = repository.buildPlaylistSearchUrl("周杰伦", SourceType.WY)
        assertThat(wy?.queryParameter("type")).isEqualTo("1000")
        assertThat(wy?.queryParameter("s")).isEqualTo("周杰伦")

        val kw = repository.buildPlaylistSearchUrl("周杰伦", SourceType.KW)
        assertThat(kw?.queryParameter("ft")).isEqualTo("playlist")
        assertThat(kw?.queryParameter("all")).isEqualTo("周杰伦")

        val kg = repository.buildPlaylistSearchUrl("周杰伦", SourceType.KG)
        assertThat(kg?.host).isEqualTo("mobilecdn.kugou.com")
        assertThat(kg?.queryParameter("showtype")).isEqualTo("10")

        assertThat(repository.buildPlaylistSearchUrl("周杰伦", SourceType.TX)?.toString())
            .contains("musics.fcg")

        val mg = repository.buildPlaylistSearchUrl("周杰伦", SourceType.MG)
        assertThat(mg?.queryParameter("searchSwitch")).contains("songlist")
        assertThat(mg?.queryParameter("text")).isEqualTo("周杰伦")

        assertThat(repository.buildPlaylistSearchUrl("周杰伦", SourceType.CUSTOM)).isNull()
    }

    @Test
    fun playlistSearchRequestsMatchProviders() {
        val tx = repository.buildPlaylistSearchRequest("周杰伦", SourceType.TX)!!
        assertThat(tx.method).isEqualTo("POST")
        assertThat(tx.url.queryParameter("sign")).startsWith("zzc")
        val txBody = okio.Buffer().also { tx.body?.writeTo(it) }.readUtf8()
        assertThat(txBody).contains("\"search_type\":3")

        val mg = repository.buildPlaylistSearchRequest("周杰伦", SourceType.MG)!!
        assertThat(mg.header("sign")).isNotEmpty()
        assertThat(mg.header("deviceId")).isEqualTo("963B7AA0D21511ED807EE5846EC87D20")

        assertThat(repository.buildPlaylistSearchRequest("周杰伦", SourceType.CUSTOM)).isNull()
    }

    @Test
    fun playlistSearchParsersMatchProviderFields() {
        val wy = repository.parsePlaylistSearchResponse(
            """{"result":{"playlists":[{"id":6792103822,"name":"周杰伦精选","coverImgUrl":"https://p.example.com/c.jpg","trackCount":143,"playCount":35518868,"creator":{"nickname":"Buradarrr"},"description":"简介"}]}}""",
            SourceType.WY
        )
        assertThat(wy).hasSize(1)
        assertThat(wy[0].id).isEqualTo("6792103822")
        assertThat(wy[0].name).isEqualTo("周杰伦精选")
        assertThat(wy[0].coverUrl).isEqualTo("https://p.example.com/c.jpg")
        assertThat(wy[0].songCount).isEqualTo(143)
        assertThat(wy[0].playCount).isEqualTo(35518868L)
        assertThat(wy[0].creatorName).isEqualTo("Buradarrr")

        val kw = repository.parsePlaylistSearchResponse(
            """{'abslist':[{'playlistid':'2867496601','name':'终于等到周杰伦','pic':'https://img.example.com/1.jpg','songnum':'177','playcnt':'5680411','nickname':'第一天','intro':'简介'}]}""",
            SourceType.KW
        )
        assertThat(kw).hasSize(1)
        assertThat(kw[0].id).isEqualTo("2867496601")
        assertThat(kw[0].songCount).isEqualTo(177)
        assertThat(kw[0].playCount).isEqualTo(5680411L)
        assertThat(kw[0].creatorName).isEqualTo("第一天")

        val kg = repository.parsePlaylistSearchResponse(
            """{"status":1,"data":{"info":[{"specialid":6409645,"specialname":"周杰伦26周年","imgurl":"http://imge.kugou.com/soft/collection/{size}/a.jpg","songcount":194,"playcount":40185679,"nickname":"酷乐推荐","intro":""}]}}""",
            SourceType.KG
        )
        assertThat(kg).hasSize(1)
        assertThat(kg[0].id).isEqualTo("6409645")
        assertThat(kg[0].coverUrl).isEqualTo("http://imge.kugou.com/soft/collection/400/a.jpg")
        assertThat(kg[0].songCount).isEqualTo(194)

        val tx = repository.parsePlaylistSearchResponse(
            """{"music.search.SearchCgiService":{"code":0,"data":{"body":{"songlist":{"list":[{"dissid":"7039749142","dissname":"百听不厌的周杰伦","imgurl":"https://p.example.com/q.jpg","introduction":"简介","song_count":99,"listennum":421315131,"creator":{"name":"今晚月色很美"}}]}}}}}""",
            SourceType.TX
        )
        assertThat(tx).hasSize(1)
        assertThat(tx[0].id).isEqualTo("7039749142")
        assertThat(tx[0].name).isEqualTo("百听不厌的周杰伦")
        assertThat(tx[0].songCount).isEqualTo(99)
        assertThat(tx[0].creatorName).isEqualTo("今晚月色很美")

        val mg = repository.parsePlaylistSearchResponse(
            """{"code":"000000","songListResultData":{"result":[{"id":"233754996","name":"周杰伦精选100首","intro":"简介","userName":"山间啊","musicNum":"100","playNum":"2226840","musicListPicUrl":"https://p.example.com/m.png"}]}}""",
            SourceType.MG
        )
        assertThat(mg).hasSize(1)
        assertThat(mg[0].id).isEqualTo("233754996")
        assertThat(mg[0].songCount).isEqualTo(100)
        assertThat(mg[0].playCount).isEqualTo(2226840L)
        assertThat(mg[0].creatorName).isEqualTo("山间啊")
    }

    /** 平台歌单名/创建者常带 HTML 实体（酷我 `&nbsp;`、`&amp;`），卡片上必须显示为纯文本。 */
    @Test
    fun playlistSearchDecodesHtmlEntities() {
        val kw = repository.parsePlaylistSearchResponse(
            """{'abslist':[{'playlistid':'1','name':'粤语经典&nbsp;:&nbsp;信步人生','pic':'','songnum':'88','playcnt':'320000','nickname':'A&amp;B','intro':'第一行&#10;第二行'}]}""",
            SourceType.KW
        )
        assertThat(kw).hasSize(1)
        assertThat(kw[0].name).isEqualTo("粤语经典 : 信步人生")
        assertThat(kw[0].creatorName).isEqualTo("A&B")
        assertThat(kw[0].description).isEqualTo("第一行\n第二行")
    }

    /**
     * 解析失败必须抛出来，不能伪装成「无结果」。
     *
     * 平台改版、风控或网关异常时返回的往往是 HTML、空包或换了字段名，
     * 若一律吞成 emptyList，界面会显示「未检索到相关歌单」，
     * 用户会以为关键词没结果、反复换词，排障时也看不到任何异常痕迹。
     */
    @Test
    fun malformedPlaylistSearchResponseFailsInsteadOfLookingEmpty() {
        assertThrows(IllegalStateException::class.java) {
            repository.parsePlaylistSearchResponse("not json", SourceType.KW)
        }
        assertThrows(IllegalStateException::class.java) {
            repository.parsePlaylistSearchResponse("{}", SourceType.WY)
        }
        assertThrows(IllegalStateException::class.java) {
            repository.parsePlaylistSearchResponse("", SourceType.MG)
        }
        // 业务码非成功也算失败：酷狗 status=0、QQ code≠0、咪咕 code≠000000。
        assertThrows(IllegalStateException::class.java) {
            repository.parsePlaylistSearchResponse("""{"status":0,"data":{"info":[]}}""", SourceType.KG)
        }
        assertThrows(IllegalStateException::class.java) {
            repository.parsePlaylistSearchResponse(
                """{"music.search.SearchCgiService":{"code":1000,"data":{}}}""",
                SourceType.TX
            )
        }
    }

    /** 结构合法、平台也确实没有歌单时，才算「无结果」，不能当失败处理。 */
    @Test
    fun emptyPlaylistSearchEnvelopeReturnsNoResults() {
        assertThat(
            repository.parsePlaylistSearchResponse("""{"result":{"playlists":[]}}""", SourceType.WY)
        ).isEmpty()
        assertThat(
            repository.parsePlaylistSearchResponse("""{"status":1,"data":{"info":[]}}""", SourceType.KG)
        ).isEmpty()
    }

    @Test
    fun blankPlaylistSearchReturnsEmptySuccess() = runTest {
        val result = repository.searchPlaylistResult("  ", SourceType.WY)
        assertThat(result.isSuccess).isTrue()
        assertThat(result.getOrNull()).isEmpty()
    }

    // ---- 清理缓存：内存 LRU + 磁盘上的播放链接缓存 ----
    /**
     * 设置页「清理缓存」必须连磁盘上的播放链接缓存一起清掉：
     * 只清内存时，再次播放仍会命中 SharedPreferences 里的 24 小时链接，
     * 用户看到的就是「点了没反应」。
     */
    @Test
    fun clearCacheForcesNextResolveToMissDiskCache() = runTest {
        val (repo, stored) = repositoryWithPersistentPrefs()

        repo.resolveAudioUrl("kw", "2001", "320k")
        assertThat(mockEngine.resolveCount).isEqualTo(1)
        assertThat(stored.keys.filter { it != "cache_version" }).isNotEmpty()

        repo.clearCache()

        assertThat(stored.keys.filter { it != "cache_version" }).isEmpty()
        assertThat(repo.cacheSize()).isEqualTo(0)

        repo.resolveAudioUrl("kw", "2001", "320k")
        assertThat(mockEngine.resolveCount).isEqualTo(2)
    }

    /**
     * 设置页展示的缓存条数要把磁盘缓存算进去，否则内存 LRU 淘汰后用户看到的数字偏小。
     */
    @Test
    fun cacheSizeCountsEntriesThatOnlySurviveOnDisk() = runTest {
        val (repo, _) = repositoryWithPersistentPrefs()

        repeat(3) { index -> repo.resolveAudioUrl("kw", "300$index", "320k") }

        assertThat(repo.cacheSize()).isEqualTo(3)
    }

    @Test
    fun clearCacheOnEmptyCacheLeavesNothingBehind() = runTest {
        val (repo, stored) = repositoryWithPersistentPrefs()

        repo.clearCache()

        assertThat(repo.cacheSize()).isEqualTo(0)
        assertThat(stored.keys.filter { it != "cache_version" }).isEmpty()
    }

    /** 用 mockk 拼一个可用的 SharedPreferences，让持久化链接缓存路径能在 JVM 单测里跑。 */
    private fun repositoryWithPersistentPrefs(): Pair<SourceRepository, MutableMap<String, Any>> {
        val stored = mutableMapOf<String, Any>()
        val editor = io.mockk.mockk<android.content.SharedPreferences.Editor>(relaxed = true)
        val prefs = io.mockk.mockk<android.content.SharedPreferences>(relaxed = true)
        val context = io.mockk.mockk<android.content.Context>(relaxed = true)

        every { context.getSharedPreferences(any(), any()) } returns prefs
        every { context.filesDir } returns kotlin.io.path.createTempDirectory().toFile()
        every { prefs.edit() } returns editor
        every { prefs.all } answers { stored.toMap() }
        every { prefs.getString(any(), any()) } answers {
            stored[args[0] as String] as? String ?: (args[1] as? String)
        }
        every { editor.putString(any(), any()) } answers {
            stored[args[0] as String] = args[1] as String
            editor
        }
        every { editor.putInt(any(), any()) } answers {
            stored[args[0] as String] = args[1] as Int
            editor
        }
        every { editor.remove(any()) } answers {
            stored.remove(args[0] as String)
            editor
        }
        every { editor.clear() } answers {
            stored.clear()
            editor
        }

        return SourceRepository(mockEngine, LruMemoryCache(maxEntries = 2), context) to stored
    }
}
