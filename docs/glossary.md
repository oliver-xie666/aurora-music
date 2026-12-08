# 术语表

> 状态：已确认（2026-12-04）
> 出现新概念就往这里补一行，并在「代码位置」里指到具体文件，方便按名索骥。

## 内容与平台

| 术语 | 含义 | 代码位置 |
| --- | --- | --- |
| 音源（source / 源） | 一个提供了搜索、歌单、取链能力的实现。本项目里既指**原生平台解析**，也指**JS 音源脚本**，说话时要加以区分 | `data/repository/SourceRepository.kt`、`data/engine/` |
| JS 音源 / 音源脚本 | 用户导入的 Aurora Music 格式 JavaScript 文件，在 QuickJS 中执行，负责**取链**与部分搜索 | `data/engine/QuickJsSourceEngine.kt` |
| 音源包 | 一个 `.js` 文件内可能声明多个 provider（kw/kg/tx/wy/mg），导入后成为一条「已安装音源」记录 | `SourcePackageInfo`、prefs `installed_sources` |
| 激活音源 / 当前音源 | 同一时刻只有一个音源脚本生效，`active_source_id` 指向它 | prefs `active_source_id`、`filesDir/sources/` |
| 平台（platform） | 酷我 kw、酷狗 kg、QQ tx、网易云 wy、咪咕 mg 五个在线平台 | `domain/model/SourceType.kt` |
| 本地（local） | `SourceType.LOCAL_ID` 字符串常量，不是枚举项；用于已下载曲目，跳过取链 | `SourceType.LOCAL_ID` |
| 取链 | 把 `SongItem` 换成可播放的音频 URL（或本地 `content://` URI）的过程 | `SourceRepository.resolveAudioUrl` |
| 换源 | 当前平台取链失败时，用「歌名 + 歌手」去其它平台搜同一首并改用它播放，成功后提示「已换源播放：<平台>」 | `SourceRepository.resolveFromOtherSource` |
| 音质档 | `128K / 320K / FLAC / Hi-Res` 四档，具体可用性由音源声明（`meta.qualityHashes` / `formats`）决定，不是全局常量 | `AudioQuality`、`domain/download/DownloadQualityPolicy` |
| 推荐歌单 | 发现页按平台拉取的在线榜单/歌单卡片，走原生 HTTP 解析，**不依赖** JS 音源 | `SourceRepository.fetchRecommend` |
| 打开歌单 | 从平台链接或 ID 解析出歌单标题、封面、简介与曲目列表 | `SourceRepository.openPlaylist` |

## 播放

| 术语 | 含义 | 代码位置 |
| --- | --- | --- |
| 播放队列 | 当前可前后切换的曲目序列，与「正在播放」分离 | `domain/player/PlaybackQueueManager` |
| 播放模式 | `LIST_LOOP` 列表循环、`SINGLE_LOOP` 单曲循环、`SHUFFLE` 随机（Fisher-Yates） | `domain/player/strategy/` |
| 状态机 | 播放器状态 `IDLE / INITIALIZING / PREPARING / READY / PLAYING / PAUSED / COMPLETED / STOPPED / ERROR` 的合法转移表。**注意：生产路径未接入**，实际状态由 ExoPlayer `Player.Listener` 驱动，状态机目前仅单测覆盖 | `domain/player/AudioPlayerStateMachine` |
| 播放内核 | `androidx.media3` ExoPlayer，见 ADR-0003 | `data/player/NativeAudioPlayer` |
| 前台服务 | 承载播放的 `PlaybackService`（`mediaPlayback` 类型），提供 MediaSession 与通知 | `data/player/PlaybackService` |
| 迷你播放条 | 底部常驻的 `MiniPlayerIsland`，点击展开全屏播放器 | `ui/player/MiniPlayerIsland` |
| 全屏播放器 | `FullPlayerSheet`，含黑胶视图 `VinylHeroView` 与双语歌词区 | `ui/player/` |
| 双语歌词 | 原文 + 译文成对显示；`LyricParser` 解析 LRC，`LyricSyncEngine` 用二分查找对齐时间轴 | `domain/lyric/` |

## 下载

| 术语 | 含义 | 代码位置 |
| --- | --- | --- |
| 下载任务 | 一条 `DownloadTask`，状态 `QUEUED / DOWNLOADING / PAUSED / COMPLETED / FAILED` | `domain/model/DownloadTask.kt` |
| 续传 | 基于 HTTP `Range` 与 `.part` 临时文件，中断后从断点继续 | `data/download/SongDownloader` |
| 发布 | 下载完成后把临时文件写入 MediaStore，使其出现在系统音乐库 | `data/download/AudioFilePublisher` |
| 下载目录 | MediaStore 相对路径，默认 `Music/Aurora`，可配置且必须校验（拒绝绝对路径、`..`） | `domain/download/DownloadFolder` |

## 架构与流程

| 术语 | 含义 |
| --- | --- |
| MVI | `Intent`（用户动作）→ `UiState`（不可变状态）→ `Effect`（一次性事件，如 toast）。Composable 只渲染 state |
| 闸门 | 提交前必须通过的可执行检查：`testDebugUnitTest` + `assembleDebug`，见 AGENTS.md 第 4 节 |
| 真机取证 | 截图 + `logcat` 关键字（`AURORA_LOG`、`AURORA_PLAYER`、`AudioTrack`、`ExoPlayer`）+ `dumpsys media_session` 三件套 |
| ADR | Architecture Decision Record，一次架构决策一篇，见 `docs/adr/` |
