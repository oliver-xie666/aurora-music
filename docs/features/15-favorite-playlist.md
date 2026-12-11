# 15 收藏歌单

> **状态**：已实现
> **负责人**：项目作者
> **关联**：`features/02-discovery-and-playlist.md`（歌单详情与解析）、`features/12-liked-songs-download-all.md`（收藏曲目「下载全部」）
> **最后验证**：2026-12-11，OPPO PKJ110（Android 16 / API 36，1080×2376）真机通过（收藏 / 取消收藏主链路）：收藏前「155 首曲目 · 0 张歌单」；酷我歌单《回忆杀！林忆莲的金曲回响》点红心后 Toast「已收藏歌单《回忆杀！林忆莲的金曲回响》」、红心变实心、歌单内单曲红心仍为空心；「我的」页变为「155 首曲目 · 1 张歌单」，收藏曲目条数未变；点收藏卡可重新打开同一歌单且红心为实心；再点红心 Toast「已取消收藏歌单」，回到「155 首曲目 · 0 张歌单」；force-stop 重启后收藏歌单仍为 1，验证落盘。取证 `test-results/adb/2026-12-11-favorite-playlist/`
> **批量态（长按进入）**：2026-12-11 真机（OPPO PKJ110 / Android 16）通过——长按卡片进入并选中（封面左上角绿色勾选圈 + 卡片描边高亮）、顶部「已选 1 张 / 全不选」、底部只有「取消收藏 1 / 取消」，无下载按钮。取证 `test-results/adb/2026-12-11-library-batch/`。

## 1. 一句话说明

「我的」页多了一个「收藏歌单」分类：在歌单详情页点红心收藏的是这张歌单本身，取消就是把它从收藏歌单里移除，收藏曲目不受任何影响。

## 2. 目标

- 「我的」页把收藏分成「收藏曲目 / 收藏歌单」两个分类，可来回切换。
- 歌单详情页的红心只维护「这张歌单是否在收藏歌单里」。
- 收藏歌单后可离线看到标题 / 封面 / 曲目数，点击回源打开原歌单的最新曲目。
- 修复语义混淆：改造前该按钮实际是把整张歌单的歌批量写进「我喜欢的音乐」。

## 3. 非目标（这次不做）

- 不做歌单重命名、排序、自定义封面；收藏列表按收藏时间倒序（最近在前）。
- 不把歌单曲目快照落盘：歌单内容会变，打开时以平台详情为准。
- 不做收藏歌单的批量下载（歌单要回源拉曲目才能下，收藏页不发网络请求）。
- 批量态只做「取消收藏」，不做歌单重命名 / 排序。
- 不改 `favorite_songs` 既有 key 与 JSON 结构，也不做数据迁移：旧收藏曲目原样保留。

## 4. 用户可见行为

| 步骤 | 用户操作 | 期望结果 |
| --- | --- | --- |
| 1 | 打开「我的」页 | 头像行下方出现「收藏曲目 (N) / 收藏歌单 (M)」两段胶囊，默认停在「收藏曲目」 |
| 2 | 点「收藏歌单」 | 切到歌单网格：两列卡片，封面 + 标题 +「N 首」+ 平台徽标 |
| 3 | 打开任意歌单详情，点红心 | Toast「已收藏歌单《标题》」；红心变实心；收藏曲目的数量与列表**不变** |
| 4 | 回到「我的」→「收藏歌单」 | 该歌单出现在最前面，曲目数为收藏时的数量 |
| 5 | 点卡片 | 回源打开该平台的原歌单（标题/封面/曲目以平台返回为准） |
| 6 | 在详情页再点红心 | Toast「已取消收藏歌单」；红心变空心；「收藏歌单」里消失，「收藏曲目」仍然不变 |
| 7 | 长按任意一张收藏歌单卡片 | 进入批量态并选中该卡：封面左上角出现勾选圈、卡片描边变强调色，分类胶囊保留、下方出现「已选 1 张 / 全选」条，底部浮出「取消收藏 1 / 取消」 |
| 8 | 批量态下点其它卡片 | 切换该卡勾选，不再打开歌单；点「全选 / 全不选」整体切换 |
| 9 | 点「取消收藏 N」 | 一次写盘移除勾选的歌单，Toast「已取消收藏 N 张歌单」，退出批量态；收藏曲目不受影响 |
| 10 | 批量态下按返回键 / 点顶部关闭 | 只退出批量态，仍停在「我的」页 |

**边界**：

- 歌单缺平台 ID（理论上只有异常数据）时不写入收藏，Toast「这张歌单缺少 ID，无法收藏」。
- 收藏歌单为空：显示占位卡说明入口在歌单详情页。
- 离线：收藏列表仍可展示（元信息本地存），点卡片会走既有的打开失败提示。
- 切换分类不重置滚动位置之外的任何状态；分类选择随配置变更保留（`rememberSaveable`）。
- 批量态下分类胶囊常驻，可直接切分类；两个分类各自持有一份勾选状态，切到另一侧不会丢当前侧的勾选，底部动作条只跟随当前分类显示或隐藏。
- 转屏会重建 Activity，勾选不跨配置保留（退出批量态）；分类选择用 `rememberSaveable`，不受影响。
- 长按进入批量与歌单详情页、下载管理的多选手势一致，「批量」文字入口保留，便于发现。

## 5. 数据与接口

| 项 | 值 |
| --- | --- |
| 新增 prefs key | `favorite_playlists`（JSON 数组，与 `favorite_songs` 并列，互不影响） |
| 记录字段 | `id` / `title` / `source` / `coverUrl` / `description` / `playCount` / `songCount` / `savedAtMillis` |
| 唯一键 | `${source.id}:${id}`，跨平台同 ID 视为两张歌单 |
| 打开歌单 | 复用既有 `SourceRepository.openPlaylist(source, linkOrId, seed)`；seed 用收藏时记下的元信息兜底（酷狗详情不返回标题/封面） |
| 数据结构变更 | `OpenedPlaylist` 新增 `id`（默认 `""`），由 `openPlaylist` 统一写入规整后的平台歌单 ID |
| 迁移 | 无。旧版本没有 `favorite_playlists`，读到空数组；新版本写回时也只写这个新 key |

## 6. 实现要点

- `domain/model/FavoritePlaylist.kt`（新增）：收藏记录模型 + 纯函数 `toggle`（已存在则移除，否则插到最前）与 `contains`。纯 Kotlin，可在 JVM 单测里直接跑。
- `data/repository/SettingsRepository.kt`：`favoritePlaylists` StateFlow、`toggleFavoritePlaylist()`、`isFavoritePlaylist()`；JSON 编解码抽成文件级 `encodeFavoritePlaylists` / `decodeFavoritePlaylists`，坏数据逐条跳过而不整体清空；`OpenedPlaylist.toFavoritePlaylist()` 负责映射。
- `ui/mvi/`: `PlaybackIntent.ToggleFavoritePlaylist(playlist)` 取代旧的 `CollectPlaylist(songs)`；`PlaybackUiState.favoritePlaylists` 与 `favoriteSongs` 并列；ViewModel 只转发到 `SettingsRepository`，**不触碰** `toggleFavorite`。
- `ui/screens/playlist/PlaylistDetailScreen.kt`：红心态改由 `favoritePlaylists` 判定（`source + id`），与歌单内单曲的喜欢态彻底解耦。
- `ui/screens/my/MyLibraryScreen.kt`：下载入口上移到分类之前（不随分类消失），下面按 `MyLibraryCategory` 切换两个 `LazyColumn`；歌单网格按两列成对渲染，奇数补空位。
- `ui/screens/my/FavoritePlaylistCard.kt`（新增）：歌单卡片与空态占位，封面复用 `CoverLoader` 的尺寸档位缓存。

## 7. 验收条件

- [x] 「我的」页出现「收藏曲目 (N) / 收藏歌单 (M)」两个分类，点击可切换，计数与实际条目一致。
- [x] 歌单详情页点红心，收藏曲目数量不变，收藏歌单 +1，Toast 为「已收藏歌单《…》」。
- [x] 再点一次红心，收藏歌单 -1 并回到 0，收藏曲目数量仍不变，Toast 为「已取消收藏歌单」。
- [x] 收藏歌单冷启动后仍在（杀进程重进），标题 / 封面 / 曲目数正常展示。
- [x] 点击收藏卡片能打开原歌单详情，标题与曲目数与收藏时一致或更新为平台最新。
- [x] 空收藏歌单时显示占位卡，不显示空白列表。
- [x] 「收藏曲目」分类的「下载全部」、播放、长按菜单、取消收藏与改造前一致（回归）。
- [x] 长按任意歌单卡进入批量态并选中该卡，顶部显示「已选 1 张」、底部只有「取消收藏 1 / 取消」。
- [x] 批量态下分类胶囊保留、可点胶囊切分类；切到另一侧再切回来，原分类勾选仍在，退出批量只清当前分类。
- [x] 批量态下按返回键只退出批量，仍停在「我的」页。

## 8. 怎么测

**单元测试**

- `app/src/test/java/cn/toside/music/nativeapp/domain/model/FavoritePlaylistTest.kt` —— 5 项：key 带平台、新收藏插到最前、再收藏即移除、跨平台同 ID 互不覆盖、移除一个平台不影响另一个。
- `app/src/test/java/cn/toside/music/nativeapp/data/repository/FavoritePlaylistJsonTest.kt` —— 5 项：编码解码往返等值、空列表、损坏 JSON 退化为空、缺 id 的脏数据跳过、未知来源回落 KW 不丢记录。
- `app/src/test/java/cn/toside/music/nativeapp/ui/mvi/PlaybackViewModelTest.kt#favoritingPlaylistSavesPlaylistInsteadOfItsSongs` —— 收藏歌单后 `favoritePlaylists` +1 且 `favoriteSongs` 为空；再收藏即清空，`favoriteSongs` 仍为空（需求第 2/3 条的行为断言）。

**真机步骤**

```bash
./gradlew testDebugUnitTest assembleDebug
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
```

1. 「我的」页确认两个分类与计数 → 切到「收藏歌单」看空态文案。
2. 「我的」页记下收藏曲目数 → 打开任一歌单详情 → 点红心 → 回「我的」核对：曲目数不变、收藏歌单 +1。
3. 点歌单卡片 → 能打开详情且红心为实心 → 再点红心 → 回「我的」确认收藏歌单为空、曲目数仍不变。
4. 杀进程重进 → 收藏歌单仍在 → 回归「收藏曲目」的下载全部 / 播放 / 取消收藏。

**取证**：`adb logcat -d | grep AURORA_LOG`；截图归档 `test-results/adb/2026-12-11-favorite-playlist/`（`my-songs.png` / `my-playlists.png` / `detail-favorited.png` / `my-playlists-after-unfavorite.png`）。

## 9. 风险与回滚

- **语义变更**：历史上点过该按钮的用户，其收藏曲目里已混入整张歌单的歌；本次不做清理，避免误删用户的真实收藏。如需清理应另开分支并提供确认弹窗。
- **回源成本**：点卡片才发一次详情请求，纯浏览不联网；平台改版导致详情失败时走既有 `openPlaylist` 失败提示。
- **prefs 体积**：每条记录约 300 字节，百张歌单仍在数十 KB 量级，与 `favorite_songs` 同属可接受范围。
- **回滚**：删除 `MyLibraryScreen` 的分类切换与 `FavoritePlaylistCard`，把 `PlaylistDetailScreen` 的 `onToggleFavorite` 换回旧的 `CollectPlaylist(songs)` 即可；`favorite_playlists` key 残留不影响旧版本运行。
