# 02 歌单发现与详情解析

> **状态**：已实现
> **负责人**：项目作者
> **关联**：ADR-0002（URL 缓存与 prefs）、`features/01-source-import-and-resolve.md`
> **最后验证**：2026-12-11，OPPO PKJ110 / Android 16 —— 搜索五项修复真机闭环：IL1Z89 平台错误码与风控不再伪装成「未检索到相关曲目」，改显「搜索失败 + 重试」；IL1Z8F 空态文案不再指向音源脚本；IL1ZB0 未回车直接切分类时按输入框当前词发起请求；IL1ZB5 结果行三按钮与热门标签命中区 dump 为 126×126px（48dp）；IL1ZB2 三处歌单封面改走 `CoverLoader`，`app/src/main` 中 `openStream` 清零。取证 `test-results/adb/2026-12-11-issues/`。更早 2026-12-09，OPPO PKJ110 / Android 16 —— 搜索结果歌手名 Unicode 解码真机闭环：修复前酷我残留 `DJ杨洋\&何友\&酒乐\&DJ`、`周杰伦\&五月天`（平台返回双重 `\uXXXX` 转义），修复后酷我/酷狗/QQ/网易云四平台及歌单详情均为 0 个反斜杠或 `\u` 字面量；咪咕搜索页无独立按钮，改由单测覆盖解析路径。取证 `test-results/adb/2026-12-08-unicode-verify/REPORT.md`。更早 2026-12-04：五平台推荐歌单全部 HTTP 200（酷狗 20 / 酷我 36 / QQ 36 / 网易云 36 / 咪咕 124 条），歌单详情 22 首正常渲染，搜索「海阔天空」30 条

## 1. 一句话说明

用户不用导入任何音源脚本，就能在发现页浏览五个平台的推荐歌单，打开歌单看曲目，或直接搜索歌曲。

## 2. 目标

- 发现页按平台并发拉取推荐歌单，单平台失败不影响其它平台。
- 从平台链接或 ID 打开歌单，看到标题、封面、简介、播放量与曲目列表。
- 按平台搜索歌曲，结果可直接播放、收藏、下载。

## 3. 非目标（这次不做）

- 不依赖 JS 音源：发现、搜索、歌单详情全部走原生 HTTP 解析（音源只影响**取链**）。
- 不做跨平台歌单链接互转（酷我链接贴到 QQ 标签下不会自动识别）。
- 不做歌单编辑 / 歌单内搜索（收藏歌单见 `16-favorite-playlist.md`）。
- 自定义音源（`CUSTOM`）不提供歌单详情与推荐。

## 4. 用户可见行为

| 场景 | 表现 |
| --- | --- |
| 进入发现页 | 顶部平台 tab（酷我/酷狗/QQ/网易/咪咕）+ 三列歌单网格；下拉刷新换一批 |
| 某平台失败 | 该平台区域显示 `"<平台>暂无推荐歌单"` 或具体错误，并提供「重试」「复制发现页日志」；其它平台照常显示 |
| 全部平台都空 | `"暂时没有获取到推荐歌单。音源脚本只影响播放解析，不影响这些公开歌单请求。"` |
| 切平台 tab | 只切换展示，不重新请求（五个平台数据是一次性并发取回的） |
| 打开歌单 | 有「打开歌单」入口：选平台 → 粘贴链接或 ID → 解析 → 进入详情 |
| 歌单详情 | 封面 168dp + 播放量角标 `▶ x.x万` + 标题（最多 2 行）+ `平台 · N 首 · 总时长`；本地已下载且文件可读的曲目在歌名旁显示绿色小勾，小节标题显示「✓ 已下载 K 首」 |
| 歌单多选 | 长按歌曲或点右上「多选」进入多选，勾选后可「下载选择」只下这批歌，详见 `06-playlist-multi-select.md` |
| 搜索 | 输入关键词 → 结果 30 条，含歌名、歌手、音质徽标（SD/SQ/HQ）、播放按钮 |

## 5. 数据与接口

**推荐歌单**（`recommendedPlaylistUrl`，UA 用 `DISCOVERY_UA`，各平台带不同 Referer）

| 平台 | 接口 | 条数 |
| --- | --- | --- |
| 酷我 | `http://wapi.kuwo.cn/api/pc/classify/playlist/getRcmPlayList`，`order=new` | `rn=36` |
| 酷狗 | `http://www2.kugou.kugou.com/yueku/v9/special/getSpecial`，`t=5`（推荐） | 由接口决定 |
| QQ | `https://u.y.qq.com/cgi-bin/musicu.fcg`，`PlaylistSquare/GetRecommendWhole` | `Size=36`，`From=(p-1)*36` |
| 网易 | `https://music.163.com/api/playlist/list`，`cat=全部&order=hot` | `limit=36` |
| 咪咕 | `https://app.c.nf.migu.cn/pc/bmw/page-data/playlist-square-recommend/v1.0` | 由接口决定 |

并发取回：`fetchAllPlatformPlaylists(page)` 用 `async/awaitAll`；失败折叠成 `PlatformPlaylists(source, emptyList(), error)`，不抛出。

**歌单详情**（`openPlaylist(source, linkOrId, seed)`）

| 平台 | 数据来源要点 | seed 兜底情况 |
| --- | --- | --- |
| 酷我 | `pl.svc?op=getlistinfo`，`musiclist` 最多 200；`formats` 拆成 `declaredQualities` | 字段自带，seed 基本不生效 |
| 酷狗 | `special/song`，`pagesize=300`；`filename` 按 `" - "` 拆歌手/歌名 | **必须靠 seed**：标题/封面/简介/播放量全缺 |
| QQ | 旧接口 `cdlist[0].songlist`；失败回退 uniform 接口（`song_num=200`，最多 25 页） | 旧接口可兜底；uniform 标题非空故覆盖不了 |
| 网易 | `/api/playlist/detail` 或 eapi batch，`tracks` 去重 | 正常路径全字段 |
| 咪咕 | `resource/playlist/v2.0` + 分页 100×5 页 | 详情请求失败时封面/简介/播放量可兜底 |

`mergePlaylistSeed` 规则：`title` / `coverUrl` / `description` 为空才取 seed，`playCount == 0` 才取 seed。曲目为空直接失败 `"歌单已打开，但平台没有返回歌曲"`。

**ID / 链接识别**（`extractPlaylistId`）

1. 整串匹配 `^[A-Za-z0-9_-]+$` → 当作纯 ID。
2. 文本里出现 `id|pid|specialid|disstid|playlist` `=/:` 值 → 取值。
3. `http/https` URL → 按平台取 query（酷我 `pid`、酷狗 `specialid`/`global_collection_id`、QQ `disstid`/`id`、网易 `id`、咪咕 `playlistId`/`id`）。
4. path 兜底：最后一段匹配 ID 规则，或 `([0-9]{3,})\.html` 抽数字。
5. 全失败报 `"无法从链接解析<平台>歌单 ID；请检查所选平台标签"`。

**搜索**（`searchMusicResult`，各平台 `pageSize/limit/rn = 30`）

| 平台 | 接口 |
| --- | --- |
| 酷我 | `http://search.kuwo.cn/r.s`，`ft=music&client=kt&rformat=json` |
| 酷狗 | `https://songsearch.kugou.com/song_search_v2` |
| QQ | `https://u.y.qq.com/cgi-bin/musics.fcg`（POST，body 经 `AuroraCrypto.zzcSign` 签名） |
| 网易 | `https://music.163.com/api/search/get/web`，`type=1` |
| 咪咕 | `https://jadeite.migu.cn/music_search/v3/search/searchAll`，`isCopyright=1` |

## 6. 实现要点

- **音质徽标来源**：搜索解析里网易与酷我**强制** `quality = LOSSLESS`，所以列表显示 `SQ`；酷狗/QQ/咪咕不设 quality，落默认 `STANDARD` 显示 `SD`。徽标文案是 `AudioQuality.badge`（SD/HQ/SQ/Hi-Res），下载选择器里用的是 `label.uppercase()`（128K/320K/FLAC），两套写法不要混。
- **实体清理**：`decodeEntities` 只处理 `&amp; &lt; &gt; &quot; &#39; &nbsp; &#10; &#xA; <br>`；**不处理 `\uXXXX`**，这是本轮真机歌手名出现 `\u0026` 字面量的直接原因（见 `runbooks/device-test.md` 第 8 节）。
- **搜索失败口径**：HTTP 非 2xx → `"搜索请求失败：HTTP <code>"`；空查询返回空成功，不算错误。
- **平台切换**：搜索页切 tab 会先 `SwitchSource` 再重发同一 query；发现页切 tab 不重发。
- **已下载标记与跳过（2026-12-15）**：`PlaylistDetailScreen` 读取 `PlaybackUiState.localDownloadIndex`，`SongRow` 按 `isDownloaded(song)` 在歌名旁渲染绿色对勾（与收藏曲目行、歌单卡片角标同一套判定）；`SectionHeader` 用 `downloadedCount(playlist.songs)` 显示「已下载 K 首」。「下载全部 / 下载选择」先 `withoutDownloaded()` 过滤再开音质面板并传 `EnqueueDownload(skipDownloaded = true)`，所选全部已下载时提示「所选歌曲都已下载，无需重复添加」而不重复入队。
- **已知缺陷（未修）**：`refreshLeaderboard()` 先 `page + 1` 再请求，而首屏也走同一入口，所以**首次加载请求的是 page=2**，用户看到的第一批不是最新页。页码到 `DISCOVERY_PAGE_LIMIT=5` 后回到 1。

## 7. 验收条件

- [ ] 冷启动进入发现页，五个平台中至少四个有卡片；某平台失败时只有该区域显示错误与重试按钮。
- [ ] 下拉刷新后卡片变化，且不会因为某平台失败把已有内容清空。
- [ ] 点卡片进入详情，标题/封面/播放量/曲目数正确；酷狗来源的详情标题来自卡片 seed。
- [ ] 对五个平台各贴一条真实链接，都能打开对应歌单；贴错平台的链接给出「无法从链接解析…」提示。
- [ ] 搜索「海阔天空」返回 30 条，含 `SQ`/`SD` 徽标，点播放能出流。
- [ ] 搜索空关键词不发请求、不报错。
- [ ] 歌单内「播放全部」「下载全部」入口可用（下载见 `features/05-song-download.md`）。
- [x] 歌单详情行内显示已下载绿勾与小节「已下载 K 首」；「下载全部 / 下载选择」跳过本地已下载曲目（2026-12-15 真机：周杰伦大赏 100 首全部打勾、标题「已下载 100 首」，点「下载全部」提示无需重复添加；单测 `LocalDownloadIndexTest.downloadedCountMatchesSongsPresentInTheList`）。取证 `test-results/adb/2026-12-15-playlist-detail-downloaded-marker/`。
- [ ] 歌单内长按歌曲进入多选，选中后「下载选择」只入队选中的歌（见 `06-playlist-multi-select.md`）。

## 8. 怎么测

**单元测试**：`SourceRepositoryTest` 里覆盖推荐歌单解析（酷我/咪咕/酷狗）、网易详情解析（含 cover/description）、实体解码、五平台链接 ID 提取、搜索 URL 编码与字段映射、畸形响应不崩。

**真机步骤**

```bash
./gradlew testDebugUnitTest assembleDebug
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
```

1. 冷启动看五平台卡片 → 截图归档。
2. 选热门词搜索 → 核对 30 条与徽标。
3. 贴五种链接各测一次（测试数据见 `SourceRepositoryTest.playlistIdExtractionSupportsFivePlatformLinks`）。
4. `logcat` 过滤 `[DISCOVERY]`，确认「响应 HTTP 200」「解析完成：N 条」。

## 9. 风险与回滚

- 五个平台接口均为非官方公开接口，随时可能改字段或限流；解析失败只影响对应平台。
- 酷狗详情缺字段是接口限制，只能靠卡片 seed 兜底；从「打开歌单」入口进的酷狗歌单会没有标题封面。
- 回滚：发现页可整块降级为「仅搜索」，不影响播放与下载。
