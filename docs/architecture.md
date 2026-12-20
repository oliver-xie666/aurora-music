# 架构与边界地图

> 状态：已确认（2026-12-04，基于当前代码实证）
> 读者：接手本项目的开发者与 AI。看完能回答两个问题：这个文件该放哪、这层能不能依赖那层。

## 1. 三层结构

```
app/src/main/java/cn/toside/music/nativeapp/
├── MainActivity.kt / AuroraApplication.kt / CrashReportActivity.kt   # 壳层
├── domain/     纯 Kotlin，零 android.* 依赖，可 JVM 单测
├── data/       唯一 IO 层：网络、prefs、MediaStore、QuickJS、ExoPlayer
└── ui/         Compose + MVI，只消费 state、只发 intent
```

依赖方向**单向**：`ui → data → domain`，`ui → domain` 允许（读模型），`domain` 不允许反向依赖任何层。

```
ui/mvi ──intent──▶ PlaybackViewModel ──▶ PlaybackEngine ──▶ NativeAudioPlayer(ExoPlayer)
   ▲                     │                     │
   └────state/effect─────┘                     └──▶ SourceRepository ──▶ QuickJsSourceEngine
```

## 2. 各层职责与红线

### domain/

| 子包 | 内容 | 红线 |
| --- | --- | --- |
| `model/` | `SongItem`、`DownloadTask`、`PlayerStatus`、`PlayMode`、`SourceType`、`LyricLine` | 不可变数据类；不得出现 `Context` |
| `player/` | `AudioPlayerStateMachine`（合法转移表 + 守卫，**目前只有单测在用，生产未接入**）、`PlaybackQueueManager`（队列调度） | 状态机不得直接调播放器实现，只暴露状态转移；接入生产前先写 ADR |
| `player/strategy/` | 列表循环 / 单曲循环 / Fisher-Yates 随机 | 新增播放模式 = 新增策略实现，不改 `PlaybackQueueManager` 的分支 |
| `lyric/` | `LyricParser`（LRC/双语）、`LyricSyncEngine`（二分查找对齐） | 解析器只吃字符串，不读文件 |
| `download/` | `DownloadFolder`（目录校验）、`DownloadNaming`、`DownloadQualityPolicy` | 纯函数优先；拒绝绝对路径、`..`、空目录 |

**硬红线**：`domain/` 里出现 `import android.` 视为架构违规，CI/评审可直接打回。

### data/

| 子包 | 内容 | 说明 |
| --- | --- | --- |
| `engine/` | `SourceEngine`（接口）、`QuickJsSourceEngine`（QuickJS 宿主） | 音源脚本在这里执行、`lx.request` 在这里桥接到 OkHttp |
| `repository/` | `SourceRepository`、`SettingsRepository`、`DebugLogStore` | 唯一状态源（`StateFlow`）；平台解析与换源逻辑集中在 `SourceRepository` |
| `player/` | `PlaybackEngine`（取链/换源编排）、`NativeAudioPlayer`（ExoPlayer 封装）、`PlaybackService`（前台服务 + MediaSession） | `Peek`：本地曲目 `playUrl != null` 时跳过取链 |
| `download/` | `DownloadRepository`（队列/并发/持久化）、`SongDownloader`（Range 续传）、`AudioFilePublisher`（MediaStore）、`DownloadService` | 并发默认 1，上限 5 |
| `cache/` | `LruMemoryCache` | 封面等小对象缓存 |
| `network/` | `AudioRequestHeaders` | 音频请求头（Referer/UA）集中处理 |

**硬红线**：任何 `SharedPreferences` / `File` / `MediaStore` / `OkHttp` 调用只能出现在 `data/`。`ui/` 里出现 `File(` 即为违规。

### ui/

| 子包 | 内容 |
| --- | --- |
| `mvi/` | `PlaybackIntent` / `PlaybackUiState` / `PlaybackEffect` / `PlaybackViewModel` |
| `navigation/` | `Screen`、`AppNavigation`、`BottomNavBar` |
| `player/` | `FullPlayerSheet`、`MiniPlayerIsland`、`VinylHeroView`、`BilingualLyricView`、`PlayQueueBottomSheet` |
| `screens/<feature>/` | `leaderboard`（发现）、`search`、`playlist`、`my`、`settings`、`download` |
| `theme/` | 主题模式、强调色 |

**硬红线**：Composable 不持有 Repository 引用，只通过 ViewModel 的 state 渲染、通过 `onIntent` 回传。

**所有权红线**：`remember` 的寿命等同 Composition，配置变更即丢弃，且不触发 `onCleared()`。因此 Composable 内禁止用 `remember` 构造 `*ViewModel` / `*Repository` / `*Engine` / `*Player` / `*QueueManager`：跨配置变更的状态用 `viewModel()`；寿命等于进程的对象（`PlaybackEngine`、`DownloadRepository`）及其 `CoroutineScope` 交给 `data/ProcessScope` 或 `PlaybackService`。判定由 `architecture.UiOwnershipGuardTest` 自动执行，详见 [features/09](features/09-playback-state-config-change.md)。

**生命周期事实**：`MainActivity` 声明了 `configChanges="orientation|screenSize|screenLayout|keyboardHidden"`，转屏与分屏**不重建** Activity；会触发重建的配置项是 `density`（显示大小/字体缩放）、`uiMode`（深浅色）、`locale`（语言）。验证配置变更类缺陷必须用后三者。

## 3. 关键数据流

**发现页**（不依赖 JS 音源）
`LeaderboardScreen` → `SourceRepository.fetchRecommend(platform)` → 原生 HTTP 解析 → 歌单卡片。

**歌单详情**
卡片点击 → `SourceRepository.openPlaylist(source, id)` → 平台详情接口（酷我 `pl.svc`、酷狗 `special/song`、QQ、网易云、咪咕）→ `OpenedPlaylist(title/cover/description/songs)`。

**播放（含换源）**
行内播放 / 播放全部 → `PlaybackViewModel` → `PlaybackEngine.play(song)`：
1. 本地曲目（`playUrl != null`）直接用 `content://` URI
2. 否则 `SourceRepository.resolveAudioUrl(song, quality)` 走 JS 音源取链
3. 取链失败 → 换其它平台版本重试（`resolveFromOtherSource`），成功后 toast「已换源播放：<平台>」
4. `NativeAudioPlayer` 用 `DefaultDataSource.Factory(context, OkHttpDataSource.Factory(...))` 起播

**下载**
长按/更多 → `DownloadRepository.enqueue` → `SongDownloader`（OkHttp + Range）→ `.part` 临时文件 → `AudioFilePublisher` 写入 MediaStore（`Music/<downloadFolder>`，默认 `Music/Aurora`）→ 完成态可本地播放。

## 4. 存储位置（改之前先看 ADR-0002）

| 数据 | 位置 | 备注 |
| --- | --- | --- |
| 设置 / 收藏 / 主题 / 音质 / 下载目录 | `SharedPreferences("aurora_settings_prefs")` | key 如 `favorite_songs`、`favorite_playlists`（均为 JSON 数组）、`theme_mode`、`pref_quality`、`download_folder` |
| 下载任务队列 | `SharedPreferences("aurora_download_prefs")` | 冷启动把残留任务转为 `PAUSED` |
| 已导入音源 | `filesDir/sources/<uuid>.js` + prefs `installed_sources` | `active_source_id` 指向当前激活音源 |
| 崩溃现场 | `filesDir/latest_crash.txt` | `:crash` 进程的 `CrashReportActivity` 读取 |
| 已下载音频 | MediaStore `Music/<folder>/` | Android 10+ 免存储权限 |

## 5. 新增代码落位速查

| 你要加的东西 | 放这里 |
| --- | --- |
| 新的播放模式 | `domain/player/strategy/` + `PlayMode` 枚举 + 队列管理器注册 |
| 新的平台解析 | `SourceRepository` 内新增 `fetch<Platform>*` 私有方法 + `SourceType` |
| 新的音源脚本 API（`lx.*`） | `QuickJsSourceEngine` 的绑定处，同步更新 glossary |
| 新的设置项 | `SettingsRepository` + `ui/screens/settings/` |
| 新的前台服务能力 | `data/*/XxxService` + Manifest 声明权限与 `foregroundServiceType` |
| 新的页面 | `ui/screens/<feature>/` + `Screen` 枚举 + `AppNavigation` |

## 6. 评审时的五个必查点

1. `domain/` 有没有混进 `android.*`
2. `ui/` 有没有直接 IO
3. 新增枚举有没有漏改 `when`（`SourceType` 是字符串常量扩展，不要加枚举项）
4. 存储格式变了有没有写 ADR 并处理旧数据
5. 播放/下载相关改动有没有真机验证记录
