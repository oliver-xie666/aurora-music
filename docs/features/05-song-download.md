# 05 歌曲下载与管理

> **状态**：已实现
> **负责人**：项目作者
> **关联**：`features/04-cross-source-fallback.md`（下载失败也会换源）、ADR-0002（任务队列持久化）
> **最后验证**：2026-12-12，OPPO PKJ110 / Android 16 —— 批量操作引发的 FGS 超时崩溃已修复并合入集成分支（!16，2026-12-12）：队列持久化移出主线程、`startForeground()` 在超时窗口内无条件调用；下方两次 2026-12-11 复测确认无 ANR、无 `ForegroundServiceDidNotStartInTimeException`。更早 2026-12-11 批量操作真机闭环：批量模式勾选圈、全选/全不选（仅当前筛选可见项）、批量下载仅作用于暂停/失败任务、批量删除二次确认后连文件一起删，取证 `test-results/adb/2026-12-11-issues/IL20UI-*.png`，细则见 `features/15-download-batch-actions.md`；2026-12-02，小米 23116PN5BC / Android 16（入队去重、并发、暂停续传、换源重试、落盘 Music/Aurora、通知进度、删除清理、冷启动恢复）。**2026-12-04 未在该轮设备复测**：应用数据被清空后无下载记录可验
> **2026-12-11 补充复测**，OPPO PKJ110 / Android 16（API 36），队列 1134 条（暂停 373 + 失败 684）：点「全部继续」1057 条任务同步恢复，界面 2 s 内可交互、无 ANR、无 `ForegroundServiceDidNotStartInTimeException`；前台服务 `isForeground=true foregroundId=2027`，`createdFromFg=true`，一次批量操作只产生一次 `Background started FGS`；「全部暂停」后服务自行退出、进程存活；队列已异步落盘（`aurora_download_prefs.xml` 09:10 更新）。回归用例 `DownloadRepositoryPersistTest`、`DownloadServicePolicyTest`
> **2026-12-11 二次复测（异步恢复）**，OPPO PKJ110 / Android 16（API 36），队列 1134 条 / prefs 1.24 MB：冷启动 `am start -W` 的 `TotalTime=594 ms`，本进程无 `Choreographer: Skipped frames` 告警；队列 1134 条完整恢复（已完成 103 + 暂停 980 + 失败 51），与升级前一致；恢复后「全部继续」→「全部暂停」整轮正常（服务 `isForeground=true`，暂停后服务自行退出、进程存活、无 FATAL/ANR）；长按删除一条失败任务，列表 1134→1133、磁盘同步减为 1133。回归用例 `DownloadRepositoryRestoreTest`（构造线程不解析、恢复前不落盘、恢复期间入队不丢、`loaded` 翻转时机）
> **补充（2026-12-15，歌单详情已下载标记）**：歌单详情页的歌曲行也接入本地已下载索引：本地已完成且文件可读的曲目在歌名旁显示绿色小勾，小节标题显示「✓ 已下载 K 首」；「下载全部 / 下载选择」按 `<source>:<songId>` 过滤本地已下载曲目，所选都已在本地时 Toast「所选歌曲都已下载，无需重复添加」、不弹音质面板。2026-12-15 真机（PKJ110 / Android 16）验证：周杰伦大赏歌单详情显示「歌曲 100 ✓ 已下载 100 首」，逐行绿勾，点「下载全部」提示无需重复添加。取证 `test-results/adb/2026-12-15-playlist-detail-downloaded-marker/`。
> **补充（2026-12-15，已下载标记与跳过）**：本地有「已完成且文件仍可读」任务的曲目，在收藏曲目行显示绿色小勾、收藏歌单卡片显示绿色角标 +「已下载 K 首」；从「我的」页发起的收藏曲目「下载全部 / 批量下载」与收藏歌单批量准备 / 确认入队会跳过这些曲目，不重复加入下载列表（音质面板显示过滤后的真实曲目数）。判定按 `<source>:<songId>`，不区分音质；文件被外部删除后标记消失并允许重新下载。单测 + 双变体构建通过（mobile / tvcar 各 340 项、0 失败）；2026-12-15 真机（PKJ110 / Android 16）验证：下载《无人知我来时路》后歌名旁出现绿勾，「下载全部」由 154 首变 153 首，选中 2 首时批量按钮显示「下载 1」；收藏歌单卡片显示角标与「已下载 50 首」。取证 `test-results/adb/2026-12-15-downloaded-song-marker/`。
> **补充（2026-12-15，Issue #IL31JE）**：收藏歌单支持长按批量下载，每张歌单落到以歌单名命名的独立文件夹；`DownloadTask` 新增持久化 `folder` 字段，发布器按目录缓存。单测 + 双变体构建通过；2026-12-15 真机（PKJ110 / Android 16）验证：选 2 张歌单（50 + 51 首）以 128K 入队，生成 `五月天｜耳机里单曲循环过的热血青春`（50 首）与 `青春回忆 追忆回不去的青葱岁月`（51 首），根目录当日新增 0 个文件、子目录共 101 个；`|` 清洗为空格，两目录各自保留「五月天 - 倔强.mp3」「五月天 - 温柔.mp3」；`download_tasks` 214 条中 113 条旧任务 `folder=''` 兼容回落，force-stop 重启后完整恢复。取证 `test-results/adb/2026-12-15-issues/`。**本轮未覆盖**：暂停/重试后目录不变、修改全局下载目录对已入队任务的影响。
> **补充（2026-12-16，本地文件被移除后的标记刷新与重新下载）**：用户把已下载文件移走 / 删除后，回前台（`MainActivity.onResume` → `RefreshLocalDownloads`）即强制重查已完成任务的本地文件是否仍可读，绿勾与「已下载 K 首」当场撤掉，不再需要杀进程重启；此前标记只在完成任务签名变化时才重算。同时 `DownloadRepository.enqueue` 遇到同 `<source>:<songId>:<quality>:<folder>` 的旧 `COMPLETED` 任务会先验文件可读性，不可读则视为陈旧记录移除并重新入队，修复「面板算进这首歌、确认后却按已在队列跳过」与单曲下载提示「这些歌曲已在下载列表中」的问题。单测 + 双变体构建通过（mobile / tvcar 各 345 项、0 失败）；2026-12-16 真机（PKJ110 / Android 16）验证：删文件后回前台 49→48、绿勾消失；「下载全部」面板「共 2 首」→ Toast「已加入下载队列：2 首 · Hi-Res」，文件恢复、计数回到 50；单曲删除后「下载」→ Hi-Res Toast 1 首并恢复；多选勾选「缺失 + 已下载」2 首时「下载选择」只列「共 1 首」，确认后 Toast 1 首并恢复。取证 `test-results/adb/2026-12-16-downloaded-file-removal/`。


## 1. 一句话说明

用户可以把在线歌曲下载成本地音频文件，存进系统音乐库，并在下载管理页查看进度、暂停、重试和删除。

## 2. 目标

- 单曲下载与「整张歌单下载」，支持选择音质。
- 队列可暂停 / 继续 / 重试 / 删除；并发数可配置。
- 下载完成的文件出现在系统音乐库（MediaStore），并能直接本地播放。
- 失败可恢复：断点续传、同源重试、换源重下三层韧性。

## 3. 非目标（这次不做）

- 不做后台下载的断网自动续传（失败即失败，需用户手动重试）。
- 不做多文件打包下载 / 压缩。
- 不做歌词、封面的独立文件下载（封面只补写进任务记录，不落盘成 .jpg）。
- 不校验音频完整性（只按 `Content-Length` 判定长度是否达标）。

## 4. 用户可见行为

| 步骤 | 用户操作 | 期望结果 |
| --- | --- | --- |
| 1 | 长按歌曲行 / 点行尾竖点 → 面板 → 选音质 → 「下载」 | 行内出现进度；Toast「已加入下载队列」或「已开始下载」 |
| 2 | 歌单页「下载全部」 | 打开音质选择面板，只列该歌单所有曲目的**交集**档位；二次确认后批量入队 |
| 3 | 下拉通知栏 | 通知显示整体进度与当前曲目；点击直达下载管理页 |
| 4 | 下载管理页 | 概览（全部/下载中/已完成/失败/已暂停）+ 筛选 + 每行速度、进度、大小 |
| 5 | 长按管理页条目 | 菜单：重试 / 更换音质重试 / 查看文件位置 / 删除（删除一律弹确认） |
| 6 | 点击已完成条目 | 本地播放（不取链、不加载歌词） |

失败文案（原文）：「服务器拒绝下载请求（403），可换音质重试」「下载地址已失效，请重试」「连接被服务器中断，可稍后重试」「连接被提前关闭，可稍后重试」「下载超时，请检查网络后重试」「网络不可用」「存储空间不足」「音源未返回可用地址，可稍后重试或改用其它音质」。

## 5. 数据与接口

| 项 | 值 |
| --- | --- |
| 任务状态 | `WAITING`(等待中) / `RUNNING`(下载中) / `PAUSED`(已暂停) / `COMPLETED`(已完成) / `FAILED`(失败) |
| 状态持久化 | `SharedPreferences("aurora_download_prefs")` → `download_tasks`（JSON，含 song 快照 / 音质 / `folder` / uri / 临时路径 / 错误） |
| 进度持久化 | 仅 `下载中↔暂停/失败/完成` 与 `完成→删除` 这类状态变更落盘；纯进度更新不落盘 |
| 并发配置 | prefs `download_concurrency`，范围 1–5，设置页缺省 **1**；运行时兜底值 `DOWNLOAD_CONCURRENCY = 2`（`DownloadRepository` 在设置不可读时用） |
| 目录配置 | prefs `download_folder`，默认 `Music/Aurora` |
| 临时文件 | `<cacheDir>/downloads/<taskId>.part`（不入 MediaStore） |
| 最终文件 | MediaStore `<folder>/<歌手> - <歌名>.<ext>`（写入后删除临时文件）；`<folder>` 缺省 `Music/Aurora`，歌单任务为 `Music/Aurora/<歌单名>` |
| 前台服务 | `DownloadService`，`dataSync` 类型，渠道 `aurora_download`，通知 id `2026` |

**去重规则**：等价判定为 `<source>:<songId>:<quality>:<folder>`，`taskId = "<source>_<songId>_<quality>_<folderHash>_<now>"`。同曲同音质且**同一目录**重复入队会被忽略；同曲不同音质允许并存；同曲同音质但目录不同也允许并存（歌单专属目录与全局目录互不干扰）。「我的」页收藏列表发起的批量下载额外按本地索引跳过 `<source>:<songId>` 已下载且文件可读的曲目（不区分音质，`EnqueueDownload.skipDownloaded = true`）；单曲下载与歌单详情页下载不传该标记，仍按上面的队列规则允许另存其他音质 / 副本。同签名的 `COMPLETED` 任务只有在本地文件仍可读时才占位；文件被移走 / 删除后，该旧记录会被移除并替换为新的 `WAITING` 任务，确保重新下载能真正入队。

## 6. 实现要点

- **续传**：`SongDownloader` 以已下载字节数发 `Range: bytes=<n>-`；服务端返回 `206` 则追加，返回 `200` 则截断重写；`Content-Length` 与实际收字节不一致时抛「下载中断，已收到 x/y 字节」。
- **三层韧性**：
  1. 同源续传重试一次（延时 800ms，仅当错误属于传输层抖动：`reset` / `end of stream` / `timeout` / `HTTP 5xx` / `下载中断`）。
  2. 仍失败且不是本地空间问题 → 换源重下（`resolveFromOtherSource`，排除当前源），**清空 `.part` 并重置进度**（换源后分片不可复用）。
  3. 再失败才落 `FAILED` 并给人话原因（`humanize`，见上表文案）。
- **空间不足不换源**：`ENOSPC` 直接失败，因为换源解决不了磁盘问题。
- **冷启动恢复**：`restoreTasks()` 把持久化里遗留的 `WAITING/RUNNING` 一律改写为 `PAUSED`；`COMPLETED` 但文件已不存在的记录改 `FAILED`，错误文案「文件已不存在，可重新下载」。注意：改写结果**当次不立即 persist**，依赖后续状态变更落盘。
- **改音质重试**：`retryWithQuality(id, quality)` 换档即删旧 `.part`、进度归零；若目标档位已有同曲记录则合并为一条。
- **文件名**：`DownloadNaming.buildFileName` = `歌手 - 歌名.ext`，非法字符 `\/:*?"<>|` 与控制字符替换为空格、压空格、去首尾点、截断 80 字；扩展名优先取直链真实后缀（mp3/flac/m4a/aac/wav/ogg/ape），取不到时无损档 fallback `flac`、其余 `mp3`。
- **目录校验**：`DownloadFolder.normalize` 统一反斜杠、去首尾斜杠、拒绝 `.`/`..` 段与空值。**已知宽松点**：前导 `/` 被裁掉后仍接受 `"/Music/Aurora"`，且不拦截 `"C:/Music"` 这类带盘符写法，界面层需要拦。
- **任务级目录（Issue #IL31JE）**：`DownloadTask.folder` 在入队时由 `enqueue(songs, quality, folder)` 冻结并写进 `download_tasks`；空串表示沿用设置里的全局目录，旧记录没有该字段时回落空串、无需迁移。`DownloadFolder.forPlaylist()` 用 `DownloadNaming.sanitize` 清洗歌单名，在当前根目录下拼一层子目录；根目录非法回退 `Music/Aurora`，标题清洗后无可使用字符时用「未命名歌单」。发布器由单一 `publisher` 改为 `publishers: ConcurrentHashMap<String, AudioFilePublisher>`，`publisherFor(task.folder)` 按目录取用，旧目录缓存保留给队列里的历史任务；`refreshSettings()` 只更新全局目录、不再销毁已有发布器。因此目录在暂停 / 恢复 / 换音质重试 / 冷启动后始终不变。
- **已下载索引（收藏列表标记与跳过共用）**：`domain/download/LocalDownloadIndex.kt` 纯 Kotlin 索引（`songKeys` 按 `<source>:<songId>`、`folderCounts` 按 `DownloadTask.folder`），`of(tasks, available)` 只纳入 `COMPLETED` 且文件可读的任务；`data/download/LocalFileResolver.kt` 抽出 `content://` 打开描述符 / 普通文件存在且非空的判定，与本地播放共用。`PlaybackViewModel` 在 IO 线程按「已完成任务签名变化」增量重算，避免进度 tick 反复扫描大量记录；另暴露 `PlaybackIntent.RefreshLocalDownloads`，由 `MainActivity.onResume` 触发强制重算，覆盖任务表不变但文件被外部移走 / 删除的场景。`DownloadRepository.enqueue` 的去重同样依赖同一类可用性判定：命中同签名 `COMPLETED` 任务且文件不可读时先移除旧记录，再追加新任务。
- **发布**：Android 10+ 走 MediaStore + `IS_PENDING`，写完清 pending 并删除 `.part`；10 以下走 `DIRECTORY_MUSIC` 冲突改名 `(1)`、`(2)`。目录不可用时逐级回退到 `Music/Aurora` → `Music`。文件名去重与最终写入都用任务自己的发布器，避免歌单文件串到全局目录。
- **状态并发安全**：`_tasks` 的所有写入走 `MutableStateFlow.update {}`（CAS 重试）。`value` 的 setter 虽线程安全，但「读 → map → 写」不是：两个 IO 线程读到同一份快照分别写回会丢失更新，表现为任务在下载、界面停在「等待中」，且回退结果会被 persist 落库。仅 `init` 的 `restoreTasks()` 直接赋值（构造期单线程）。回归用例见 `DownloadRepositoryConcurrencyTest`，排障见 `docs/runbooks/download-queue-troubleshoot.md`。
- **并发名额注册**：`startTask` 用 `CoroutineStart.LAZY`，先把 job 放进 `activeJobs` 再 `start()`。若在 `launch` 之后注册，协程体同步跑完时 `finally` 的 `remove` 会扑空，留下占住名额的僵尸条目，队列会永久堵死。
- **删除**：`removeTasks` 先删 `content://` 文件（同时 `MediaStore.delete`），再删文件系统中的 `sourcePath`；失败不影响记录移除。

## 7. 验收条件

- [ ] 同曲同音质重复点「下载」不会产生第二条任务。
- [ ] 下载中杀进程重开，任务变「已暂停」，点继续能从断点接着下（不从头开始）。
- [ ] 传输中断后自动同源续传一次，日志出现「同源续传重试」。
- [ ] 同源两次都失败时自动换源，日志出现「尝试切换音源」，进度从 0 重新开始。
- [ ] 磁盘写满时提示「存储空间不足」，不触发换源。
- [ ] 完成后文件出现在 `Music/Aurora`，文件名形如 `周杰伦 - 兰亭序.mp3`。
- [ ] 删除已完成任务后，系统媒体库与文件系统里都找不到该文件。
- [ ] 冷启动后「下载中」任务全部变「已暂停」，不会自动偷偷续跑。
- [ ] 「下载全部」只列出交集音质档位；某曲不支持该档时不入队。
- [x] 长按收藏歌单批量下载，每张歌单的文件落在 `Music/Aurora/<歌单名>/`，不与其他歌单或普通单曲混在一起（2026-12-15 真机）。
- [ ] 歌单任务暂停 / 杀进程重启 / 重试后仍写入原歌单目录；此后修改全局下载目录不影响已入队任务（仅验证了 force-stop 重启后 `folder` 持久化与任务完整恢复，暂停/重试与改全局目录未覆盖）。
- [x] 同一首歌同音质分属两张歌单目录时，允许各自独立入队；歌单名含 `\/:*?"<>|` 等字符时目录名被清洗（2026-12-15 真机）。
- [x] 本地已下载且文件可读的曲目在收藏列表打绿勾 / 歌单卡片标「已下载 K 首」；收藏批量下载与「下载全部」跳过这些曲目，音质面板与批量按钮显示过滤后的真实数量（2026-12-15 真机）；文件被删后回前台标记立即消失，重新下载会替换旧完成任务并恢复文件（2026-12-16 真机，歌单详情单曲 / 下载全部 / 多选路径）。
- [x] 歌单详情行内绿勾与小节「已下载 K 首」正常显示；「下载全部 / 下载选择」跳过本地已下载曲目，全部已下载时只提示不弹面板（2026-12-15 真机）；外部删除文件后回前台计数与逐行绿勾同步刷新，无需重启（2026-12-16 真机）。

## 8. 怎么测

**单元测试**：`LocalDownloadIndexTest`、`DownloadedSongSkipTest`、`DownloadTaskTest`、`DownloadNamingTest`、`DownloadFolderTest`（含歌单目录拼接 / 非法根目录 / 兜底名）、`DownloadGroupTest`（分组与扁平视图）、`DownloadTaskFolderTest`（folder 落盘恢复、旧任务兼容、跨目录去重）、`DownloadRepositoryFolderPublishTest`（按任务目录选发布器）、`FavoritePlaylistDownloadTest`（回源编排与按组入队）、`DownloadRepositoryTest`、`DownloadRepositoryRemovedFileTest`（文件被移走 / 删除后替换陈旧完成任务、文件仍在时仍去重）、`SongDownloaderTest`（本地 `ServerSocket` 桩服务验证 Range 续传分支）。

```bash
./gradlew testDebugUnitTest
```

**真机步骤**

1. 歌单页长按 → 选 320K → 下载 → 观察行内进度与通知。
2. 下载到 30% 时暂停 → 杀进程 → 重开 → 继续 → 完成后校验文件大小与可播放性。
3. `adb shell run-as cn.toside.music.nativeapp ls cache/downloads` 确认临时文件在完成后被清理。
4. 用飞行模式制造中断，验证「同源续传 → 换源」两层日志。

**取证**：`logcat` 过滤 `DOWNLOAD` / `SongDownloader`；文件核对 `adb shell ls /sdcard/Music/Aurora`。

## 9. 风险与回滚

- 第三方直链会 403 / reset，换源后仍可能失败；这是平台侧限制。
- 并发默认 1（设置缺省）与运行时兜底 2 不一致，容易在排障时误判；改默认值前先统一这两处。
- 回归恢复靠 `.part` 长度与 `Content-Length`，服务端不返回长度时无法判断完成，只能按流结束判定。
- 回滚：关闭下载入口（`ui/screens/download/` 的入口与 `SongActionSheet` 中的下载项），已下载文件与任务记录不受影响。
