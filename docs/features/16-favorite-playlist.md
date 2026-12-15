# 16 收藏歌单

> **状态**：已实现
> **负责人**：项目作者
> **关联**：`features/02-discovery-and-playlist.md`（歌单详情与解析）、`features/12-liked-songs-download-all.md`（收藏曲目「下载全部」）
> **最后验证**：2026-12-11，OPPO PKJ110（Android 16 / API 36，1080×2376）真机通过（收藏 / 取消收藏主链路）：收藏前「155 首曲目 · 0 张歌单」；酷我歌单《回忆杀！林忆莲的金曲回响》点红心后 Toast「已收藏歌单《回忆杀！林忆莲的金曲回响》」、红心变实心、歌单内单曲红心仍为空心；「我的」页变为「155 首曲目 · 1 张歌单」，收藏曲目条数未变；点收藏卡可重新打开同一歌单且红心为实心；再点红心 Toast「已取消收藏歌单」，回到「155 首曲目 · 0 张歌单」；force-stop 重启后收藏歌单仍为 1，验证落盘。取证 `test-results/adb/2026-12-11-favorite-playlist/`
> **批量态（长按进入）**：2026-12-11 真机（OPPO PKJ110 / Android 16）通过——长按卡片进入并选中（封面左上角绿色勾选圈 + 卡片描边高亮）、顶部「已选 1 张 / 全不选」、底部只有「取消收藏 1 / 取消」，无下载按钮。取证 `test-results/adb/2026-12-11-library-batch/`。**该记录对应下载按钮加入前的版本。**
> **补充（2026-12-15，Issue #IL31JE）**：批量动作条在「取消收藏」旁增加「下载 N」；确认音质后回源拉取每张歌单曲目并各建独立文件夹。单测 + 双变体构建通过；2026-12-15 真机（PKJ110 / Android 16）验证：批量态「下载 2」位于「取消收藏 2」左侧，音质面板「下载 2 张歌单 / 共 101 首」，两张歌单各自落到 `<根目录>/<歌单名>/`（50 + 51 首），根目录当日新增 0 个文件。取证 `test-results/adb/2026-12-15-issues/04-longpress-selection.png`、`06-after-tap-download.png`。**本轮未覆盖**：未解锁下载时按钮置灰、解析中态与单张歌单失败隔离、暂停/重试后目录不变、改全局下载目录的影响。
> **补充（2026-12-15，批量准备提速）**：选十几二十张歌单时，原实现逐张串行回源，且只在动作条上写「解析中…」（点按钮后动作条已退出，等于全程无提示），用户会误以为卡死。现改为最多 4 路并发 + 模态进度卡（已完成 X/N 张、进度条、取消、返回键）+ 请求淘汰，并在 `[DOWNLOAD]` 日志打准备耗时。2026-12-15 真机（PKJ110 / Android 16）验证：全选 22 张，进度卡即时出现并逐张推进，`22/22 张，耗时 3435ms` 后弹出音质面板「共 2011 首」；点「取消」后等 20s 无晚到面板、无「准备完成」日志。取证 `test-results/adb/2026-12-15-favorite-playlist-batch-progress/`。
> **补充（2026-12-15，已下载标记）**：本地已完成且文件仍可读的曲目，在收藏曲目行歌名旁显示绿色小勾，收藏歌单卡片封面右上角显示绿色角标、底部标「已下载 K 首」；收藏曲目批量下载与「下载全部」会过滤掉这些曲目，音质面板与批量按钮显示过滤后的真实数量（如 154 首中 1 首已下载 → 面板「共 153 首」、选中 2 首 → 按钮「下载 1」），歌单批量准备与确认入队同样跳过。2026-12-15 真机（PKJ110 / Android 16）验证见 `test-results/adb/2026-12-15-downloaded-song-marker/REPORT.md`。
> **补充（2026-12-16，文件被移除后的标记刷新与重新下载）**：回前台时强制重算已下载索引（`RefreshLocalDownloads`），文件被移走 / 删除后绿勾与计数立即刷新；重新入队时仓库会替换同一去重签名下的陈旧 `COMPLETED` 记录并真正重新下载，不再出现「面板计入却未入队」或「提示已在下载列表中」。2026-12-16 真机（PKJ110 / Android 16）验证：歌单详情删文件回前台 49→48、绿勾消失；「下载全部」面板「共 2 首」→ Toast 2 首；单曲「下载」→ Toast 1 首；多选勾选缺失 + 已下载 2 首时「下载选择」只列「共 1 首」，确认后 Toast 1 首，三条路径文件均恢复且计数回到 50。取证 `test-results/adb/2026-12-16-downloaded-file-removal/`。

## 1. 一句话说明

「我的」页多了一个「收藏歌单」分类：在歌单详情页点红心收藏的是这张歌单本身，取消就是把它从收藏歌单里移除，收藏曲目不受任何影响。

## 2. 目标

- 「我的」页把收藏分成「收藏曲目 / 收藏歌单」两个分类，可来回切换。
- 歌单详情页的红心只维护「这张歌单是否在收藏歌单里」。
- 收藏歌单后可离线看到标题 / 封面 / 曲目数，点击回源打开原歌单的最新曲目。
- 修复语义混淆：改造前该按钮实际是把整张歌单的歌批量写进「我喜欢的音乐」。

## 3. 非目标（这次不做）

- 不做歌单重命名、排序、自定义封面；收藏列表按收藏时间倒序（最近在前）。
- 不把歌单曲目快照落盘：歌单内容会变，打开时以平台详情为准；批量下载也只在确认时回源拉最新曲目。
- 批量态只做「下载」与「取消收藏」，不做歌单重命名 / 排序，也不做跨歌单合并下载（每张歌单各自成组、各自目录）。
- 下载解析与既有下载队列的能力边界不变：不做后台断网自动续传、不做打包压缩（见 `features/05-song-download.md`）。
- 不改 `favorite_songs` 既有 key 与 JSON 结构，也不做数据迁移：旧收藏曲目原样保留。

## 4. 用户可见行为

| 步骤 | 用户操作 | 期望结果 |
| --- | --- | --- |
| 1 | 打开「我的」页 | 头像行下方出现「收藏曲目 (N) / 收藏歌单 (M)」两段胶囊，默认停在「收藏曲目」 |
| 2 | 点「收藏歌单」 | 切到歌单网格：两列卡片，封面 + 标题 +「N 首」+ 平台徽标；该歌单目录下已有本地可读文件时，封面右上角显示绿色小勾、底部显示绿色「已下载 K 首」 |
| 3 | 打开任意歌单详情，点红心 | Toast「已收藏歌单《标题》」；红心变实心；收藏曲目的数量与列表**不变** |
| 4 | 回到「我的」→「收藏歌单」 | 该歌单出现在最前面，曲目数为收藏时的数量 |
| 5 | 点卡片 | 回源打开该平台的原歌单（标题/封面/曲目以平台返回为准） |
| 6 | 在详情页再点红心 | Toast「已取消收藏歌单」；红心变空心；「收藏歌单」里消失，「收藏曲目」仍然不变 |
| 7 | 长按任意一张收藏歌单卡片 | 进入批量态并选中该卡：封面左上角出现勾选圈、卡片描边变强调色，分类胶囊保留、下方出现「已选 1 张 / 全选」条，底部浮出「下载 1 / 取消收藏 1 / 取消」 |
| 8 | 批量态下点其它卡片 | 切换该卡勾选，不再打开歌单；点「全选 / 全不选」整体切换 |
| 9 | 点「下载 N」 | 退出批量态并立刻弹出「正在准备歌单下载」进度卡（已完成 X / N 张 + 进度条 + 取消），并发回源解析这 N 张歌单；全部完成后进度卡消失、弹出音质面板（标题「下载 N 张歌单」） |
| 10 | 音质面板选档确认 | 每张歌单的曲目各自入队、各落到 `下载根目录/<歌单名>/`；Toast「已加入下载队列：X 首 · N 张歌单 · <音质>」，本地已下载且文件可读的曲目、已在队列中的曲目都被跳过 |
| 11 | 点「取消收藏 N」 | 一次写盘移除勾选的歌单，Toast「已取消收藏 N 张歌单」，退出批量态；收藏曲目不受影响 |
| 12 | 批量态下按返回键 / 点顶部关闭 | 只退出批量态，仍停在「我的」页 |

**边界**：

- 歌单缺平台 ID（理论上只有异常数据）时不写入收藏，Toast「这张歌单缺少 ID，无法收藏」。
- 收藏歌单为空：显示占位卡说明入口在歌单详情页。
- 离线：收藏列表仍可展示（元信息本地存），点卡片会走既有的打开失败提示。
- 切换分类不重置滚动位置之外的任何状态；分类选择随配置变更保留（`rememberSaveable`）。
- 批量态下分类胶囊常驻，可直接切分类；两个分类各自持有一份勾选状态，切到另一侧不会丢当前侧的勾选，底部动作条只跟随当前分类显示或隐藏。
- 转屏会重建 Activity，勾选不跨配置保留（退出批量态）；分类选择用 `rememberSaveable`，不受影响。
- 长按进入批量与歌单详情页、下载管理的多选手势一致，「批量」文字入口保留，便于发现。
- 下载功能未解锁、未选中歌单或正在解析时，「下载」按钮不可用；解锁口令逻辑与「收藏曲目」的「下载全部」共用。
- 某张歌单回源失败或没有可用曲目只记日志 / Toast，不影响同批其它歌单；部分失败时 Toast「已完成 M/N 张歌单，K 张解析失败」，全部失败时提示「歌单下载准备失败：<首个原因>」且不弹音质面板。
- 准备阶段最多 4 路请求同时在途（避免平台限流），结果按选择顺序汇总；进度卡支持「取消」与返回键，取消后在途请求一并撤销，不会再弹音质面板。
- 下载目录在确认音质时按歌单名冻结并写进任务记录；此后修改全局下载目录、暂停、重试、重启都不会改变既定目录（见 `features/05-song-download.md`）。
- 已下载标记与跳过共用同一份索引：只认「状态为已完成且文件仍可读（`content://` 能打开 / 普通文件非空）」的任务，文件被用户在文件管理器删掉后回前台即撤掉标记，重新下载会替换旧完成任务；判定按 `<source>:<songId>`，不区分音质，单曲下载与歌单详情页下载仍可另存其他音质 / 副本。歌单卡片的「已下载 K 首」按 `<下载根目录>/<歌单名>` 目录统计已完成且可读的任务数。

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
- `domain/download/DownloadGroup.kt`（新增）：纯 Kotlin 分组模型。`forPlaylist()` 用 `DownloadFolder.forPlaylist()` 生成目录，空曲目返回 null；`PlaylistDownloadBatch.songs` 提供音质面板用的扁平视图，`groups` 保留各自的 `folder`。
- `ui/mvi/PlaybackViewModel.kt#prepareFavoritePlaylistDownload()`：以 `settingsRepository.settings.value.downloadFolder` 为根目录，用收藏记录构造 `PlaylistRecommendation` 作 seed，在 `coroutineScope` 里并发调 `sourceRepository.openPlaylist()`，用 `Semaphore(PLAYLIST_PREPARE_CONCURRENCY = 4)` 限流，`awaitAll()` 按选择顺序汇总结果；每完成一张更新 `PlaylistDownloadProgress(done, total)`，`playlistDownloadRequestId` + `playlistDownloadJob` 做请求淘汰与取消，避免连点或晚到结果覆盖新结果。成功后把 `PlaylistDownloadBatch` 写入 `PlaybackUiState.pendingPlaylistDownload`，`finally` 收掉进度状态。
- `ui/mvi/PlaybackViewModel.kt#enqueueFavoritePlaylistDownload()`：按组调 `downloadRepository.enqueue(group.songs, quality, folder = group.folder)`，保证每组只写自己的目录。
- `ui/screens/my/MyLibraryScreen.kt`：歌单批量动作条在「取消收藏」前插入「下载 N」；`playlistDownloadProgress` 渲染模态进度卡（张数 / 进度条 / 取消 + BackHandler），`pendingPlaylistDownload` 复用 `DownloadAllSheet` 做音质确认，`onConfirm` 转发 `EnqueueFavoritePlaylistDownload`；收藏曲目行按 `localDownloadIndex.isDownloaded(song)` 在歌名旁渲染绿色小勾，歌单卡片传 `downloadedCount = countForFolder(DownloadFolder.forPlaylist(downloadFolder, title))`；「下载全部」与批量「下载 N」先 `withoutDownloaded()` 再开面板，动作条计数字段与确认入队均用过滤后的集合。
- `domain/download/LocalDownloadIndex.kt`（新增）：纯 Kotlin 索引，`songKeys`（`<source>:<id>`）与 `folderCounts`；`of(tasks, available)` 只收集 `COMPLETED` 且 `available` 为真的任务，`withoutDownloaded()` 保持选择顺序。
- `data/download/LocalFileResolver.kt`（新增）：从 ViewModel 抽出可读性判定（`content://` 打开描述符 / 普通文件存在且非空），与本地播放共用；`PlaybackViewModel` 在 IO 线程按「已完成任务签名」增量重算索引并写入 `PlaybackUiState.localDownloadIndex`，避免进度 tick 反复扫文件。
- `ui/mvi/PlaybackIntent.kt`：`EnqueueDownload` 新增 `skipDownloaded: Boolean = false`，仅「我的」页收藏批量下载传 `true`；`prepareFavoritePlaylistDownload()` 与 `enqueueFavoritePlaylistDownload()` 按索引过滤并提示跳过数量。

## 7. 验收条件

- [x] 「我的」页出现「收藏曲目 (N) / 收藏歌单 (M)」两个分类，点击可切换，计数与实际条目一致。
- [x] 歌单详情页点红心，收藏曲目数量不变，收藏歌单 +1，Toast 为「已收藏歌单《…》」。
- [x] 再点一次红心，收藏歌单 -1 并回到 0，收藏曲目数量仍不变，Toast 为「已取消收藏歌单」。
- [x] 收藏歌单冷启动后仍在（杀进程重进），标题 / 封面 / 曲目数正常展示。
- [x] 点击收藏卡片能打开原歌单详情，标题与曲目数与收藏时一致或更新为平台最新。
- [x] 空收藏歌单时显示占位卡，不显示空白列表。
- [x] 「收藏曲目」分类的「下载全部」、播放、长按菜单、取消收藏与改造前一致（回归）。
- [x] 长按任意歌单卡进入批量态并选中该卡，顶部显示「已选 1 张」、底部只有「取消收藏 1 / 取消」（下载按钮加入前的 2026-12-11 版本）。
- [x] 批量态下分类胶囊保留、可点胶囊切分类；切到另一侧再切回来，原分类勾选仍在，退出批量只清当前分类。
- [x] 批量态下按返回键只退出批量，仍停在「我的」页。
- [x] 收藏歌单批量态底部同时出现「下载 N」与「取消收藏 N」，下载按钮在「取消收藏」之前（2026-12-15 真机）；未解锁下载时置灰未覆盖。
- [x] 勾选 2 张歌单点「下载 2」，音质面板标题为「下载 2 张歌单」且曲目数为两张之和；确认后两张歌单各自生成 `<根目录>/<歌单名>/` 文件夹，文件不混放（2026-12-15 真机）。
- [x] 解析期间显示进度卡（已完成 X / N 张 + 进度条），完成后自动消失并弹音质面板；多张歌单并发回源、结果按选择顺序（单测 4 项；2026-12-15 真机 22 张耗时 3435ms）。
- [x] 进度卡点「取消」后，在途请求撤销、不再弹音质面板（单测 `cancelPreparationDropsLateResultsAndPanel`；2026-12-15 真机等待 20s 无晚到面板）。
- [x] 本地已完成且文件可读时，收藏曲目行显示绿色小勾、歌单卡片显示绿色角标与「已下载 K 首」；收藏曲目「下载全部」与批量动作条按过滤后的真实曲目数展示（真机：154 首中 1 首已下载，面板「共 153 首」，选中 2 首按钮「下载 1」）。
- [x] 收藏歌单准备与确认入队跳过本地已下载曲目、文件被删后回前台标记立即消失并可重新下载（`LocalDownloadIndexTest` 6 项 + `DownloadedSongSkipTest` 7 项 + `DownloadRepositoryRemovedFileTest` 3 项；2026-12-16 真机验证歌单详情单曲 / 下载全部 / 多选路径，收藏歌单批量跳过 Toast 真机未覆盖）。
- [x] 从收藏歌单点进歌单详情后，已下载曲目逐行显示绿色小勾、小节显示「已下载 K 首」，点「下载全部」不重复入队（2026-12-15 真机，取证 `test-results/adb/2026-12-15-playlist-detail-downloaded-marker/`）。
- [ ] 单张歌单解析失败时其余歌单仍可下载；全部失败时不弹音质面板并给出原因（部分失败已由单测覆盖，真机未覆盖）。
- [ ] 歌单任务暂停 / 重启 / 重试后仍落在原歌单目录；改全局下载目录不影响已入队任务（仅验证 force-stop 重启后 `folder` 持久化，暂停/重试与改全局目录未覆盖）。

## 8. 怎么测

**单元测试**

- `app/src/test/java/cn/toside/music/nativeapp/domain/model/FavoritePlaylistTest.kt` —— 5 项：key 带平台、新收藏插到最前、再收藏即移除、跨平台同 ID 互不覆盖、移除一个平台不影响另一个。
- `app/src/test/java/cn/toside/music/nativeapp/data/repository/FavoritePlaylistJsonTest.kt` —— 5 项：编码解码往返等值、空列表、损坏 JSON 退化为空、缺 id 的脏数据跳过、未知来源回落 KW 不丢记录。
- `app/src/test/java/cn/toside/music/nativeapp/ui/mvi/PlaybackViewModelTest.kt#favoritingPlaylistSavesPlaylistInsteadOfItsSongs` —— 收藏歌单后 `favoritePlaylists` +1 且 `favoriteSongs` 为空；再收藏即清空，`favoriteSongs` 仍为空（需求第 2/3 条的行为断言）。
- `app/src/test/java/cn/toside/music/nativeapp/ui/mvi/FavoritePlaylistDownloadTest.kt`（Issue #IL31JE）—— 3 项：准备批次时每张歌单按标题生成独立 folder、确认音质后按组带 folder 入队、下载未解锁时不准备批次。
- `app/src/test/java/cn/toside/music/nativeapp/domain/download/DownloadGroupTest.kt` —— 4 项：目录拼接、空标题兜底名、空歌单不产生分组、批次扁平视图保留分组目录。
- `app/src/test/java/cn/toside/music/nativeapp/ui/mvi/FavoritePlaylistDownloadProgressTest.kt` —— 4 项：多张歌单并发解析（在途峰值 > 1 且 ≤ 4、总耗时短于串行、结果保序）、准备中逐张上报进度且结束清空、取消后丢弃晚到结果与音质面板、部分失败仍按选择顺序成组。
- `app/src/test/java/cn/toside/music/nativeapp/domain/download/LocalDownloadIndexTest.kt` —— 6 项：只索引已完成且可用的任务、按显式目录统计、同曲多目录各计一次、过滤保持选择顺序、文件不可用时不拦重新下载、按歌曲列表统计已下载数量。
- `app/src/test/java/cn/toside/music/nativeapp/ui/mvi/DownloadedSongSkipTest.kt` —— 7 项：界面暴露已下载标记、批量入队跳过已下载、无 flag 时保留另存音质/副本、文件被删后可重新下载、回前台刷新撤掉外部删除的标记并允许重新入队、歌单准备跳过、歌单确认按最新索引再过滤。
- `app/src/test/java/cn/toside/music/nativeapp/data/download/DownloadRepositoryRemovedFileTest.kt` —— 3 项：文件被删后入队替换旧 `COMPLETED` 任务（全局目录 / 歌单目录），文件仍在时仍按签名去重跳过。

**真机步骤**

```bash
./gradlew testDebugUnitTest assembleDebug
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
```

1. 「我的」页确认两个分类与计数 → 切到「收藏歌单」看空态文案。
2. 「我的」页记下收藏曲目数 → 打开任一歌单详情 → 点红心 → 回「我的」核对：曲目数不变、收藏歌单 +1。
3. 点歌单卡片 → 能打开详情且红心为实心 → 再点红心 → 回「我的」确认收藏歌单为空、曲目数仍不变。
4. 杀进程重进 → 收藏歌单仍在 → 回归「收藏曲目」的下载全部 / 播放 / 取消收藏。
5. **（#IL31JE，2026-12-15 PKJ110 / Android 16 已验证）** 收藏 2 张歌单 → 长按进入批量态 → 全选 → 点「下载 2」→ 选音质确认 → 下载完成后 `adb shell ls /sdcard/Music/Aurora/<歌单名>` 核对每张歌单的文件只在自己目录内；暂停一条再继续、杀进程重启后复核目录不变。取证 `test-results/adb/2026-12-15-issues/`。

**取证**：`adb logcat -d | grep AURORA_LOG`；截图归档 `test-results/adb/2026-12-11-favorite-playlist/`（`my-songs.png` / `my-playlists.png` / `detail-favorited.png` / `my-playlists-after-unfavorite.png`）；已下载标记真机取证 `test-results/adb/2026-12-15-downloaded-song-marker/`；文件移除后重新下载与刷新标记取证 `test-results/adb/2026-12-16-downloaded-file-removal/`。

## 9. 风险与回滚

- **语义变更**：历史上点过该按钮的用户，其收藏曲目里已混入整张歌单的歌；本次不做清理，避免误删用户的真实收藏。如需清理应另开分支并提供确认弹窗。
- **回源成本**：点卡片才发一次详情请求，纯浏览不联网；平台改版导致详情失败时走既有 `openPlaylist` 失败提示。
- **prefs 体积**：每条记录约 300 字节，百张歌单仍在数十 KB 量级，与 `favorite_songs` 同属可接受范围。
- **回源成本上升**：批量下载会为每张选中歌单发一次详情请求（纯浏览仍不联网）。早期实现逐张串行，二十张歌单的等待时间随张数线性叠加且全程无提示，用户会误以为卡死；现改为最多 4 路并发 + 实时进度卡 + 可取消，已做单张失败隔离与请求淘汰。大批量（数十张）耗时仍取决于上游响应（OkHttp connect/read 超时各 15s），但等待过程可见、可随时放弃。
- **目录名冲突**：两张歌单同名或清洗后同名会落到同一文件夹，与"不与其他歌混在一起"的诉求有边界冲突；当前按歌单名建目录，未追加平台 / ID 后缀。若真机发现重名频繁，需在 `DownloadFolder.forPlaylist` 里补唯一化。
- **回滚**：删除 `MyLibraryScreen` 的分类切换与 `FavoritePlaylistCard`，把 `PlaylistDetailScreen` 的 `onToggleFavorite` 换回旧的 `CollectPlaylist(songs)` 即可；`favorite_playlists` key 残留不影响旧版本运行。撤销本次下载能力只需移除批量动作条的「下载 N」与 `pendingPlaylistDownload` 面板分支，`DownloadTask.folder` 缺省空串使旧行为自动恢复。
