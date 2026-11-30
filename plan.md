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
│   │   └── settings/
│   │       ├── SettingsScreen.kt        // 设置与音源管理主视口
│   │       ├── ThemeModeSelector.kt     // 4 大主题模式与 5 色调色盘选择器
│   │       ├── SourceManagerSection.kt  // 在线订阅输入与本地 JS 脚本导入 (持久化保存)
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

---

## 🧪 当前可验证状态

- 历史文档曾记录 APK 约 19.6 MB、51 个单元测试通过；这些数字未在本轮修改前重新验证，不应作为当前交付证据。
- v1 仍需完成 QuickJS 原生运行时及真实 LX Music Mobile 音源的真机端到端验证。
- 已实现本机持久收藏、睡眠定时停止、仅显示已实现 KW/WY 搜索适配，且不再显示假歌词或假歌单控件。
- 高刷新率交由 Android 和用户系统设置，不在应用内强制或额外设置。
- 后台播放/通知栏控制尚未实现。当前播放器由 ViewModel 持有；需迁移到 Media3 `MediaSessionService` 后，才能可靠支持 Activity 退出后的播放与通知控制。当前阶段暂不宣称支持后台播放。
- 每次交付请记录实际执行的 Gradle 命令、测试结果、构建 APK 路径和设备验证范围。
