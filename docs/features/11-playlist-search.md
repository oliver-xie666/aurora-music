# 11 搜索页歌单搜索

> **状态**：已确认
> **负责人**：项目作者
> **关联**：Issue #IL1F2U、`features/02-discovery-and-playlist.md`
> **最后验证**：2026-12-11 / PKJ110（OPPO，Android 16 / API 36，1080×2376 @420dpi）/ 通过 —— 切分类口径统一：`SwitchSearchCategory` 携带输入框当前值，未回车直接点「歌单/单曲」时请求关键词与输入一致（第 4 步复现路径实测，取证 `test-results/adb/2026-12-11-issues/IL1ZB0-1..3-*.png`）；分类 chip 与热门标签命中区补到 48dp，视觉尺寸未变（`IL1ZB5-*`）。2026-12-10 改解析失败语义与凭据收敛，闸门①②通过，接口行为未变，见第 10 节；2026-12-08 五平台真机验收见第 8 节）

## 1. 一句话说明

用户在搜索页除了搜歌曲，还能按平台搜歌单，点开就能播放。

## 2. 目标

- 搜索页顶部提供「单曲 / 歌单」分类切换，默认「单曲」，行为与现状一致。
- 切到「歌单」后输入关键词，展示当前选中平台的歌单卡片（封面、标题、曲目数、播放量、创建者、来源）。
- 点击歌单卡片进入歌单详情，可播放全部、下载全部。
- 五个平台（酷我 / 酷狗 / QQ / 网易 / 咪咕）均支持歌单搜索；单平台失败不影响其它平台。

## 3. 非目标（这次不做）

- 不做跨平台聚合歌单搜索（一次只搜当前选中平台，与现有歌曲搜索口径一致）。
- 不做歌单收藏、歌单内搜索、歌单编辑。
- 不做歌手 / 专辑 / 歌词分类搜索，本次只加「歌单」一类。
- 自定义音源（`CUSTOM`）不提供歌单搜索。

## 4. 用户可见行为

| 步骤 | 用户操作 | 期望结果 |
| --- | --- | --- |
| 1 | 进入搜索页 | 顶部出现「单曲 / 歌单」分类切换，默认选中「单曲」；下方仍显示热门词与搜索引导 |
| 2 | 切到「歌单」 | 分类高亮切换；若已有查询词，立即按当前平台重发歌单搜索；否则显示「搜索歌单」引导 |
| 3 | 输入关键词并按回车 | 显示加载态「正在检索歌单…」；成功后按当前平台展示歌单卡片 |
| 4 | 查看歌单卡片 | 封面、标题（最多 2 行）、`N 首 · ▶ x.x万`、创建者、平台徽标 |
| 5 | 点击歌单卡片 | 打开歌单详情页，标题/封面/曲目数与卡片一致；可「播放全部」「下载全部」 |
| 6 | 切换平台 tab | 按新平台重发当前关键词的歌单搜索（与歌曲搜索口径一致） |
| 7 | 清空关键词 | 不发请求、不报错，回到分类引导态 |

**异常与边界**

- 请求失败（非 2xx）：显示「歌单搜索失败：HTTP <code>」与「重试」按钮，不崩溃。
- 解析畸形响应：返回空列表，按「无结果」处理，不崩溃。
- 空关键词：不发请求，直接回到引导态。
- 某平台不支持（`CUSTOM`）：提示「当前音源不支持歌单搜索」，不发请求。
- 无结果：显示「未检索到相关歌单」，并提示切换平台。

## 5. 数据与接口

**五平台歌单搜索接口（2026-12-08 实测通过，均返回 200 且有数据）**

| 平台 | 请求 | 关键参数 | 歌单 ID | 标题 | 封面 | 曲目数 | 播放量 | 创建者 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 网易 | GET `music.163.com/api/search/get/web` | `type=1000` `s` `limit` `offset` | `id` | `name` | `coverImgUrl` | `trackCount` | `playCount` | `creator.nickname` |
| 酷我 | GET `search.kuwo.cn/r.s` | `ft=playlist` `all` `pn` `rn` `rformat=json` `encoding=utf8` | `playlistid` | `name` | `pic`/`hts_pic` | `songnum` | `playcnt` | `nickname` |
| 酷狗 | GET `mobilecdn.kugou.com/api/v3/search/special` | `keyword` `page` `pagesize` `showtype=10` `plat=0` | `specialid` | `specialname` | `imgurl` | `songcount` | `playcount` | `nickname` |
| QQ | POST `u.y.qq.com/cgi-bin/musics.fcg?sign=` | `search_type=3` `num_per_page` `page_num` | `dissid` | `dissname` | `imgurl` | `song_count` | `listennum` | `creator.name` |
| 咪咕 | GET `jadeite.migu.cn/music_search/v3/search/searchAll` | `searchSwitch={"songlist":1}` + 签名头 | `id` | `name` | `musicListPicUrl` | `musicNum` | `playNum` | `userName` |

**分页**：统一每页 30。网易 `offset/limit`、酷我 `pn/rn`、酷狗 `page/pagesize`、QQ `page_num/num_per_page`、咪咕 `pageNo/pageSize`。

**数据结构变更**

`PlaylistRecommendation` 新增两个带默认值的字段，不破坏现有调用：

| 字段 | 类型 | 默认值 | 含义 |
| --- | --- | --- | --- |
| `songCount` | `Int` | `0` | 歌单曲目数 |
| `creatorName` | `String` | `""` | 创建者昵称 |

**无需迁移旧数据**：该模型不落盘，只存在于内存与网络解析结果。

## 6. 实现要点

- **分层落位**
  - `data/repository/SourceRepository.kt`：新增 `searchPlaylistResult(query, source)`、`buildPlaylistSearchRequest(query, source)`、`parsePlaylistSearchResponse(json, source)`。五平台解析复用现有 `AuroraCrypto.zzcSign`（QQ）与 `md5Hex`（咪咕）。
  - `ui/mvi/PlaybackUiState.kt`：新增 `searchCategory`、`playlistSearchResults`、`isSearchingPlaylists`、`playlistSearchError`。
  - `ui/mvi/PlaybackIntent.kt`：新增 `PerformPlaylistSearch(query)`、`SwitchSearchCategory(category)`。
  - `ui/mvi/PlaybackViewModel.kt`：新增 `performPlaylistSearch`，用独立 `playlistSearchRequestId` 做竞态保护，与歌曲搜索互不干扰。
  - `ui/screens/search/UniversalSearchScreen.kt`：顶部加分类切换，歌单分类下渲染卡片；新增 `PlaylistSearchCard` 组件。
- **关键实现细节**
  1. 酷我返回单引号 JS 对象，沿用现有 `JSONObject` 解析（与歌曲搜索同路径）。
  2. 酷狗 `msearchcdn.kugou.com` 不通，必须用 `mobilecdn.kugou.com`；`imgurl` 的 `{size}` 替换为 `400`。
  3. QQ 必须 `musics.fcg` + `zzcSign` + POST + `search_type=3`；`musicu.fcg` 匿名返回 `2001`。
  4. 咪咕复用现有 md5 签名，`searchSwitch` 只开 `songlist=1`。
  5. 酷狗歌单详情缺标题/封面/简介/播放量，点击卡片时把 `PlaylistRecommendation` 作为 `seed` 传入 `OpenPlaylist`。
- **与其他模块交互**：歌单详情完全复用现有 `openPlaylist` 与 `PlaylistDetailScreen`，不新增详情链路。

## 7. 验收条件

- [x] 搜索页顶部出现「单曲 / 歌单」分类切换，默认「单曲」，歌曲搜索行为与改动前一致。
- [x] 切到「歌单」并搜索关键词，展示当前平台歌单卡片，含封面、标题、曲目数、播放量、创建者、平台徽标。
- [x] 点击歌单卡片进入歌单详情，标题/封面/曲目数与卡片一致，可「播放全部」「下载全部」。
- [x] 五个平台各搜一次歌单均能返回结果；单平台失败只显示该平台错误与重试，不影响切换其它平台。
- [x] 空关键词不发请求、不报错；切换平台 tab 会按新平台重发当前关键词。
- [x] 无结果、请求失败、解析畸形响应三种情况均不崩溃，并显示对应提示。

> 打勾依据：2026-12-08 真机（PKJ110 / Android 16）逐条执行，结果与截图见
> `test-results/adb/2026-12-08-playlist-search/REPORT.md`。「下载全部」只验证到音质选择面板弹出，
> 未实际触发 88 首批量下载。

## 8. 怎么测

**单元测试**

- `SourceRepositoryTest`：新增五平台歌单搜索 URL 参数、请求方法/签名、响应字段解析、畸形响应不崩、空词返回空成功。
- 覆盖分支：`buildPlaylistSearchRequest` 五平台 + `CUSTOM` 返回 null；`parsePlaylistSearchResponse` 五平台正常/畸形。

**真机步骤**

```bash
./gradlew testDebugUnitTest assembleDebug
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
```

1. 冷启动进入搜索页 → 截图确认分类切换与默认「单曲」。
2. 切「歌单」，搜「周杰伦」→ 五平台各看一次，核对卡片字段。
3. 点一个歌单 → 进详情，核对标题/封面/曲目数，点「播放全部」。
4. 断网搜一次 → 确认错误提示与重试。
5. 空词回车 → 确认不发请求。

**取证**：`logcat` 过滤 `[PLAYLIST_SEARCH]`；截图归档 `test-results/adb/2026-12-08-playlist-search/`。

## 9. 风险与回滚

- **已知风险**：五平台接口均为非官方公开接口，酷我/酷狗/QQ/咪咕依赖特定 UA 或签名，平台侧变更即失效；QQ 匿名可用性依赖 `zzcSign`，若失效需回退。
- **回滚方式**：歌单分类可整块隐藏，只保留歌曲搜索；数据层方法独立，不影响现有歌曲搜索与发现页。

## 10. 解析失败与「无结果」分离（2026-12-10）

**问题**：`parsePlaylistSearchResponse` 原先 `catch (_: Exception) { return emptyList() }`，
把「JSON 结构不认识」「平台返回错误码」「网关回了 HTML」全部折叠成空列表。
界面于是显示「未检索到相关歌单」，用户会以为关键词没命中而反复换词，排障时也拿不到可追溯的线索。

**契约**（`SourceRepositoryTest.malformedPlaylistSearchResponseFailsInsteadOfLookingEmpty` 守护）：

| 响应形态 | 处理 |
| --- | --- |
| 不是合法 JSON（HTML、空串、截断包） | 抛 `IllegalStateException("歌单搜索解析失败（平台）：响应不是合法 JSON")` |
| 缺少约定容器（`result.playlists` / `abslist` / `data.info` / `SearchCgiService` 等） | 抛 `IllegalStateException("…：缺少 xxx")` |
| 平台错误码（酷狗 `status≠1`、QQ `code≠0`、咪咕 `code≠000000`） | 抛 `IllegalStateException("…：code=…")` |
| 结构正确但列表为空 | 返回空列表（UI 显示「未检索到相关歌单」） |

异常由 `searchPlaylistResult` 转成 `Result.failure`，ViewModel 落到 `playlistSearchError`，
搜索页显示「歌单搜索失败」并提供重试入口（既有 UI，无需改动）。

**凭据收敛**：QQ 的 `guid/wid`、咪咕的 `deviceId` / 签名盐 / 渠道号 / UA 原先在「歌曲搜索」与
「歌单搜索」两处各写一份，任一入口漏改就会导致另一入口静默失效。现统一到
`data/repository/UnofficialSearchAuth.kt`，QQ 的 `comm` 参数块也由 `qqComm()` 单点构造。
取值变化（设备指纹被平台封禁时需更换）会让 `playlistSearchRequestsMatchProviders`
与歌曲搜索的对应断言一起失败，从而强制重新真机验收。

**未变的部分**：请求 URL、参数、签名算法、解析字段映射与 UI 全部不变，本次不涉及真机行为变化，
故未重跑五平台真机验收；闸门① `testDebugUnitTest`、闸门② `assembleDebug` 已通过。

