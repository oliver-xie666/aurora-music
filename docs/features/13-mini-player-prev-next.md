# 13 底部播放栏新增「上一首 / 下一首」

> **状态**：已实现，真机已验证
> **负责人**：项目作者
> **关联**：Gitee Issue [#IL1F39](https://gitee.com/oliverbroken/aurora-music/issues/IL1F39)
> **最后验证**：2026-12-08，OPPO PKJ110（Android 16 / API 36，1080×2376 @480dpi）真机 8 项通过；仪器测试 3 项通过；闸门① `./gradlew testDebugUnitTest` 与闸门② `assembleDebug` 通过。窄屏（240dp）样本因 `wm size` 覆盖导致坐标系错位，未取得可信数据，列为未验证项。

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
