# 13 底部播放栏新增「上一首 / 下一首」

> **状态**：已实现，真机已验证
> **负责人**：项目作者
> **关联**：Gitee Issue [#IL1F39](https://gitee.com/oliverbroken/aurora-music/issues/IL1F39)
> **最后验证**：2026-12-10，OPPO PKJ110（Android 16 / API 36，1080×2376，density 覆盖 420）——三控件命中区 dump 为 126×126px（=48dp），边缘点按可切歌；旋转改为绘制阶段读取后，播放中 6 秒采样 1376 帧 0 掉帧（p99 22ms）。仪器测试在 API 36 上因 Espresso `InputManager.getInstance` 缺失整体不可执行（非断言失败），改由真机 dump 取证，详见第 10 节；同日在播放态修复了无限旋转导致的 `could not get idle state`（第 11 节），播放中可直接 dump。窄屏（240dp）仍未取得可信数据。

## 1. 一句话说明

用户在浏览任何页面时，无需展开全屏播放器，即可从底部胶囊播放栏直接切到上一首或下一首。

## 2. 目标

- 底部迷你播放栏在播放/暂停按钮两侧常驻显示「上一首」「下一首」图标（有当前曲目时）。
- 点击后按当前播放模式切换队列中的上一首 / 下一首，行为与全屏播放器对应控件完全一致。
- 点击这两个按钮不会误触胶囊整体的「打开全屏播放器」。
- 点击胶囊空白处仍按原行为打开全屏播放器。

## 3. 非目标（这次不做）

- 不新增切歌领域逻辑：`PlaybackIntent.Previous` / `Next` → `PlaybackViewModel` → `PlaybackEngine` 已存在且由 `PlaybackViewModelTest.testNextAndPrevious` 覆盖。
- 不在迷你播放栏新增循环模式、队列入口、进度条等控件。
- 不改变胶囊栏尺寸、圆角、旋转唱片动画与主题配色规则。
- 不修改全屏播放器已有控件。

## 4. 用户可见行为

| 步骤 | 用户操作 | 期望结果 |
| --- | --- | --- |
| 1 | 播放任意歌曲后返回列表页 | 胶囊栏在播放/暂停按钮左侧显示「上一首」、右侧显示「下一首」 |
| 2 | 点击「下一首」 | 切到队列下一首；胶囊标题/歌手随之更新；播放状态延续 |
| 3 | 点击「上一首」 | 回到队列上一首 |
| 4 | 点击任一控件 | 全屏播放器不会被打开（子节点消费点击，不冒泡到胶囊整体点击区） |
| 5 | 点击胶囊栏空白处 | 按原有行为打开全屏播放器 |
| 6 | 队列仅一首 / 已在队首 | 沿用既有 `PlaybackEngine` 策略，不额外弹窗或报错 |
| 7 | 无当前曲目 | 胶囊栏不显示，自然无这两个按钮 |

异常与边界：切歌失败（音源不可用）时沿用全屏播放器既有的错误提示与换源逻辑，本功能不改变错误呈现。

## 5. 数据与接口

- 无网络接口、无音源脚本变化、无持久化 key 变更、无数据结构变更。
- 复用既有意图 `PlaybackIntent.Previous` / `PlaybackIntent.Next`（`ui/mvi/PlaybackIntent.kt`）与图标 `AppIcons.SkipPrevious` / `AppIcons.SkipNext`（`ui/theme/AppIcons.kt`）。

## 6. 实现要点

- 分层落位：改动**仅在 `ui/player/MiniPlayerIsland.kt`**。领域层与数据层零改动。
- 控件顺序：`唱片 42dp ｜ 标题列 weight(1f) ｜ 上一首 32dp ｜ 播放暂停 36dp ｜ 下一首 32dp`，相邻间距 2dp，整体水平内边距 8dp。
- 两个切歌按钮均为 32dp 无底色 `Box` + 20dp 图标，`tint` 取 `AuroraTheme.colors.textPrimary`，与全屏播放器控制区一致；播放/暂停仍为 36dp 强调色圆形按钮，视觉主次分明。
- 两个 `Box` 都是胶囊 `Box` 的子节点，Compose 事件分发由子节点消费 click，父节点 `SetFullPlayerOpen(true)` 不会被触发；仪器测试对此断言。

## 7. 验收条件

- [x] 有当前曲目时，迷你播放栏显示 `contentDescription = "上一首"` 与 `"下一首"` 的按钮。
- [x] 点击「下一首」仅派发 `PlaybackIntent.Next`，不派发 `SetFullPlayerOpen(true)`。
- [x] 点击「上一首」仅派发 `PlaybackIntent.Previous`，不派发 `SetFullPlayerOpen(true)`。
- [x] 两按钮与播放/暂停按钮在 360dp 宽度下互不重叠（真机 dump 边界 633–693 / 741–801 / 849–909，单位 px）。
- [x] `./gradlew assembleDebug` 成功，mobile / tvcar 两变体均产出。
- [x] 仪器测试 APK 编译通过（`assembleMobileDebugAndroidTest`）。
- [x] 真机：点「下一首」歌曲确实切换（沧海一声笑 → 小城故事），且全屏未打开。
- [x] 真机：点「上一首」回到原曲（小城故事 → 沧海一声笑），且全屏未打开。
- [x] 真机：点胶囊空白处打开全屏播放器，返回键可从全屏退回列表页。
- [ ] 真机：240dp 窄屏下三控件与标题不重叠——未取得可信样本（见第 9 节），未勾选。

## 8. 怎么测

**单元测试**

- 切歌逻辑已有覆盖：`app/src/test/java/cn/toside/music/nativeapp/ui/mvi/PlaybackViewModelTest.kt` 的 `testNextAndPrevious`（同时覆盖 Previous 与 Next 的队列推进）。本功能为纯 Compose 渲染，按 AGENTS.md 第 4 节不新增 JVM 单测。

**仪器测试**

`app/src/androidTest/java/cn/toside/music/nativeapp/ui/MiniPlayerIslandTest.kt`，3 个用例：

| 用例 | 断言 |
| --- | --- |
| `nextButtonSkipsTrackWithoutOpeningFullPlayer` | 点击「下一首」后 `intents == listOf(Next)` |
| `previousButtonGoesBackWithoutOpeningFullPlayer` | 点击「上一首」后 `intents == listOf(Previous)` |
| `transportButtonsDispatchOnlyTheirOwnIntent` | 先后点击上一首、下一首，`intents == listOf(Previous, Next)` |

TDD 记录：

- Red：补齐三条用例后，在只有「下一首」的构建上执行 `am instrument -e class ...MiniPlayerIslandTest` → `Tests run: 3, Failures: 2`，失败项正是两条「上一首」用例（节点不存在，注入触摸失败）。
- Green：实现上一首后重跑 → `OK (3 tests)`。

```bash
./gradlew assembleMobileDebug assembleMobileDebugAndroidTest
adb install -r app/build/outputs/apk/mobile/debug/app-mobile-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/mobile/debug/app-mobile-debug-androidTest.apk
adb shell am instrument -w -e class cn.toside.music.nativeapp.ui.MiniPlayerIslandTest \
  cn.toside.music.nativeapp.test/androidx.test.runner.AndroidJUnitRunner
```

**真机步骤与结果（2026-12-08，OPPO PKJ110 / Android 16）**

设备 APK md5 与本地构建产物一致（`d0b25e2f…`），确认为本提交构建。

| 编号 | 步骤 | 结果 |
| --- | --- | --- |
| 1 | 歌单详情页播放第一首，观察胶囊栏 | PASS：dump 到 `上一首/暂停/下一首`，边界 633–693 / 741–801 / 849–909，无重叠 |
| 2 | 点「下一首」 | PASS：`dumpsys media_session` 曲目 沧海一声笑 → 小城故事，state 保持 PLAYING |
| 3 | 点「下一首」后检查全屏 | PASS：控件树无「收起播放器」，仍为列表页 |
| 4 | 点「上一首」 | PASS：曲目回到沧海一声笑，state PLAYING |
| 5 | 点「上一首」后检查全屏 | PASS：无「收起播放器」 |
| 6 | 点胶囊标题区 | PASS：截图出现全屏播放器（旋转唱片、双语歌词提示、循环/上一首/暂停/下一首/队列） |
| 7 | 全屏按返回 | PASS：回到歌单详情页，胶囊栏仍在，应用仍在前台 |
| 8 | 崩溃检查 | PASS：`logcat` 中 `Process: cn.toside.music.nativeapp` 计数为 0（仅有 uiautomator 与系统语音助手的崩溃，非本应用） |

取证文件：`test-results/adb/2026-12-08-mini-player-next-track/`（50-playing、51-after-next、52-after-prev、53-after-capsule-tap、54-after-back、57-narrow-clean 等）。

## 9. 已知问题与限制

- **窄屏未验证**：`adb shell wm size 720x1600` 覆盖后，ColorOS 上 uiautomator 报告的边界落在 1440 宽坐标系（屏幕 720），与输入坐标不一致，取得的「控件被压窄」是工具坐标系错位所致，不能作为布局结论。360dp（1080×2376 @480dpi 与 1440×3168 @640dpi 两种设置）下实测三控件均匀、无重叠。240dp 需另找可信手段（真机小屏或调整 density）再验。
- **布局空间**：新增按钮共占约 68dp，标题列 `weight(1f)` 相应变窄，长标题更早省略；不影响点击与播放。
- **既有问题（非本功能引入，已由 `features/09-playback-state-config-change.md` 修复）**：`PlaybackViewModel` 在 `MainActivity` 以 `remember { PlaybackViewModel() }` 创建（`MainActivity.kt:77`），配置变更（如修改显示尺寸）会重建 Activity 并清空队列与播放状态。真机验证期间观察到，修复方式为改用 `viewModel()` 并把引擎与下载仓库的作用域上移到进程级，见 `features/09`。
- **回滚**：`git revert` 本功能提交即可；或删除 `MiniPlayerIsland.kt` 中新增的两个 `Box` 块，其余模块无依赖。

## 10. 触控目标与底栏重绘（2026-12-10）

**触发**：Issue 审查时发现两处隐患——三枚控件命中区仅 32dp（图标 20dp），低于 Material 无障碍下限 48dp；`rememberRecordRotation` 在组合阶段返回 `Float`，播放中每帧重组整个底栏（含歌名、歌手文本）。

**改法**：

- 三枚控件统一 `TRANSPORT_TOUCH_SIZE = 48.dp`；播放/暂停的视觉圆盘保持 36dp、图标保持 20dp，命中区与视觉尺寸解耦。
- `contentDescription` 从 `Icon` 移到可点 `Box` 的 `semantics` 上：读屏与 `uiautomator` 量到的都是真实命中区，而不是图标自身。
- 圆盘角度改用 `rememberRecordRotationState` + `graphicsLayer { rotationZ = ... }` 在绘制阶段读取；同时删除组合阶段取值的 `rememberRecordRotation`，避免再次被误用。
- 三处指向已重编号文档的注释（09 → 11）一并修正。

**真机取证**（PKJ110 / Android 16，density 覆盖 420，1dp = 2.625px）：

| 步骤 | 结果 |
| --- | --- |
| dump 三控件 bounds | PASS：`上一首 [617,2034][743,2160]`、`播放 [748,2034][874,2160]`、`下一首 [879,2034][1005,2160]`，均 126×126px = 48dp，`clickable=true` |
| 点「下一首」中心 (942,2097) | PASS：曲目 黄昏 → 最熟悉的陌生人 |
| 点「下一首」旧命中区之外、新圆内 (885,2097) | PASS：曲目 最熟悉的陌生人 → 海阔天空（旧 32dp 方框左边界为 900，该点在其外） |
| 点「上一首」旧命中区之外、新圆内 (630,2097) | PASS：曲目 海阔天空 → 最熟悉的陌生人 |
| 点「暂停」圆盘 (850,2088) | PASS：`PlaybackState` PLAYING(3) → PAUSED(2) |
| 标题可读性 | PASS：`黄昏 / 周传雄 • SD`、`最熟悉的陌生人 / 萧亚轩 • KW` 均无省略号、无与控件重叠 |
| 帧表现 | PASS：`dumpsys gfxinfo` 播放中 6 秒采样 1376 帧，Janky 0（p50 6ms / p90 13ms / p99 22ms）；无改造前基线，故只作回归底线，不作提升幅度声明 |

**遗留**：

- 圆角裁剪会连带裁剪命中区（`clip` 先于 `clickable`）：48dp 方框的四个角点按不到，有效命中区是内切圆。已按「圆内边缘点可点」取证；如需方角命中，应把 `clickable` 提到 `clip` 之前。
- 仪器测试 `transportButtonsMeetMinimumTouchTarget` 已写好，但本机 API 36 上 Espresso 初始化即抛 `NoSuchMethodException: android.hardware.input.InputManager.getInstance`（4 项全失败，与断言无关），需先升级 androidx.test 才能执行。
- 240dp 窄屏未验证：三枚 48dp 控件共占 144dp，标题列更窄，需小屏真机或改 density 后复验。

## 11. 无限旋转与无障碍 idle（2026-12-10）

**问题**：底栏圆盘与全屏唱片是「一圈接一圈」的无限动画。只要在播放，无障碍框架就永远等不到 idle：
`uiautomator dump` 报 `ERROR: could not get idle state`（且**不生成新文件**，直接 `cat` 旧路径会读到上一轮的树），
Espresso 的 `waitForIdle` 同样超时。此前 runbook 只能要求「先暂停播放再 dump」，取证与自动化都被动。

**根因**：`rememberRecordRotationState` 只看 `isPlaying`，不理会系统的动画开关与无障碍状态，
所以装饰性动画在「需要静止」的场景里也一直转。

**改法**：

- 新增纯函数 `shouldRotateRecord(isPlaying, motionScale, accessibilityEnabled)`：三条件全满足才转——
  正在播放、系统动画缩放 `> 0`、没有无障碍服务在运行。
- `rememberMotionScale()` 用 `ContentObserver` 监听 `Settings.Global.ANIMATOR_DURATION_SCALE`；
  `rememberAccessibilityEnabled()` 用 `AccessibilityStateChangeListener` 监听无障碍状态。两者都实时生效，无需重启进程。
- `rememberRecordRotationState` 改由该判定驱动 `LaunchedEffect`；不转时角度保留原值，恢复后从原角度继续。

**为什么判据是「有无无障碍服务」而不是「触摸探索」**：实测 `uiautomator dump` 执行期间
`settings get secure touch_exploration_enabled` 恒为 `0` —— UiAutomator 并不请求触摸探索，
按触摸探索判定 dump 依旧失败。代价是常驻无障碍服务（如 GKD 自动跳过广告）的用户也会看到盘面静止，
这是刻意的减动效取舍：封面仍在，信息不丢。

**真机取证**（PKJ110 / Android 16 / API 36，本机常驻 `li.songe.gkd` 无障碍服务）：

| 步骤 | 结果 |
| --- | --- |
| 播放中直接 `uiautomator dump`（未暂停） | PASS：输出 `UI hierchary dumped to`；修复前同一命令报 `could not get idle state` |
| 同一棵树里的三控件边界 | 126×126px = 48dp，`clickable=true`，与第 10 节一致 |
| 无障碍连接期间间隔 1s 的两张截图 | PASS：md5 完全相同，盘面静止 |
| `touch_exploration_enabled` | 恒为 0，故不能作为判据（据此否掉了更窄的方案） |
| 动画开关路径 | 由 `RecordRotationPolicyTest` 6 项契约覆盖（含 `-1` 等 ROM 异常值），未单独真机取证 |

**未验证**：

- 无障碍服务断开后盘面恢复旋转，未在真机单独取证：本机常驻 GKD，取不到「断开」时刻；
  逻辑上由 `LaunchedEffect(shouldRotate)` 重启，属标准回调路径。
- 关闭动画（`animator_duration_scale=0`）时的静止表现仅单测覆盖。

