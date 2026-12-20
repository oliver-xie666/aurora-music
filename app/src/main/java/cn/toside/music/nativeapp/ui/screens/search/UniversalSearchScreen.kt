package cn.toside.music.nativeapp.ui.screens.search

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.data.repository.ArtistItem
import cn.toside.music.nativeapp.data.repository.PlaylistRecommendation
import cn.toside.music.nativeapp.domain.model.HotChart
import cn.toside.music.nativeapp.domain.model.HotChartCatalog
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.ui.mvi.PlaybackIntent
import cn.toside.music.nativeapp.ui.mvi.PlaybackUiState
import cn.toside.music.nativeapp.ui.mvi.PlaybackViewModel
import cn.toside.music.nativeapp.ui.mvi.SearchCategory
import cn.toside.music.nativeapp.ui.screens.leaderboard.SourceTabBar
import cn.toside.music.nativeapp.ui.theme.AppIcons
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/**
 * Screen 02: Universal Cross-Source Search Screen.
 * 支持「单曲 / 歌单 / 歌手」分类切换；歌单搜索见 docs/features/11-playlist-search.md，
 * 歌手分类见 docs/features/18-artist-search.md。
 * Search currently uses the native KW/WY adapters; custom-source search is not wired yet.
 * Fully supports dynamic themes and 120Hz smooth list recycling.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun UniversalSearchScreen(
    playbackViewModel: PlaybackViewModel,
    onNavigateToSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val uiState by playbackViewModel.uiState.collectAsState()
    var query by remember { mutableStateOf(uiState.searchQuery) }

    val hotTags = listOf("海阔天空", "晴天", "七里香", "夜曲", "红豆", "千千阙歌", "光辉岁月", "纯音乐")
    val isPlaylistMode = uiState.searchCategory == SearchCategory.PLAYLIST
    val isArtistMode = uiState.searchCategory == SearchCategory.ARTIST

    val submitSearch: (String) -> Unit = { keyword ->
        if (keyword.isNotBlank()) {
            when (uiState.searchCategory) {
                SearchCategory.PLAYLIST -> playbackViewModel.onIntent(PlaybackIntent.PerformPlaylistSearch(keyword))
                SearchCategory.ARTIST -> playbackViewModel.onIntent(PlaybackIntent.PerformArtistSearch(keyword))
                SearchCategory.SONG -> playbackViewModel.onIntent(PlaybackIntent.PerformSearch(keyword))
            }
        }
    }

    val searchInCurrentCategory: (String) -> Unit = { keyword ->
        if (keyword.isNotBlank()) {
            when (uiState.searchCategory) {
                SearchCategory.PLAYLIST -> playbackViewModel.onIntent(PlaybackIntent.PerformPlaylistSearch(keyword))
                SearchCategory.ARTIST -> playbackViewModel.onIntent(PlaybackIntent.PerformArtistSearch(keyword))
                SearchCategory.SONG -> playbackViewModel.onIntent(PlaybackIntent.PerformSearch(keyword))
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(10.dp))

        // Search Bar
        SearchInputBar(
            query = query,
            onQueryChange = {
                query = it
                if (it.isBlank()) {
                    playbackViewModel.onIntent(PlaybackIntent.PerformSearch(""))
                    playbackViewModel.onIntent(PlaybackIntent.PerformPlaylistSearch(""))
                    playbackViewModel.onIntent(PlaybackIntent.PerformArtistSearch(""))
                }
            },
            onSearch = submitSearch
        )

        Spacer(modifier = Modifier.height(10.dp))

        // 单曲 / 歌单 / 歌手分类切换
        SearchCategoryTabs(
            selected = uiState.searchCategory,
            onSelect = { playbackViewModel.onIntent(PlaybackIntent.SwitchSearchCategory(it, query)) }
        )

        Spacer(modifier = Modifier.height(10.dp))

        // Platform tabs match the discovery page.
        SourceTabBar(
            selectedSource = uiState.selectedSource,
            onSourceSelected = { source ->
                playbackViewModel.onIntent(PlaybackIntent.SwitchSource(source))
                if (query.isNotBlank()) searchInCurrentCategory(query)
            },
            modifier = Modifier.fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
        )

        Spacer(modifier = Modifier.height(14.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isPlaylistMode) {
                playlistSearchContent(
                    uiState = uiState,
                    query = query,
                    hotTags = hotTags,
                    onTagClick = { tag ->
                        query = tag
                        playbackViewModel.onIntent(PlaybackIntent.PerformPlaylistSearch(tag))
                    },
                    onRetry = { playbackViewModel.onIntent(PlaybackIntent.PerformPlaylistSearch(uiState.searchQuery)) },
                    onPlaylistClick = { playlist ->
                        // 酷狗歌单详情缺标题/封面/简介/播放量，必须把搜索结果作为 seed 带进去。
                        playbackViewModel.onIntent(
                            PlaybackIntent.OpenPlaylist(playlist.source, playlist.id, playlist)
                        )
                    }
                )
            } else if (isArtistMode) {
                artistSearchContent(
                    uiState = uiState,
                    query = query,
                    hotTags = hotTags,
                    onTagClick = { tag ->
                        query = tag
                        playbackViewModel.onIntent(PlaybackIntent.PerformArtistSearch(tag))
                    },
                    onRetry = { playbackViewModel.onIntent(PlaybackIntent.PerformArtistSearch(uiState.searchQuery)) },
                    onArtistClick = { artist ->
                        // 点击歌手名称：关键词同步成歌手名并切到「单曲」分类搜其歌曲。
                        query = artist.name
                        playbackViewModel.onIntent(PlaybackIntent.SearchArtistSongs(artist.name))
                    }
                )
            } else {
                songSearchContent(
                    uiState = uiState,
                    query = query,
                    hotTags = hotTags,
                    onTagClick = { tag ->
                        query = tag
                        playbackViewModel.onIntent(PlaybackIntent.PerformSearch(tag))
                    },
                    playbackViewModel = playbackViewModel
                )
            }

            // Bottom space for floating mini island
            item(contentType = "bottom_spacer") {
                Spacer(modifier = Modifier.height(72.dp))
            }
        }
    }
}

/** Material 无障碍最小触控目标。视觉尺寸可以更小，但命中区不应低于此值。 */
private val TouchTargetSize = 48.dp

/** 分类切换 chip：单曲 / 歌单 / 歌手。 */
@Composable
private fun SearchCategoryTabs(
    selected: SearchCategory,
    onSelect: (SearchCategory) -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SearchCategory.values().forEach { category ->
            val isSelected = category == selected
            Box(
                modifier = Modifier
                    .height(TouchTargetSize)
                    .defaultMinSize(minWidth = TouchTargetSize)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onSelect(category) }
                    .semantics { contentDescription = "切换到${category.label}" },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (isSelected) AuroraTheme.colors.accentPrimary
                            else AuroraTheme.colors.cardBackground
                        )
                        .padding(horizontal = 18.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = category.label,
                        color = if (isSelected) Color.Black else AuroraTheme.colors.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun LazyListScope.songSearchContent(
    uiState: PlaybackUiState,
    query: String,
    hotTags: List<String>,
    onTagClick: (String) -> Unit,
    playbackViewModel: PlaybackViewModel
) {
    // 热门榜单详情：返回箭头 + 榜单标题 + 加载 / 失败 / 歌曲列表
    val activeChart = uiState.activeHotChart
    if (activeChart != null) {
        item(contentType = "chart_header") {
            HotChartDetailHeader(
                chart = activeChart,
                onBack = { playbackViewModel.onIntent(PlaybackIntent.CloseHotChart) }
            )
        }
        when {
            uiState.isLoadingHotChart -> item(contentType = "chart_loading") {
                SearchLoadingRow(text = "正在加载${activeChart.title}...")
            }
            uiState.hotChartError != null -> item(contentType = "chart_error") {
                SearchErrorBlock(
                    title = "榜单加载失败",
                    message = uiState.hotChartError ?: "请检查网络后重试。",
                    onRetry = { playbackViewModel.onIntent(PlaybackIntent.OpenHotChart(activeChart)) }
                )
            }
            uiState.hotChartSongs.isEmpty() -> item(contentType = "chart_empty") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "该榜单暂时没有歌曲",
                        color = AuroraTheme.colors.textSecondary,
                        fontSize = 13.sp
                    )
                }
            }
            else -> {
                item(contentType = "chart_songs_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "共 ${uiState.hotChartSongs.size} 首",
                            color = AuroraTheme.colors.textSecondary,
                            fontSize = 12.sp
                        )
                        Text(
                            text = "播放全部 ▶",
                            color = AuroraTheme.colors.accentPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable {
                                playbackViewModel.onIntent(PlaybackIntent.SetQueue(uiState.hotChartSongs, 0))
                            }
                        )
                    }
                }
                itemsIndexed(
                    items = uiState.hotChartSongs,
                    key = { index, song -> "chart_${activeChart.id}_${song.source}_${song.id}_$index" },
                    contentType = { _, _ -> "chart_song_row" }
                ) { _, song ->
                    SongSearchRow(song = song, playbackViewModel = playbackViewModel)
                }
            }
        }
        return
    }

    // Hot tags & Initial guidance when query is empty
    if (query.isEmpty() && uiState.searchResults.isEmpty()) {
        item(contentType = "hot_tags") {
            SearchHotTags(
                tags = hotTags,
                onTagClick = onTagClick,
                modifier = Modifier.padding(bottom = 12.dp)
            )
        }
        val charts = HotChartCatalog.forSource(uiState.selectedSource)
        if (charts.isNotEmpty()) {
            item(contentType = "hot_charts") {
                HotChartSection(
                    charts = charts,
                    onChartClick = { chart ->
                        playbackViewModel.onIntent(PlaybackIntent.OpenHotChart(chart))
                    },
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }
        }
        item(contentType = "search_guide") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(AuroraTheme.colors.cardBackground)
                    .border(0.5.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(16.dp))
                    .padding(20.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.Search,
                        contentDescription = null,
                        tint = AuroraTheme.colors.textTertiary,
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = "搜索在线音乐",
                        color = AuroraTheme.colors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "输入歌曲、歌手或专辑名，按回车开始搜索\n当前支持酷我、酷狗、QQ音乐、网易云、咪咕五个平台",
                        color = AuroraTheme.colors.textSecondary,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        lineHeight = 16.sp
                    )
                }
            }
        }
    }

    // Searching indicator
    if (uiState.isSearching) {
        item(contentType = "searching_indicator") {
            SearchLoadingRow(text = "正在全网音源检索中...")
        }
    } else if (uiState.searchError != null && uiState.searchQuery.isNotBlank()) {
        item(contentType = "search_error") {
            SearchErrorBlock(
                title = "搜索失败",
                message = uiState.searchError ?: "请检查网络后重试。",
                onRetry = { playbackViewModel.onIntent(PlaybackIntent.PerformSearch(uiState.searchQuery)) }
            )
        }
    } else if (uiState.searchQuery.isNotBlank() && uiState.searchResults.isEmpty()) {
        item(contentType = "empty_results") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(AuroraTheme.colors.cardBackground)
                    .border(0.5.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(16.dp))
                    .padding(20.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.Warning,
                        contentDescription = null,
                        tint = Color(0xFFFFAB00),
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = "未检索到相关曲目",
                        color = AuroraTheme.colors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "未在当前平台找到与 \"${uiState.searchQuery}\" 相关的结果。\n请检查网络后重试，或切换上方平台源。",
                        color = AuroraTheme.colors.textSecondary,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        lineHeight = 18.sp
                    )
                    Button(
                        onClick = { playbackViewModel.onIntent(PlaybackIntent.PerformSearch(uiState.searchQuery)) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AuroraTheme.colors.accentPrimary,
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("重试", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    } else if (uiState.searchResults.isNotEmpty()) {
        item(contentType = "results_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "搜索结果 (${uiState.searchResults.size} 首)",
                    color = AuroraTheme.colors.textSecondary,
                    fontSize = 12.sp
                )
                Text(
                    text = "播放全部 ▶",
                    color = AuroraTheme.colors.accentPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable {
                        playbackViewModel.onIntent(PlaybackIntent.SetQueue(uiState.searchResults, 0))
                    }
                )
            }
        }

        // Render Real Search Results with contentType
        itemsIndexed(
            items = uiState.searchResults,
            key = { index, song -> "${song.source}_${song.id}_$index" },
            contentType = { _, _ -> "song_row" }
        ) { _, song ->
            SongSearchRow(song = song, playbackViewModel = playbackViewModel)
        }
    }
}

private fun LazyListScope.playlistSearchContent(
    uiState: PlaybackUiState,
    query: String,
    hotTags: List<String>,
    onTagClick: (String) -> Unit,
    onRetry: () -> Unit,
    onPlaylistClick: (PlaylistRecommendation) -> Unit
) {
    if (query.isEmpty() && uiState.playlistSearchResults.isEmpty() && !uiState.isSearchingPlaylists) {
        item(contentType = "playlist_hot_tags") {
            SearchHotTags(
                tags = hotTags,
                onTagClick = onTagClick,
                modifier = Modifier.padding(bottom = 12.dp)
            )
        }
        item(contentType = "playlist_guide") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(AuroraTheme.colors.cardBackground)
                    .border(0.5.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(16.dp))
                    .padding(20.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.Search,
                        contentDescription = null,
                        tint = AuroraTheme.colors.textTertiary,
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = "搜索歌单",
                        color = AuroraTheme.colors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "输入关键词，搜索当前平台的歌单\n切到「单曲」可以继续搜歌曲",
                        color = AuroraTheme.colors.textSecondary,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        lineHeight = 16.sp
                    )
                }
            }
        }
        return
    }

    if (uiState.isSearchingPlaylists) {
        item(contentType = "playlist_loading") {
            SearchLoadingRow(text = "正在检索歌单...")
        }
        return
    }

    if (uiState.playlistSearchError != null && uiState.searchQuery.isNotBlank()) {
        item(contentType = "playlist_error") {
            SearchErrorBlock(
                title = "歌单搜索失败",
                message = uiState.playlistSearchError ?: "请检查网络后重试。",
                onRetry = onRetry
            )
        }
        return
    }

    if (uiState.searchQuery.isNotBlank() && uiState.playlistSearchResults.isEmpty()) {
        item(contentType = "playlist_empty") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(AuroraTheme.colors.cardBackground)
                    .border(0.5.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(16.dp))
                    .padding(20.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.Warning,
                        contentDescription = null,
                        tint = Color(0xFFFFAB00),
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = "未检索到相关歌单",
                        color = AuroraTheme.colors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "未在当前平台找到与 \"${uiState.searchQuery}\" 相关的歌单。\n请尝试切换上方平台源，或换个关键词。",
                        color = AuroraTheme.colors.textSecondary,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        lineHeight = 18.sp
                    )
                }
            }
        }
        return
    }

    if (uiState.playlistSearchResults.isNotEmpty()) {
        item(contentType = "playlist_results_header") {
            Text(
                text = "歌单结果 (${uiState.playlistSearchResults.size} 个)",
                color = AuroraTheme.colors.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(bottom = 6.dp)
            )
        }
        itemsIndexed(
            items = uiState.playlistSearchResults,
            key = { index, playlist -> "${playlist.source.id}_${playlist.id}_$index" },
            contentType = { _, _ -> "playlist_card" }
        ) { _, playlist ->
            PlaylistSearchCard(playlist = playlist, onClick = { onPlaylistClick(playlist) })
        }
    }
}


private fun LazyListScope.artistSearchContent(
    uiState: PlaybackUiState,
    query: String,
    hotTags: List<String>,
    onTagClick: (String) -> Unit,
    onRetry: () -> Unit,
    onArtistClick: (ArtistItem) -> Unit
) {
    if (query.isEmpty() && uiState.artistSearchResults.isEmpty() && !uiState.isSearchingArtists) {
        item(contentType = "artist_hot_tags") {
            SearchHotTags(
                tags = hotTags,
                onTagClick = onTagClick,
                modifier = Modifier.padding(bottom = 12.dp)
            )
        }
        item(contentType = "artist_guide") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(AuroraTheme.colors.cardBackground)
                    .border(0.5.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(16.dp))
                    .padding(20.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.Person,
                        contentDescription = null,
                        tint = AuroraTheme.colors.textTertiary,
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = "搜索歌手",
                        color = AuroraTheme.colors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "输入歌手名，按热度查看当前平台匹配到的歌手\n点击歌手即可查看并播放其歌曲",
                        color = AuroraTheme.colors.textSecondary,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        lineHeight = 16.sp
                    )
                }
            }
        }
        return
    }

    if (uiState.isSearchingArtists) {
        item(contentType = "artist_loading") {
            SearchLoadingRow(text = "正在检索歌手...")
        }
        return
    }

    if (uiState.artistSearchError != null && uiState.searchQuery.isNotBlank()) {
        item(contentType = "artist_error") {
            SearchErrorBlock(
                title = "歌手搜索失败",
                message = uiState.artistSearchError ?: "请检查网络后重试。",
                onRetry = onRetry
            )
        }
        return
    }

    if (uiState.searchQuery.isNotBlank() && uiState.artistSearchResults.isEmpty()) {
        item(contentType = "artist_empty") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(AuroraTheme.colors.cardBackground)
                    .border(0.5.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(16.dp))
                    .padding(20.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.Warning,
                        contentDescription = null,
                        tint = Color(0xFFFFAB00),
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = "未检索到相关歌手",
                        color = AuroraTheme.colors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "未在当前平台找到与 \"${uiState.searchQuery}\" 相关的歌手。\n请尝试切换上方平台源，或换个关键词。",
                        color = AuroraTheme.colors.textSecondary,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        lineHeight = 18.sp
                    )
                }
            }
        }
        return
    }

    if (uiState.artistSearchResults.isNotEmpty()) {
        item(contentType = "artist_results_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "歌手结果 (${uiState.artistSearchResults.size} 位)",
                    color = AuroraTheme.colors.textSecondary,
                    fontSize = 12.sp
                )
                Text(
                    text = "按热度排列",
                    color = AuroraTheme.colors.textTertiary,
                    fontSize = 11.sp
                )
            }
        }
        itemsIndexed(
            items = uiState.artistSearchResults,
            key = { index, artist -> "${artist.source.id}_${artist.id}_$index" },
            contentType = { _, _ -> "artist_row" }
        ) { _, artist ->
            ArtistSearchRow(artist = artist, onClick = { onArtistClick(artist) })
        }
    }
}

@Composable
private fun SearchLoadingRow(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = AuroraTheme.colors.accentPrimary,
                strokeWidth = 2.dp
            )
            Text(text = text, color = AuroraTheme.colors.textSecondary, fontSize = 13.sp)
        }
    }
}

@Composable
private fun SearchErrorBlock(title: String, message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(title, color = AuroraTheme.colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text(message, color = AuroraTheme.colors.textSecondary, fontSize = 12.sp, textAlign = TextAlign.Center)
        Button(onClick = onRetry) {
            Text("重试")
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongSearchRow(song: SongItem, playbackViewModel: PlaybackViewModel) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(
                onClick = { playbackViewModel.onIntent(PlaybackIntent.Play(song)) },
                onLongClick = { playbackViewModel.onIntent(PlaybackIntent.OpenSongActions(song)) }
            )
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.name,
                color = AuroraTheme.colors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${song.singer} • ${song.album.ifEmpty { "单曲" }}",
                    color = AuroraTheme.colors.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(6.dp))
                // Source Tag
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(0x332979FF))
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = song.source.uppercase(),
                        color = Color(0xFF2979FF),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                // Quality Badge
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .background(AuroraTheme.colors.accentPrimary.copy(alpha = 0.15f))
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = song.quality.badge,
                        color = AuroraTheme.colors.accentPrimary,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // 三个按钮统一 48dp 命中区（Material 最小触控目标），视觉尺寸维持原样；
        // 描述挂在外层可点节点上，读屏与 uiautomator 量到的都是真实触控区。
        Box(
            modifier = Modifier
                .size(TouchTargetSize)
                .clip(CircleShape)
                .clickable { playbackViewModel.onIntent(PlaybackIntent.InsertNext(song)) }
                .semantics { contentDescription = "添加到下一首" },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = AppIcons.Add,
                contentDescription = null,
                tint = AuroraTheme.colors.textSecondary,
                modifier = Modifier.size(20.dp)
            )
        }

        Box(
            modifier = Modifier
                .size(TouchTargetSize)
                .clip(CircleShape)
                .clickable { playbackViewModel.onIntent(PlaybackIntent.Play(song)) }
                .semantics { contentDescription = "播放" },
            contentAlignment = Alignment.Center
        ) {
            // 圆盘本体仍是 32dp，点圆盘外沿同样生效。
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(AuroraTheme.colors.cardBackground)
                    .border(0.5.dp, AuroraTheme.colors.borderGlass, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = AppIcons.PlayArrow,
                    contentDescription = null,
                    tint = AuroraTheme.colors.textPrimary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Box(
            modifier = Modifier
                .size(TouchTargetSize)
                .clip(CircleShape)
                .clickable { playbackViewModel.onIntent(PlaybackIntent.OpenSongActions(song)) }
                .semantics { contentDescription = "更多操作" },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = AppIcons.MoreVert,
                contentDescription = null,
                tint = AuroraTheme.colors.textTertiary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}
