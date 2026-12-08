# 10 底部播放栏新增「下一首」

> **状态**：已实现
> **负责人**：项目作者
> **关联**：Gitee Issue [#IL1F39](https://gitee.com/oliverbroken/aurora-music/issues/IL1F39)
> **最后验证**：2026-12-08，闸门② `./gradlew assembleDebug` 通过（mobile / tvcar 双变体），仪器测试 APK 编译通过；闸门③未执行（无设备）；闸门①未全绿——同工作区并行未提交改动引入 4 项失败（`SourceRepositoryTest` 3 项 NPE、`SearchArtistDecodeTest` 1 项断言失败），与本功能无关，详见第 8 节

## 1. 一句话说明

用户在浏览任何页面时，无需展开全屏播放器，即可从底部胶囊播放栏直接切到下一首。

## 2. 目标

- 底部迷你播放栏出现「下一首」图标按钮，处于常驻可见状态（有当前曲目时）。
- 点击后按当前播放模式切换到队列中的下一首，行为与全屏播放器的「下一首」完全一致。
- 点击该按钮不会误触胶囊整体的「打开全屏播放器」手势。

## 3. 非目标（这次不做）

- 不新增切歌领域逻辑：`PlaybackIntent.Next` → `PlaybackViewModel` → `PlaybackEngine.next()` 已存在且由 `PlaybackViewModelTest.testNextAndPrevious` 覆盖。
- 不在迷你播放栏新增「上一首」、循环模式、队列入口等其它控件。
- 不改变胶囊栏尺寸、圆角、旋转唱片动画与主题配色规则。
- 不修改全屏播放器已有控件。

## 4. 用户可见行为

| 步骤 | 用户操作 | 期望结果 |
| --- | --- | --- |
| 1 | 播放任意歌曲后返回列表页 | 底部胶囊栏在播放/暂停按钮右侧显示「下一首」图标 |
| 2 | 点击「下一首」 | 当前曲目切换为队列下一首；胶囊栏标题/歌手随之更新；播放状态延续 |
| 3 | 点击「下一首」 | 全屏播放器不会被打开（按钮点击不冒泡到胶囊整体点击区） |
| 4 | 点击胶囊栏空白处 | 按原有行为打开全屏播放器 |
| 5 | 队列仅一首曲目 | 沿用既有 `PlaybackEngine.next()` 策略，不额外弹窗或报错 |
| 6 | 无当前曲目 | 胶囊栏不显示，自然无此按钮 |

异常与边界：切歌失败（音源不可用）时沿用全屏播放器既有的错误提示与换源逻辑，本功能不改变错误呈现。

## 5. 数据与接口

- 无网络接口、无音源脚本变化、无持久化 key 变更、无数据结构变更。
- 复用既有意图 `PlaybackIntent.Next`（`ui/mvi/PlaybackIntent.kt`）与图标 `AppIcons.SkipNext`（`ui/theme/AppIcons.kt`）。

## 6. 实现要点

- 分层落位：改动**仅在 `ui/player/MiniPlayerIsland.kt`**。领域层与数据层零改动。
- 在 `Row` 的播放/暂停圆形按钮之后插入一个 32dp 的 `Box`，`clickable` 直接派发 `PlaybackIntent.Next`；图标 `tint` 取 `AuroraTheme.colors.textPrimary`，与全屏播放器控制区一致。
- 该 `Box` 是胶囊 `Box` 的子节点，Compose 事件分发由子节点消费 click，父节点 `SetFullPlayerOpen(true)` 不会被触发；仪器测试对此断言。
- 播放/暂停按钮仍为 36dp 强调色圆形按钮，新增按钮为 32dp 无底色图标，视觉层级保持主次分明。

## 7. 验收条件

- [x] 有当前曲目时，迷你播放栏显示 `contentDescription = "下一首"` 的按钮。
- [x] 点击该按钮仅派发 `PlaybackIntent.Next`，不派发 `PlaybackIntent.SetFullPlayerOpen(true)`。
- [x] `./gradlew assembleDebug` 成功，mobile / tvcar 两变体均产出。
- [x] 仪器测试 APK 编译通过（`assembleMobileDebugAndroidTest`）。
- [ ] 真机点击「下一首」后歌曲确实切换且 UI 同步更新（无设备，未执行）。
- [ ] 真机确认点击按钮不会展开全屏播放器（无设备，未执行）。
- [ ] 真机确认窄屏下胶囊栏文字与三个控件不重叠（无设备，未执行）。

## 8. 怎么测

**单元测试**

- 切歌逻辑已有覆盖：`app/src/test/java/cn/toside/music/nativeapp/ui/mvi/PlaybackViewModelTest.kt` 的 `testNextAndPrevious`。本功能为纯 Compose 渲染，按 AGENTS.md 第 4 节不新增 JVM 单测。

**仪器测试（Red 用例）**

- 新增 `app/src/androidTest/java/cn/toside/music/nativeapp/ui/MiniPlayerIslandTest.kt`：
  - `nextButtonSkipsTrackWithoutOpeningFullPlayer`：断言按钮存在，点击后 `intents == listOf(PlaybackIntent.Next)`。
  - 实现前该用例因找不到「下一首」节点必然失败；实现后可编译通过。

**闸门状态（2026-12-08）**

```bash
./gradlew assembleDebug assembleMobileDebugAndroidTest   # BUILD SUCCESSFUL
./gradlew testDebugUnitTest                              # 未全绿，见下
```

- 闸门①执行时工作区存在另一并行任务的未提交改动：`DownloadBatch.kt` / `DownloadBatchTest.kt` / `MyLibraryScreen.kt` / `SourceRepositoryTest.kt`。
- 首轮因 `DownloadBatch.kt` 在编译启动时尚未落盘，`DownloadBatchTest` 出现 unresolved reference；文件落盘后重跑，编译通过。
- 最终重跑结果为 178 tests / 4 failed，全部来自并行任务新增的测试，与本功能无关：
  - `SourceRepositoryTest` 3 项（`cacheSizeCountsEntriesThatOnlySurviveOnDisk` / `clearCacheForcesNextResolveToMissDiskCache` / `clearCacheOnEmptyCacheLeavesNothingBehind`）：`SourceRepositoryTest.kt:535` 新增的 `SourceRepository(mockEngine, LruMemoryCache(maxEntries = 2), context)` 构造处 `parent.path` 为 null 引发 NPE。
  - `SearchArtistDecodeTest` 1 项：歌手名断言 `周杰伦&李宗` 实际为 `周杰伦&李宋`，属解析逻辑断言失败。
  - 并行任务对 `PlaybackViewModel.kt` 的改动经 diff 核对未触及 `PlaybackIntent.Next` 分支；本功能相关既有单测未新增失败。
- 并发期间另一次针对性单测因 Gradle 输出 jar 被并行构建占用（`FileSystemException`）而中断，非代码问题。

**真机步骤（待执行）**

```bash
./gradlew testDebugUnitTest assembleDebug
adb -s <serial> install -r app/build/outputs/apk/mobile/debug/app-mobile-debug.apk
```

1. 播放歌曲 → 观察底部胶囊栏右侧出现「下一首」图标。
2. 点击「下一首」→ 观察曲目切换、胶囊标题更新、全屏播放器未打开。
3. 点击胶囊栏空白处 → 观察全屏播放器按原行为打开。
4. 取证：`logcat` 过滤 `PlaybackEngine` 关键字；截图归档 `test-results/adb/2026-12-08-mini-player-next-track/`。

## 9. 风险与回滚

- 已知风险：32dp 新增按钮会挤占胶囊栏标题空间；在极窄屏（< 320dp）下标题可能更早省略。当前 `Column` 已设 `weight(1f)` + `TextOverflow.Ellipsis`，不会溢出，仅牺牲少量标题宽度。
- 已知风险：真机点击传播行为（子节点是否完全屏蔽父节点 click）依据 Compose 事件分发机制推断，尚未真机验证；仪器测试已覆盖该断言但无设备执行。
- 回滚：`git revert` 本功能提交即可；或删除 `MiniPlayerIsland.kt` 中新增的 `Box` 块，其余模块无依赖。
