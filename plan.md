# 🎵 极光音乐 (Aurora Music) Android Native V1 计划与状态校准

> 本文包含历史实施记录，打勾与旧测试数字不代表当前代码已通过验证。当前 v1 状态以源码审查、最近一次测试/构建和真机验证为准；尚未完成 QuickJS 真机端到端、后台播放等验证的能力不得宣称完成。

> **前置规范依据**：本计划严格基于 V1 版 UI 视觉规范与双端工程架构规格书 [LX_MUSIC_MOBILE_UI_SPEC.md](file:///C:/Users/dianwen.xie/Desktop/lx-music-native-app/LX_MUSIC_MOBILE_UI_SPEC.md) 及交互原型 [ui_design_preview.html](file:///C:/Users/dianwen.xie/Desktop/lx-music-native-app/ui_design_preview.html) 制定。
>
> **核心开发准则**：
> 1. **严格按 TDD (测试驱动开发) 推进**：每个大/小模块严格遵循 `红 (Red) -> 绿 (Green) -> 重构 (Refactor)` 流程，小模块编写后立即执行 JVM 单元测试验证逻辑闭环。
> 2. **代码规范、可读性与优雅设计模式**：采用现代 Kotlin DSL (KTS) 业界标准配置；全面拥抱不可变性、函数式编程、状态机模式、策略模式、观察者模式与 $O(\log n)$ 二分查找算法。
> 3. **全流程高内聚模块化**：页面、大模块与小模块层级清晰，每一个小模块均可独立测试、验证与复用。
> 4. **模块全量开发完成后统一打包编译**：开发期间仅运行轻量级 JVM 单元测试 (`testDebugUnitTest`)，待全部模块编写及单元测试全部通过后，再进行全量打包编译 (`assembleDebug`)。

---

## 🏛️ 总体架构与模块拓扑 (Architecture Blueprint)

```
app/src/main/java/cn/toside/music/nativeapp/
├── AuroraApplication.kt                 // MultiDex + 全局崩溃兜底捕获与诊断转储 Application
├── CrashReportActivity.kt               // :crash 独立诊断进程错误日志展示与一键重启 Activity
├── MainActivity.kt                      // 纯净安全 Edge-to-Edge Activity，集成 120Hz 刷新率调度与根 Compose
├── domain/                              // [纯净 Kotlin 领域层] 无任何 Android UI 依赖
│   ├── model/
│   │   ├── SongItem.kt                  // 统一曲目模型 (不可变数据类)
│   │   ├── LyricLine.kt                 // 双语时间轴歌词模型
│   │   ├── PlayMode.kt                  // 循环模式枚举 (列表/单曲/随机)
│   │   ├── PlayerStatus.kt              // 播放器状态枚举 (IDLE/BUFFERING/PLAYING/PAUSED/ERROR)
│   │   └── SourceType.kt                // 多音源类型枚举 (KW/KG/TX/WY/MG)
│   ├── lyric/
│   │   ├── LyricParser.kt               // 标准 LRC 与双语文本解析器
│   │   └── LyricSyncEngine.kt           // O(log n) 二分查找快速时间轴对齐引擎
│   └── player/
│       ├── AudioPlayerStateMachine.kt   // 播放器状态机与非法状态拦截守卫 (彻底防 -38 崩溃)
│       ├── PlaybackQueueManager.kt      // 播放队列调度器 (策略模式: 列表/单曲/Fisher-Yates随机)
│       └── strategy/
│           ├── LoopStrategy.kt          // 循环策略抽象接口
│           ├── ListLoopStrategy.kt      // 列表循环策略
│           ├── SingleLoopStrategy.kt    // 单曲循环策略
│           └── ShuffleStrategy.kt       // Fisher-Yates 随机循环策略
├── data/                                // [数据与音源核心层]
│   ├── cache/
│   │   └── LruMemoryCache.kt            // LRU 内存与磁盘缓存管理器
│   ├── engine/
│   │   ├── SourceEngine.kt              // 音源抽象接口与原生 Bridge
│   │   └── QuickJsSourceEngine.kt       // C/C++ 嵌入式 QuickJS 音源解析引擎 (协程异步调度)
│   ├── download/
│   │   ├── DownloadRepository.kt        // 下载队列唯一状态源 (并发调度/暂停续传/持久化)
│   │   ├── SongDownloader.kt            // 单任务下载内核 (Range 断点续传/进度/取消)
│   │   ├── AudioFilePublisher.kt        // 临时文件发布到系统媒体库 (Music/Aurora)
│   │   └── DownloadService.kt           // dataSync 前台服务与进度通知
│   ├── network/
│   │   └── AudioRequestHeaders.kt       // 按音频来源补 Referer / UA 的统一规则
│   ├── player/
│   │   └── NativeAudioPlayer.kt         // Android 原生硬件加速 MediaPlayer 音频流播放引擎 (诊断日志+唤醒锁)
│   └── repository/
│       ├── SourceRepository.kt          // 音源在线订阅与本地 JS 脚本管理仓库 (直连音频兜底+SharedPreferences持久化)
│       └── SettingsRepository.kt        // 主题模式、强调色、播放偏好持久化仓库 (SharedPreferences实时同步)
├── ui/                                  // [表现与交互层: Jetpack Compose + MVI]
│   ├── theme/                           // 设计系统令牌
│   │   ├── AppIcons.kt                  // 26 个纯矢量轻量图标集 (彻底剔除 material-icons-extended 臃肿)
│   │   ├── Color.kt                     // 深空黑、极光绿、薄荷绿等色值 Token
│   │   ├── Type.kt                      // 字体层级排版规范
│   │   └── Theme.kt                     // 响应式 AuroraTheme 全动态主题 (Dark/OLED/Light/System + 5 色调色盘)
│   ├── mvi/
│   │   ├── PlaybackUiState.kt           // 全局播放器单一真实状态源
│   │   ├── PlaybackIntent.kt            // 用户交互意图事件
│   │   ├── PlaybackEffect.kt            // 一次性副作用 (Toast/导航/滚动)
│   │   └── PlaybackViewModel.kt         // 核心播放控制器 ViewModel (直连解析调度+错误日志提示)
│   ├── navigation/
│   │   ├── Screen.kt                    // 4 大 Tab 路由密封类
│   │   ├── AppNavigation.kt             // 根导航宿主与路由转场 (BackHandler 拦截)
│   │   └── BottomNavBar.kt              // 底部系统导航栏 (58dp，响应式主题)
│   ├── screens/
│   │   ├── leaderboard/
│   │   │   ├── LeaderboardScreen.kt     // 发现/官方热榜主视口 (120Hz 列表回收优化)
│   │   │   ├── SourceTabBar.kt          // 多音源快速切换 Tab 胶囊
│   │   │   └── BoardCardSlider.kt       // 官方榜单横向滚动卡片
│   │   ├── search/
│   │   │   ├── UniversalSearchScreen.kt // 全网聚合搜索主视口 (120Hz 列表回收优化)
│   │   │   ├── SearchInputBar.kt        // 智能搜索输入框
│   │   │   └── SearchHotTags.kt         // 热门搜索与历史标签组
│   │   ├── my/
│   │   │   ├── MyLibraryScreen.kt       // 「我的」资料库主视口
│   │   │   ├── LikedSongsHeroCard.kt    // 「我喜欢的音乐」大红心英雄卡片
│   │   │   └── PlaylistGrid.kt          // 自建歌单卡片网格
│   │   ├── download/
│   │   │   ├── DownloadManagerScreen.kt // 下载管理全屏视口 (概览/筛选/任务列表)
│   │   │   └── SongActionSheet.kt       // 歌曲长按操作面板与音质选择
│   │   └── settings/
│   │       ├── SettingsScreen.kt        // 设置与音源管理主视口
│   │       ├── ThemeModeSelector.kt     // 4 大主题模式与 5 色调色盘选择器
│   │       ├── SourceManagerSection.kt  // 在线订阅输入与本地 JS 脚本导入 (持久化保存)
│   │       ├── DownloadCodeSection.kt   // 下载能力口令码入口
│   │       └── AudioPreferencesSection.kt// 优先音质、睡眠定时与缓存清理
│   └── player/
│       ├── MiniPlayerIsland.kt          // 底部常驻悬浮播放胶囊岛 (Z: 300)
│       ├── FullPlayerSheet.kt           // 全屏大播放器模态容器 (Z: 400，全面屏手势联动)
│       ├── VinylHeroView.kt             // 拟真微槽黑胶与机械金属唱针动效
│       ├── BilingualLyricView.kt        // 沉浸式双语歌词流与 Seek 标尺
│       └── PlayQueueBottomSheet.kt      // 播放队列抽屉 (Spotify级拖拽手柄 ≡ 与自动续播)
```

---

## 📅 分阶段工程任务规划 (Phased Engineering Tasks)

### 阶段一至阶段九：核心架构与工业级重构 (全部完成)
* **Phase 1: Gradle KTS 与测试框架就绪** (现代依赖治理，测试库就绪)
* **Phase 2: 设计系统与 Dark Glassmorphism 令牌落地** (颜色、字体、主题定义)
* **Phase 3: TDD 纯领域层与核心算法闭环** (歌曲模型、歌词二分查找、状态机、队列策略)
* **Phase 4: 原生 QuickJS 仓储层与设置数据存储** (嵌入式 QuickJS 引擎与 LRU 缓存)
* **Phase 5: 全局 MVI 播放控制器与状态流** (PlaybackViewModel 意图驱动)
* **Phase 6: UI 组件族与四大主页面重构** (榜单、搜索、我的、设置、播放器岛与全屏抽屉)
* **Phase 7: 全局组装、全量单元测试回归与最终 APK 打包** (无缝 Edge-to-Edge 挂载)
* **Phase 8: 真机兼容性加固与循环类加载崩溃根治** (根治 Screen.items NPE 崩溃)
* **Phase 9: 极光音乐工业级体验打磨与全工程解耦重构**:
  * 零假数据清除，移除所有硬编码歌曲。
  * 移除 `material-icons-extended` 臃肿依赖，手绘 26 个轻量纯矢量图标，体积从 28.8MB 锐减至 18.7MB。
  * 全面屏手势联动，支持 `BackHandler` 拦截与向下滑动收起。
  * 彻底重构去除全部 `lx`/`lxmusic` 命名为 `Aurora` 品牌。

---

### 阶段十：播放降级与音源持久化加固、全量主题全屏自适应与 120Hz 高刷调度 (全部完成)

#### 任务 10.1：音频直连双轨兜底与深度诊断日志系统
* **修改文件**：
  * `app/src/main/java/cn/toside/music/nativeapp/data/repository/SourceRepository.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/data/player/NativeAudioPlayer.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/ui/mvi/PlaybackViewModel.kt`
* **实现规范**：
  * 在 `SourceRepository` 中构建高可用直连流音频解析器 `resolveDirectAudioUrl`：
    * 酷我源（KW）：通过 `http://antiserver.kuwo.cn/anti.s?type=convert_url&rid=MUSIC_${cleanId}&format=mp3&response=url` 直接获取高码率 320k 实际流媒体播放链接。
    * 网易源（WY）：通过 `http://music.163.com/song/media/outer/url?id=${cleanId}.mp3` 直接获取 302 自动重定向原生可播放音频流。
  * 在 `NativeAudioPlayer` 中添加系统级 `Log.i("AURORA_PLAYER", ...)` 诊断日志，精确追踪 `play(url)`、`setOnPreparedListener`、`setOnErrorListener` 错误代码分类。
  * 在 `PlaybackViewModel` 的 `playAt` 中添加日志与失败 Toast 实时告警，确保开发调试与用户体验均具透视性。

#### 任务 10.2：音源与系统设置持久化存储 (SharedPreferences)
* **修改文件**：
  * `app/src/main/java/cn/toside/music/nativeapp/data/repository/SourceRepository.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/data/repository/SettingsRepository.kt`
* **实现规范**：
  * 在 `SettingsRepository` 中引入 `aurora_settings_prefs`，持久化存储 `themeMode`、`accentColorHex`、`preferredQuality`、`isVisualMotionEnabled`、`sleepTimerMinutes`。冷启动构造时自动恢复，用户修改时实时 `.apply()`。
  * 在 `SourceRepository` 中引入 `aurora_source_prefs`，持久化存储 `subscriptionUrl`、已安装音源包名、版本号、作者名、覆盖源列表以及 `active_source.js`。即使重启应用，音源订阅与状态绝不丢失。

#### 任务 10.3：全量组件响应式主题改造 (4 大主题 + 5 色调色盘)
* **修改文件**：
  * `app/src/main/java/cn/toside/music/nativeapp/ui/theme/Theme.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/MainActivity.kt`
  * 全部 18 个 Compose 页面及组件
* **实现规范**：
  * 彻底移除所有 UI 组件中对静态 `AuroraColors` 的硬编码取值，全量迁移至 `AuroraTheme.colors.*` 响应式 Local 绑定。
  * 在 `Theme.kt` 中完善 `ThemePalette`，对「纯白通透 (Light)」、「纯黑极夜 (OLED Black)」、「暗黑玻璃 (Dark Glass)」与「跟随系统」提供高对比度自适应色系（背景、卡片、文字、边框、遮罩、播放器）。
  * 切换 5 大强调色（极光绿、电光蓝、琥珀金、霓虹紫、珊瑚粉）时，全屏按钮、高亮项、播放状态图标、滑块实时响应。

#### 任务 10.4：120Hz 高刷新率调度与 Compose 列表滚动性能优化
* **修改文件**：
  * `app/src/main/java/cn/toside/music/nativeapp/MainActivity.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/ui/screens/leaderboard/LeaderboardScreen.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/ui/screens/search/UniversalSearchScreen.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/ui/screens/my/MyLibraryScreen.kt`
* **实现规范**：
  * 在 `MainActivity.onCreate()` 中检测 Android 11+ (API 30+)，将 `window.attributes.preferredRefreshRate` 设置为 120Hz，并将 `preferredDisplayModeId` 切换为屏幕支持的最高刷新率模式，解除系统默认 60Hz 锁频卡顿。
  * 在全部 `LazyColumn` 的 `itemsIndexed` 中配置 `contentType = { _, _ -> "song_row" }`，启用 Compose 列表项视图槽复用机制，大幅降低高速滑动下的重组与重测量损耗。

#### 任务 10.5：XML 样式彻底解耦与全量回归测试
* **修改文件**：
  * `app/src/main/res/values/themes.xml`
  * `app/src/main/AndroidManifest.xml`
* **实现规范**：
  * 将 XML 主题名称由 `Theme.LxMusicNative` 重命名为 `Theme.AuroraMusicNative`，确保工程内外全量剔除 `lx` 遗留标识。
  * 运行 `.\gradlew.bat test assembleDebug`，全量 51 项单元测试 100% 绿色通过，构建交付最终 APK。

---

### 阶段十一：歌曲下载与下载管理

#### 任务 11.1：下载任务模型与文件命名规则
* **修改文件**：
  * `app/src/main/java/cn/toside/music/nativeapp/domain/model/DownloadTask.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/domain/model/DownloadFilter.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/domain/download/DownloadNaming.kt`
* **实现规范**：
  * `DownloadStatus` 定义 `WAITING / RUNNING / PAUSED / COMPLETED / FAILED` 五态，并提供 `isActive`、`isFinished` 判定；`DownloadTask` 携带歌曲、目标音质、字节进度、瞬时速度、落盘文件名与媒体库 URI、失败原因与时间戳。
  * `DownloadFilter` 提供「全部 / 下载中 / 已完成 / 失败」四个筛选维度，各自实现 `matches(task)`，供列表与计数共用同一判定。
  * `DownloadNaming` 负责纯字符串处理：非法文件名字符替换、超长截断、`歌手 - 歌名.扩展名` 拼接、扩展名优先取地址后缀（无后缀时按音质兜底）、MIME 映射、同名文件追加序号。
  * `DownloadText` 统一体积、速度与状态副标题的格式化，避免界面各处自行拼接字符串。

#### 任务 11.2：单任务下载内核
* **修改文件**：
  * `app/src/main/java/cn/toside/music/nativeapp/data/download/SongDownloader.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/data/network/AudioRequestHeaders.kt`
* **实现规范**：
  * 使用 OkHttp 同步 `execute()` 在 IO 线程读取响应流，按 64KB 缓冲区写入临时文件，每 400ms 回调一次进度（已下载、总大小、瞬时速度）。
  * 断点续传：临时文件已存在时携带 `Range: bytes=<已有长度>-`，响应为 206 时追加写入；响应为 200 说明服务端不支持续传，则截断后从头写入。
  * 取消语义：把当前协程 Job 的完成回调绑定到 `Call.cancel()`，暂停或移除任务时立即中断网络读取，不留悬挂连接。
  * 完成校验：`content-length` 已知且实际写入不足时判定为中断失败，避免把半截文件当作完成品。
  * 请求头按音频来源统一补齐 Referer 与桌面 UA，播放与下载共用 `AudioRequestHeaders`，消除两套逻辑。

#### 任务 11.3：媒体库发布
* **修改文件**：
  * `app/src/main/java/cn/toside/music/nativeapp/data/download/AudioFilePublisher.kt`
* **实现规范**：
  * Android 10 及以上写入 `MediaStore.Audio`，相对路径 `Music/Aurora`，写入期间置 `IS_PENDING=1`，完成后置 0，保证其它应用不会扫描到未完成的文件。
  * Android 9 及以下写入应用外部私有音乐目录，不额外申请存储权限。
  * 提供同名检测：发布前按显示名查询媒体库（低版本改为检查目录），重名时由 `DownloadNaming.dedupe` 追加序号。

#### 任务 11.4：下载队列调度与持久化
* **修改文件**：
  * `app/src/main/java/cn/toside/music/nativeapp/data/download/DownloadRepository.kt`
* **实现规范**：
  * 单一 `StateFlow<List<DownloadTask>>` 作为队列唯一状态源；并发上限 2，`schedule()` 在有空位时拉起等待队列中的下一个任务，并防止重入。
  * 取链复用 `SourceRepository.resolveAudioUrl`（含跨平台换源），失败时记录可读原因而不是抛栈；地址为分片流（m3u8）时明确提示不支持保存。
  * 直链拿到了但传输被中断（连接重置、长时间无数据）时，向 `resolveFromOtherSource` 取同曲的其它平台版本重下一次，仅重试一次；本地空间不足时不做换源，直接报可读原因。换源后临时文件作废，进度归零。
  * 暂停保留 `.part` 文件并取消协程；继续时按文件长度续传；失败可单独重试；删除已完成任务同时移除媒体库记录。
  * 状态变更写入 SharedPreferences，进度更新不写盘；冷启动恢复时把残留的 `RUNNING/WAITING` 任务置为 `PAUSED`，由用户决定何时继续。
  * 失败原因做一次归并：403、404、连接被中断、超时、DNS 失败、空间不足分别给出面向用户的说明，不把底层异常原文直接抛给界面。

#### 任务 11.5：前台下载服务与通知
* **修改文件**：
  * `app/src/main/java/cn/toside/music/nativeapp/data/download/DownloadService.kt`
  * `app/src/main/AndroidManifest.xml`
* **实现规范**：
  * 新增 `dataSync` 类型前台服务并声明 `FOREGROUND_SERVICE_DATA_SYNC` 权限；队列存在运行或等待任务时保活，全部结束后自行退出。
  * 通知展示当前下载歌曲、整体完成数与当前任务百分比，点击打开下载管理页；`setOnlyAlertOnce` 避免每条进度都响铃。
  * 通过进程内持有者向服务暴露队列，服务不持有业务状态。

#### 任务 11.6：MVI 接线
* **修改文件**：
  * `app/src/main/java/cn/toside/music/nativeapp/ui/mvi/PlaybackUiState.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/ui/mvi/PlaybackIntent.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/ui/mvi/PlaybackEffect.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/ui/mvi/PlaybackViewModel.kt`
* **实现规范**：
  * 状态侧新增 `downloadTasks`、`downloadFilter`、`isDownloadManagerOpen`、`songActionTarget` 与能力开关；意图侧新增入队、暂停、继续、重试、删除、全部暂停/继续、清空已完成、切换筛选、开关管理页与长按目标。
  * `PlaybackViewModel` 持有 `DownloadRepository`，把队列与筛选状态合并进 UI 状态；入队前校验能力开关，未启用时给出明确提示而不是静默失败。
  * 队列出现活动任务时启动前台服务；启动失败（后台限制）写入诊断日志，不阻断下载本身。

#### 任务 11.7：下载管理与歌曲操作界面
* **修改文件**：
  * `app/src/main/java/cn/toside/music/nativeapp/ui/screens/download/DownloadManagerScreen.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/ui/screens/download/SongActionSheet.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/ui/screens/my/MyLibraryScreen.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/ui/screens/settings/DownloadCodeSection.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/ui/navigation/AppNavigation.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/ui/theme/AppIcons.kt`
* **实现规范**：
  * 下载管理页由「概览卡 → 筛选胶囊 → 任务列表」构成：概览给出已下载数量、占用空间、分状态计数（含暂停计数，仅在存在暂停任务时出现）与存储位置；删除入口一律先弹确认，说明会连带删除文件；列表行展示封面、标题、歌手、状态副标题与随状态切换的行内操作，附纵向三点菜单提供暂停/继续/重试/删除。
  * 「我的」页新增下载入口卡，展示已完成数量，点击进入管理页；入口与播放器小岛、主题色、玻璃质感保持同一套设计令牌。
  * 歌单详情、搜索结果与收藏列表的歌曲行升级为「单击播放、长按弹出操作面板」；面板顶部为歌曲信息，操作区按当前能力给出下载（含内联音质选择）、下一首播放、收藏切换。
  * 补充 `Download`、`Check`、`MoreVert` 三个纯矢量图标，不引入图标扩展依赖。
  * 所有新增文案使用中文，空态按筛选维度区分，不使用占位假数据。

#### 任务 11.8：验证与回归
* **修改文件**：
  * `app/src/test/java/cn/toside/music/nativeapp/domain/download/DownloadNamingTest.kt`
  * `app/src/test/java/cn/toside/music/nativeapp/domain/model/DownloadTaskTest.kt`
  * `app/src/test/java/cn/toside/music/nativeapp/data/download/DownloadRepositoryTest.kt`
  * `app/src/test/java/cn/toside/music/nativeapp/data/download/SongDownloaderTest.kt`
* **实现规范**：
  * 覆盖命名规则（非法字符、超长、缺歌手、后缀识别与兜底、重名追加）、体积与速度格式化、状态副标题、筛选判定、入队去重与删除。
  * 用本地 HTTP 桩服务验证断点续传的协议分支：无 Range 支持时整段下载、206 时按 `Range: bytes=N-` 追加、忽略 Range 时丢弃旧分片重写、声明长度未写满判为中断、非 2xx 返回状态码。
  * 执行 `testDebugUnitTest` 与 `assembleDebug`，并在真机验证：长按入队、并发上限、暂停后续传、失败重试、完成后文件出现在 `Music/Aurora`、通知栏进度与点击跳转、删除任务同步清理文件、冷启动恢复为已暂停。
  * 队列测试注入同步调度器与阻塞式下载替身，在有限并发下断言「超出上限的任务保持等待」，避免依赖真实网络时序。

---

### 阶段十二：下载能力深化与本地播放

#### 任务 12.1：并发数与下载目录可配置
* **修改文件**：
  * `app/src/main/java/cn/toside/music/nativeapp/data/repository/SettingsRepository.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/data/download/DownloadRepository.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/data/download/AudioFilePublisher.kt`
* **实现规范**：
  * `AppSettings` 增加 `downloadConcurrency`（默认 1，取值 1~5）与 `downloadFolder`（默认 `Music/Aurora`），随设置数据一起持久化。
  * 队列并发上限改为读设置而不是常量：`setConcurrency(n)` 会夹紧到 1~5 并立即重新调度，提高并发时拉起等待任务，降低并发时不打断已在传输的任务。
  * 发布目录改为构造参数：Android 10 及以上写入 `MediaStore.Audio` 的 `RELATIVE_PATH`，9 及以下写外部音乐目录下的同名子路径；同名检测与落盘路径都跟随当前目录。
  * 目录值做一次规范化：去掉首尾斜杠、拒绝绝对路径与 `..` 段、拒绝空值，非法输入返回原因供界面提示，不静默改写。

#### 任务 12.2：音质能力来自音源而不是常量
* **修改文件**：
  * `app/src/main/java/cn/toside/music/nativeapp/domain/model/SongItem.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/data/repository/SourceRepository.kt`
* **实现规范**：
  * `SongItem` 增加 `availableQualities`，空表示「该平台未声明」，界面据此回退到全部四档；非空时只提供其中列出的音质。
  * 解析时把平台给出的能力落进该字段：酷我歌单条目的 `formats` 按 `MP3128 → 128k`、`MP3H → 320k`、`ALFLAC → flac`（含 `flac24bit` 能力）映射；脚本返回的 `musicInfo.meta.qualityHashes` 的键同样是可用音质。
  * 音质与平台能力的映射集中在一处，避免界面、下载、播放三处各写一份。

#### 任务 12.3：下载全部
* **修改文件**：
  * `app/src/main/java/cn/toside/music/nativeapp/ui/screens/playlist/PlaylistDetailScreen.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/ui/mvi/PlaybackIntent.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/ui/mvi/PlaybackViewModel.kt`
* **实现规范**：
  * 详情页操作行在「播放全部」旁增加「下载全部」，仅在下载能力开启后出现；点击先弹音质选择，选定后整张歌单入队。
  * 复用现有的去重规则：同曲同音质已在队列或已完成时跳过，返回值是真正新增的数量。
  * 结果如实反馈：新增数量为 0 时明确说明整张歌单在该音质下已存在，而不是静默关闭面板。

#### 任务 12.4：歌曲行与下载行的操作入口对齐
* **修改文件**：
  * `app/src/main/java/cn/toside/music/nativeapp/ui/screens/playlist/PlaylistDetailScreen.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/ui/screens/search/UniversalSearchScreen.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/ui/screens/my/MyLibraryScreen.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/ui/screens/download/DownloadManagerScreen.kt`
* **实现规范**：
  * 歌曲行右侧补纵向三点按钮，与长按打开同一个操作面板，内容与顺序完全一致；已有点赞按钮的位置改由该按钮承载更多操作，点赞本身仍在面板内。
  * 下载行支持长按打开与三点相同的菜单，两个入口不出现差异化选项。

#### 任务 12.5：下载行的信息与封面
* **修改文件**：
  * `app/src/main/java/cn/toside/music/nativeapp/ui/screens/download/DownloadManagerScreen.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/data/repository/SourceRepository.kt`
* **实现规范**：
  * 状态副标题去掉音质，完成态只显示文件体积；音质是入队时的选择，不在列表里重复。
  * 封面取自歌曲专辑图：酷我歌单条目取 `albumpic`（`/120/` 可换成更大尺寸），QQ 由专辑 mid 拼 `T002R300x300M000<mid>` 地址，网易云取条目里的 `album.picUrl`；拿不到图时保留音符占位，不显示空框。
  * 封面加载走与音频一致的请求头，避免图片域名按 Referer 拒绝；结果按 key 缓存，列表滚动重组合不会重复请求。
  * 已完成任务优先读文件内嵌封面（离线可用且与音频一致），读不到再退回专辑图地址；内嵌图按显示尺寸降采样，避免大图占用内存。
  * 平台未返回专辑图时，下载完成补一次元数据查询，并在打开管理页时对历史记录做一次性补全，补到即落库；补不到维持占位，不影响任何下载行为。

#### 任务 12.6：查看文件位置
* **修改文件**：
  * `app/src/main/java/cn/toside/music/nativeapp/ui/screens/download/DownloadManagerScreen.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/ui/theme/AppIcons.kt`
* **实现规范**：
  * 菜单增加「查看文件位置」，按「目录 → 文件」顺序尝试交给系统文件浏览器：先构造 `primary:<相对目录>` 的目录 URI，并只发给真正的文件浏览器包（`documentsui`/`fileexplorer`/`filemanager`/`files`），避免系统把媒体播放器列进选择器。
  * 没有浏览器接收时，把完整路径复制到剪贴板并拉起常见文件管理器，提示「路径已复制，可在文件管理中粘贴」。
  * 连文件管理器都拉不起来时才展示路径文本与复制入口，不静默失败。
  * 补充 `Folder` 图标，保持纯矢量、不引入图标依赖。

#### 任务 12.7：本地播放
* **修改文件**：
  * `app/src/main/java/cn/toside/music/nativeapp/data/player/PlaybackEngine.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/ui/mvi/PlaybackViewModel.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/ui/mvi/PlaybackIntent.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/domain/model/SourceType.kt`
* **实现规范**：
  * 已完成任务点击即播：用任务的 `contentUri`（或低版本绝对路径）直接构造带 `playUrl` 的歌曲对象交给播放引擎，跳过取链与换源，不消耗音源额度。
  * 本地曲目使用独立的来源标识与「本地」标签，界面任何展示来源的位置都按它显示，不冒充任何平台。
  * 队列只放这一首，next/previous 不会跳到线上同名单曲；歌词查询对本地曲目直接跳过，按无歌词状态展示。
  * 文件已被外部删除时给出可读提示并提示重新下载，不留下停在 0% 的播放状态。

#### 任务 12.8：设置页下载分组与验证
* **修改文件**：
  * `app/src/main/java/cn/toside/music/nativeapp/ui/screens/settings/SettingsScreen.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/ui/screens/settings/DownloadSettingsSection.kt`
  * `app/src/test/java/cn/toside/music/nativeapp/data/download/DownloadRepositoryTest.kt`
* **实现规范**：
  * 口令码下方新增「下载设置」分组，只有在下载能力开启后显示；包含并发数步进器（1~5，默认 1）与下载目录选择（预设 + 自定义相对路径，非法输入内联报错）。
  * 单测覆盖：并发数夹紧与改动后重新调度、目录规范化（去斜杠、拒绝绝对路径与 `..`）、可用音质映射（酷我 `formats`、脚本 `qualityHashes`）、下载全部的去重计数。
  * 真机验证：下载全部入队、把并发从 1 调到 3 后队列立即加速、切换目录后新任务落到新目录且旧文件仍可播放、点击下载项本地播放、查看文件位置能打开目标目录、封面正常显示。

#### 任务 12.9：失败项改音质重试
* **修改文件**：
  * `app/src/main/java/cn/toside/music/nativeapp/data/download/DownloadRepository.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/ui/screens/download/DownloadManagerScreen.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/ui/mvi/PlaybackIntent.kt`
  * `app/src/main/java/cn/toside/music/nativeapp/ui/mvi/PlaybackViewModel.kt`
* **实现规范**：
  * 失败原因常常是某一档音质的直链不可用，原样重试多半仍然失败；失败项菜单在「重试」之外增加「更换音质重试」，弹出只包含该曲真实可用档位的选择面板。
  * 换音质等于换文件：切换时删除旧临时分片并把进度归零，不能把两种编码拼进同一个文件。
  * 目标音质下已存在同曲记录时合并为一条，不让列表出现两条等价下载项。
  * 单测覆盖：换档后音质与进度重置、同曲同音质合并。

---

## 🎯 历史实施检查清单（勾选项未重新验证）

- [x] **Phase 1: Gradle KTS 与测试框架就绪** (任务 1.1 完成)
- [x] **Phase 2: 设计系统与 Dark Glassmorphism 令牌落地** (任务 2.1 完成)
- [x] **Phase 3: TDD 纯领域层与核心算法闭环** (任务 3.1、3.2、3.3、3.4 完成)
- [x] **Phase 4: 原生 QuickJS 仓储层与设置数据存储** (任务 4.1、4.2 完成)
- [x] **Phase 5: 全局 MVI 播放控制器与状态流** (任务 5.1 完成)
- [x] **Phase 6: UI 组件族与四大主页面重构** (任务 6.1 ~ 6.9 全部完成)
- [x] **Phase 7: 全局组装、全量单元测试回归与最终 APK 打包** (任务 7.1、7.2、7.3 全部完成)
- [x] **Phase 8: 真机兼容性加固与循环类加载崩溃根治** (任务 8.1、8.2、8.3 完成)
- [x] **Phase 9: 极光音乐工业级体验打磨与全工程解耦重构** (任务 9.1 ~ 9.8 完成)
- [x] **Phase 10: 播放降级与音源持久化加固、全量主题全屏自适应与 120Hz 高刷调度** (任务 10.1 ~ 10.5 全部完成)
- [x] **Phase 11: 歌曲下载与下载管理** (任务 11.1 ~ 11.8 完成，已真机验证)
- [x] **Phase 12: 下载能力深化与本地播放** (任务 12.1 ~ 12.9 完成，已真机验证)

---

## 🧪 当前可验证状态

- 历史文档曾记录 APK 约 19.6 MB、51 个单元测试通过；这些数字未在本轮修改前重新验证，不应作为当前交付证据。
- v1 仍需完成 QuickJS 原生运行时及真实 LX Music Mobile 音源的真机端到端验证。
- 已实现本机持久收藏、睡眠定时停止、仅显示已实现 KW/WY 搜索适配，且不再显示假歌词或假歌单控件。
- 高刷新率交由 Android 和用户系统设置，不在应用内强制或额外设置。
- 后台播放/通知栏控制尚未实现。当前播放器由 ViewModel 持有；需迁移到 Media3 `MediaSessionService` 后，才能可靠支持 Activity 退出后的播放与通知控制。当前阶段暂不宣称支持后台播放。
- 每次交付请记录实际执行的 Gradle 命令、测试结果、构建 APK 路径和设备验证范围。
