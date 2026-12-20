# 18 搜索页歌手分类

> **状态**：草案（AI 生成，待真机确认后改为「已确认」）
> **负责人**：项目作者
> **关联**：Issue #IL33MG、`features/11-playlist-search.md`
> **最后验证**：未验证 —— 本机无 JDK / Android SDK，且未完成真机取证

## 1. 一句话说明

搜索页在「单曲 / 歌单」之外新增「歌手」分类：输入关键词后按热度展示匹配到的歌手，点歌手名即可看他的歌曲。

## 2. 目标

- 搜索页顶部提供「单曲 / 歌单 / 歌手」三分类切换，默认仍是「单曲」。
- 切到「歌手」后输入关键词，展示当前选中平台的歌手列表：头像、歌手名、别名 / 简介、曲目数 / 专辑数、平台徽标。
- 列表按热度排列：有曲目数字段的平台按曲目数降序（平台返回的曲目数是可得的活跃度指标）；酷狗不返回曲目数，保留平台返回顺序。
- 点击任意歌手行：切回「单曲」分类，并把输入框与请求词同步为该歌手名，立即搜索其歌曲。

## 3. 非目标（这次不做）

- 不做歌手详情页、专辑列表、关注歌手。
- 不做跨平台聚合歌手搜索（一次只搜当前选中平台，与歌曲 / 歌单口径一致）。
- 不做独立的热门歌手推荐榜（空关键词时只显示热门搜索词与引导，不额外拉接口）。
- `CUSTOM` 自定义音源不提供歌手搜索。

## 4. 用户可见行为

| 步骤 | 用户操作 | 期望结果 |
| --- | --- | --- |
| 1 | 进入搜索页 | 顶部出现「单曲 / 歌单 / 歌手」三个分类 chip，默认「单曲」 |
| 2 | 切到「歌手」 | 无关键词时显示热门搜索词与「搜索歌手」引导 |
| 3 | 输入「周杰伦」并回车 | 先显示「正在检索歌手...」，成功后展示歌手列表；首项为匹配歌手，其余按热度排序 |
| 4 | 查看歌手行 | 圆形头像（无图用人物图标占位）、歌手名、可选的别名 / 补充说明、`N 首歌曲 · M 张专辑`、平台徽标、「查看歌曲」提示 |
| 5 | 点击某个歌手行 | 分类自动切回「单曲」，输入框填充歌手名，立即搜出该歌手的歌曲 |
| 6 | 在「歌手」分类下切换平台 tab | 按新平台重发当前关键词的歌手搜索 |
| 7 | 清空关键词 | 清空三个分类的结果，回到引导态，不发请求 |

**异常与边界**

- 请求失败（非 2xx）或响应不是合法 JSON / 缺结构 / 平台错误码：显示「歌手搜索失败」+ 错误信息 + 「重试」，不伪装成无结果。
- 结构正确但列表为空：显示「未检索到相关歌手」，提示切换平台或换关键词。
- 空关键词：不发请求，直接回到引导态。
- `CUSTOM` 音源：返回失败结果「暂不支持 自定义 歌手搜索」，不崩溃。

## 5. 数据与接口

**五平台歌手搜索接口（2026-12-16 本机用 cURL / Python 实测返回 200 且有数据）**

| 平台 | 请求 | 关键参数 | ID | 名称 | 头像 | 曲目数 / 专辑数 |
| --- | --- | --- | --- | --- | --- | --- |
| 网易 | GET `music.163.com/api/search/get/web` | `type=100` `s` `limit=30` `offset=0` `total=true` | `id` | `name` | `picUrl` | `musicSize` / `albumSize` |
| 酷我 | GET `search.kuwo.cn/r.s` | `ft=artist` `all` `pn=0` `rn=30` `rformat=json` `encoding=utf8` | `ARTISTID` | `ARTIST` | `BASEPICPATH + PICPATH` | `SONGNUM` / `ALBUMNUM` |
| 酷狗 | GET `mobilecdn.kugou.com/api/v3/search/singer` | `keyword` `page=1` `pagesize=30` `showtype=1` | `singerid` | `singername` | 无 | 无（返回 10 条，平台忽略分页） |
| QQ | POST `u.y.qq.com/cgi-bin/musics.fcg?sign=` | `search_type=1` `num_per_page=30` `page_num=1` | `singerID` | `singerName` | `singerPic` | `songNum` / `albumNum` |
| 咪咕 | GET `jadeite.migu.cn/music_search/v3/search/searchAll` | `searchSwitch={"singer":1}` + 签名头 | `id` | `name` | `singerPicUrl` 中 `imgSizeType=01` | `songCount` / `albumCount` |

**新增数据结构**（`data/repository/SourceRepository.kt`，不落盘，无需迁移）

```kotlin
data class ArtistItem(
    val id: String,
    val name: String,
    val picUrl: String,
    val songCount: Int,
    val albumCount: Int,
    val source: SourceType,
    val alias: String = ""
)
```

**状态与意图**

- `SearchCategory` 新增 `ARTIST("歌手")`。
- `PlaybackUiState` 新增 `artistSearchResults` / `isSearchingArtists` / `artistSearchError`。
- `PlaybackIntent` 新增 `PerformArtistSearch(query)`、`SearchArtistSongs(artistName)`。

## 6. 实现要点

- `SourceRepository`：新增 `searchArtistResult`、`buildArtistSearchUrl`、`buildArtistSearchRequest`、`parseArtistSearchResponse`；QQ 复用 `UnofficialSearchAuth.qqComm()` + `AuroraCrypto.zzcSign`，咪咕复用 `UnofficialSearchAuth` 固定盐与 `md5Hex` 签名，错误语义与单曲 / 歌单搜索一致（非法 JSON / 缺容器 / 错误码抛 `IllegalStateException`）。
- 排序：解析完成后按 `songCount` 降序稳定排序；酷狗全为 0，保持平台原顺序。平台返回顺序本身含相关度，因此不再做额外重排。
- `PlaybackViewModel`：`performArtistSearch` 使用独立 `artistSearchRequestId` 做竞态保护；`switchSearchCategory` 三分类分派；`searchArtistSongs` 把分类切回 `SONG` 后复用 `performSearch`。
- `UniversalSearchScreen`：新增 `artistSearchContent` 分支（引导 / 加载 / 错误 / 空态 / 列表），点击歌手行同步本地输入框 `query` 并派发 `SearchArtistSongs`。
- `ArtistSearchRow.kt`：圆形头像走 `CoverLoader`（与歌单卡片一致，带缓存与降采样），无图回退 `AppIcons.Person`。

## 7. 验收条件

- [ ] 搜索页顶部出现「单曲 / 歌单 / 歌手」三个分类，默认「单曲」，原有单曲 / 歌单搜索行为不变。
- [ ] 切到「歌手」并搜索「周杰伦」，展示歌手列表，含头像占位 / 歌手名 / 曲目数等字段。
- [ ] 歌手结果按曲目数（热度）降序展示；酷狗结果保持平台顺序。
- [ ] 点击任一歌手行：分类自动切回「单曲」，输入框变为歌手名，并展示该歌手的歌曲。
- [ ] 五个平台各搜一次歌手均能返回结果或明确错误；切换平台 tab 会按新平台重发。
- [ ] 空关键词不发请求；无结果、请求失败、畸形响应均不崩溃并显示对应提示。

## 8. 怎么测

**单元测试**

- `app/src/test/java/cn/toside/music/nativeapp/data/repository/ArtistSearchTest.kt`
- 覆盖：五平台 URL 参数、QQ / 咪咕请求方法与签名头、五平台字段解析、按曲目数降序、畸形响应抛异常、空列表、空关键词返回成功空列表。

**真机步骤**

```bash
./gradlew testDebugUnitTest assembleDebug
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
```

1. 进入搜索页 → 截图确认三个分类 chip，默认「单曲」。
2. 切「歌手」，搜索「周杰伦」→ 五平台各看一次，核对列表顺序与字段。
3. 点第一位歌手 → 确认分类回到「单曲」、输入框为歌手名、结果为其歌曲。
4. 断网搜一次 → 确认「歌手搜索失败」与「重试」。
5. 空词回车 → 确认回到引导态，不出现加载态。

**取证**：截图归档 `test-results/adb/2026-12-16-artist-search/`。

## 9. 风险与回滚

- **已知风险**：五平台歌手接口均为非官方公开接口，酷狗不返回头像与曲目数；平台改版 / 风控会表现为错误提示或空列表。
- **回滚方式**：移除 `SearchCategory.ARTIST` 与对应 UI 分支即可，数据层方法独立，不影响单曲 / 歌单搜索。
