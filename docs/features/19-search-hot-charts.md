# 19 搜索页热门榜单

> **状态**：草案（AI 生成，待真机确认后改为「已确认」）
> **负责人**：项目作者
> **关联**：Issue #IL34ID
> **最后验证**：未验证 —— 本机无 JDK / Android SDK；榜单接口已用本机 cURL / Python 实测返回数据，未真机取证

## 1. 一句话说明

搜索页空关键词时，在「热门搜索推荐」下方新增「热门榜单」卡片，点开即可看该平台的热歌 / 新歌 / 飙升等榜单歌曲并播放。

## 2. 目标

- 「单曲」分类空关键词、空结果时，在热门词下方展示「热门榜单」：三张并排榜单卡（榜单名 + 副标题 + TOP 序号）。
- 当前选中平台决定榜单内容：网易热歌 / 新歌 / 飙升、QQ 热歌 / 新歌 / 飙升、酷狗 TOP500 / 飙升 / 内地、酷我热歌 / 新歌 / 飙升、咪咕热歌 / 新歌 / 飙升（搜索兜底）。
- 点击榜单卡：进入榜单展开态，显示返回按钮、榜单名、平台与副标题，加载并展示榜单歌曲；支持「播放全部」与点击单曲播放 / 长按操作。
- 切换平台 tab、切分类、重新搜索都会关闭榜单展开态。

## 3. 非目标（这次不做）

- 不做榜单排名变化趋势、历史排名、收藏榜单。
- 不新增独立榜单详情页（复用搜索页内展开，避免新增导航路由）。
- 不做「本周搜索热榜」「听歌识曲识别最多榜」这类需要服务端统计的运营榜；本功能只接入平台公开排行榜。
- 自定义音源不提供榜单。

## 4. 用户可见行为

| 步骤 | 用户操作 | 期望结果 |
| --- | --- | --- |
| 1 | 进入搜索页（单曲分类，空关键词） | 热门搜索词下方出现「热门榜单」标题与三张卡片 |
| 2 | 点击某张榜单卡 | 顶部出现返回箭头 + 榜单名 + 平台/副标题，先显示「正在加载…」，成功后展示歌曲列表与「播放全部」 |
| 3 | 点击榜单内歌曲 | 正常播放；长按弹出既有歌曲操作面板 |
| 4 | 点击「播放全部」 | 整张榜单入队并从第一首播放 |
| 5 | 点击返回箭头 | 回到空关键词态，榜单卡片仍在 |
| 6 | 在榜单展开态切换平台 / 分类 / 搜索 | 榜单自动关闭，按新平台或新关键词展示内容 |

**异常与边界**

- 榜单请求失败 / 解析失败：显示「榜单加载失败」+ 具体错误 + 「重试」。
- 榜单为空：显示「该榜单暂时没有歌曲」。
- 咪咕无已核实榜单接口，使用 `search:` 兜底关键词搜索；若搜索失败同样显示重试。
- 自定义音源：不展示榜单（目录为空）。

## 5. 数据与接口

| 平台 | 榜单 ID | 请求 | 字段来源 |
| --- | --- | --- | --- |
| 网易 | 3778678 热歌榜 / 3779629 新歌榜 / 19723756 飙升榜 | 复用 `fetchNeteasePlaylist(id)` 歌单详情接口 | `tracks` |
| QQ | 26 热歌榜 / 27 新歌榜 / 62 飙升榜 | GET `c.y.qq.com/v8/fcg-bin/fcg_v8_toplist_cp.fcg?topid=<id>&format=json&page=detail&song_begin=0&song_num=30&tpl=3&platform=yqq.json` | `songlist[].data`：`songid/songmid/songname/singer/albumname/albummid/interval` |
| 酷狗 | 8888 TOP500 / 6666 飙升榜 / 31308 内地榜 | GET `mobilecdn.kugou.com/api/v3/rank/song?rankid=<id>&page=1&pagesize=30&version=9108` | `data.info[]`：`filename/hash/audio_id/remark/duration/album_sizable_cover/320hash/sqhash` |
| 酷我 | 93 热歌榜 / 17 新歌榜 / 16 飙升榜 | GET `wapi.kuwo.cn/api/www/bang/bang/musicList?bangId=<id>&pn=1&rn=30`（带 Referer / csrf 头） | `data.musicList[]`：`rid/musicrid/name/artist/album/duration/albumpic` |
| 咪咕 | `search:热歌` / `search:新歌` / `search:飙升` | 复用 `searchMusicResult(keyword)` | 同单曲搜索 |

> 2026-12-16 已用本机 Python 实测网易 / QQ / 酷狗 / 酷我榜单接口均返回 200 且有歌曲数据；酷我接口不返回榜名，`93/17/16` 为酷我常用榜 ID，需真机核对展示名与内容是否一致。

**新增数据结构**（`domain/model/HotChart.kt`，纯内存，不落盘）

```kotlin
data class HotChart(val id: String, val title: String, val subtitle: String, val source: SourceType)
object HotChartCatalog { fun forSource(source: SourceType): List<HotChart> }
```

**状态与意图**

- `PlaybackUiState` 新增 `activeHotChart` / `hotChartSongs` / `isLoadingHotChart` / `hotChartError`。
- `PlaybackIntent` 新增 `OpenHotChart(chart)` / `CloseHotChart`。

## 6. 实现要点

- `SourceRepository`：新增 `fetchHotChartResult(chart)`，网易复用歌单详情，QQ / 酷狗 / 酷我分别新增 GET 请求，解析函数 `parseQqChartResponse` / `parseKugouChartResponse` / `parseKuwoChartResponse` 均为 `internal` 以便单测；非法 JSON / 错误码 / 缺容器抛 `IllegalStateException`。
- `PlaybackViewModel`：`openHotChart` 使用独立 `hotChartRequestId` 防竞态；`closeHotChart` 清空展开态并作废在途请求；`performSearch` / `switchSearchCategory` / `SwitchSource` 都会关闭榜单。
- `UniversalSearchScreen`：`songSearchContent` 顶部优先渲染榜单展开态（头 / 加载 / 失败 / 空 / 歌曲列表），复用 `SongSearchRow` 与 `SetQueue`；空关键词时在热门词后插入 `HotChartSection`。
- `HotChartSection.kt`：三张等宽榜单卡 + 展开态头部组件，沿用主题色与 48dp 返回触控区。

## 7. 验收条件

- [ ] 搜索页「单曲」空关键词时，热门搜索词下方展示「热门榜单」与三张平台榜单卡。
- [ ] 点击任一榜单卡可展开并展示榜单歌曲（加载态 → 歌曲列表），返回箭头可关闭。
- [ ] 榜单内歌曲可单曲播放、长按操作、「播放全部」入队。
- [ ] 切换平台 / 分类 / 搜索时榜单展开态自动关闭。
- [ ] 请求失败显示错误与重试；空榜单显示空态；不崩溃。
- [ ] 网易 / QQ / 酷狗 / 酷我 / 咪咕五平台榜单都能返回歌曲（咪咕走搜索兜底）。

## 8. 怎么测

**单元测试**

- `app/src/test/java/cn/toside/music/nativeapp/data/repository/HotChartTest.kt`
- 覆盖：目录五平台各 3 条 / CUSTOM 为空；QQ / 酷狗 / 酷我解析字段映射；非法 JSON、错误码、缺容器抛异常。

**真机步骤**

```bash
./gradlew testDebugUnitTest assembleDebug
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
```

1. 搜索页空关键词 → 截图确认「热门榜单」三张卡。
2. 逐个平台点击「热歌榜」→ 确认加载态、歌曲列表、返回箭头。
3. 点榜单内歌曲 / 播放全部 → 确认播放与队列。
4. 断网点榜单 → 确认「榜单加载失败」与重试按钮。
5. 展开榜单时切换平台 tab → 确认榜单关闭并刷新为新平台卡片。

**取证**：截图归档 `test-results/adb/2026-12-16-search-hot-charts/`。

## 9. 风险与回滚

- **已知风险**：QQ / 酷狗 / 酷我 / 咪咕榜单接口为非官方公开接口，平台改版即失效；酷我榜 ID 与展示名对应关系待真机核对。
- **回滚方式**：移除 `HotChartCatalog` 与搜索页 `HotChartSection` 分支即可，不影响单曲 / 歌单 / 歌手搜索。
