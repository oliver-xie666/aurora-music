# 09 播放状态跨配置变更保持

> **状态**：已实现（方案 A，方案 B 待排期）
> **负责人**：AI 协作（人审）
> **关联**：Issue #IL1F39 期间发现的既有缺陷；与 `docs/features/03-background-playback.md` 相邻
> **最后验证**：2026-12-08，OPPO PKJ110（Android 16 / API 36，1080×2376 @480dpi），深色模式切换触发 Activity relaunch

## 1. 一句话说明

切换系统深色模式、显示大小、字体缩放或语言后，正在播放的歌不再消失，底部播放栏仍显示当前曲目并保持播放。

## 2. 目标

- 配置变更（未在 `android:configChanges` 中声明的项）导致 Activity 重建后，播放队列、当前曲目、播放/暂停状态、歌词位置延续。
- 退出界面后音频继续播放（原有能力不得回退）。
- 上述两类状态的所有权边界清晰，后续新增 ViewModel 不再重复踩同一坑。

## 3. 非目标（这次不做）

- 不做进程被杀后的播放恢复（需持久化队列与进度，属方案 B 之后）。
- 不改 `PlaybackEngineHolder` 的「一个进程多个引擎」隐患：退出界面再进入仍会新建第二个引擎，旧引擎继续出声。这是既有问题，方案 A 只保证配置变更路径正确。
- 不改播放引擎内核与音源解析逻辑。

## 4. 用户可见行为

| 步骤 | 用户操作 | 期望结果 |
| --- | --- | --- |
| 1 | 播放任意一首，停留在歌单页 | 底部胶囊栏显示曲名、歌手、暂停图标 |
| 2 | 下拉状态栏切换深色模式 | 界面重建，胶囊栏仍是同一首、仍为暂停图标，音频不中断、不重头播放 |
| 3 | 设置中改显示大小 / 字体大小 | 同上 |
| 4 | 切换系统语言 | 同上 |
| 5 | 按返回键退出界面 | 音频继续播放，通知栏控制可用 |
| 6 | 再次从桌面进入 | 音频仍在播放；界面播放态为空（既有问题，见第 3 节） |

边界：转屏与分屏**不触发**重建（`MainActivity` 声明了 `configChanges="orientation|screenSize|screenLayout|keyboardHidden"`），因此不受本次改动影响，也无需回归重建语义。

## 5. 数据与接口

- 不涉及平台接口、音源脚本与本地存储 key。
- 不修改任何持久化结构，无数据迁移。

## 6. 实现要点

- `MainActivity.kt`：`remember { PlaybackViewModel() }` → `viewModel()`。同一 Activity 实例在配置变更后复用同一 ViewModel，`onCleared()` 语义恢复正确。
- 新增 `data/ProcessScope.kt`：进程级 `CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)`。
- `PlaybackViewModel.init`：`PlaybackEngine` 与 `DownloadRepository` 的 `scope` 从 `viewModelScope` 改为 `ProcessScope.coroutine`。
  - 原因：仅替换持有方式不够。这两个对象的作业（取链、切歌推进、下载）原本跑在 `viewModelScope` 上，交给 ViewModel 后会随界面销毁被取消，直接掐断后台播放与下载——这是方案 A 的必要配套，不是额外扩展。
- 新增守卫测试 `app/src/test/.../architecture/UiOwnershipGuardTest.kt`：扫描主源码，凡 `remember` 的 lambda 体内直接构造 `*ViewModel / *Repository / *Engine / *Player / *Holder / *Service / *QueueManager` 即失败，并打印 `文件:行号`；豁免需在违规处写 `// ownership-ok: 原因`。用花括号配对解析而非正则跨块匹配，避免误判 `remember { mutableStateOf(...) }`、`remember(key) { Color(...) }`。
- AGENTS.md §1 增加对象所有权硬约束，作为规则来源。

## 7. 验收条件

- [x] 深色模式切换（`Config changes=200 ... night ...`，Activity relaunch）后，`dumpsys media_session` 的 `description` 与 `state=PLAYING` 均不变
- [x] relaunch 后底部胶囊栏仍显示同一曲名与歌手，图标为暂停态（截图 `../../test-results/adb/2026-12-08-config-change/02-fixed-after-uimode.png`）
- [x] 未修复的基线包在同一操作下胶囊栏消失、音频仍在播放（A/B 对照见第 8 节）
- [x] 全屏播放器「下一首」「上一首」仍生效并可回到原曲；返回列表后继续播放
- [x] `dumpsys media_session` 在配置变更后仍存在本应用会话
- [ ] 显示大小 / 字体缩放 / 语言三条路径各自实机走查（本次仅验证深色模式，其余属同机制，未逐项执行）
- [x] 应用崩溃块计数为 0

## 8. 怎么测

**单元测试**

- `architecture.UiOwnershipGuardTest`：Red 阶段在 `MainActivity.kt:77` 复现失败，修复后通过。
- `./gradlew testDebugUnitTest`：mobile / tvcar 双变体各 170 项、0 失败（基线 169 + 守卫 1）。

**真机步骤**

```bash
./gradlew assembleMobileDebug
adb -s <serial> install -r app/build/outputs/apk/mobile/debug/app-mobile-debug.apk
adb -s <serial> shell am start -n cn.toside.music.nativeapp/.MainActivity
# 进入歌单 → 点首曲 → 记录 dumpsys media_session
adb -s <serial> shell cmd uimode night yes     # 触发 uiMode 配置变更
adb -s <serial> shell dumpsys media_session | grep -E "description=|state=PlaybackState"
adb -s <serial> exec-out screencap -p > after-uimode.png
adb -s <serial> shell cmd uimode night no
```

**A/B 对照**（关键，用于排除「本来就能过」）：

| 构建 | 操作 | 音频 | 胶囊栏 | 截图 |
| --- | --- | --- | --- | --- |
| `develop/v1` 基线 `cec8bc0` | 切深色模式 | 仍在播放 | **消失**，页面重置为发现页 | `01-baseline-after-uimode.png` |
| 本修复 `9be0280` | 切深色模式 | 仍在播放 | **保留**（曲名 + 歌手 + 暂停） | `02-fixed-after-uimode.png` |

**取证**：截图与观测记录归档在 [test-results/adb/2026-12-08-config-change/](../../test-results/adb/2026-12-08-config-change/)（含 `REPORT.md`）；现场命令为 `dumpsys media_session`（`description` / `state`）、logcat `Config changes=` 行。

## 9. 风险与回滚

- 已知风险 1：`ProcessScope` 不随界面销毁取消，提交其中的作业必须自带失败隔离且不得持有 Activity/View 引用，否则泄漏。已在文件注释中写明。
- 已知风险 2：`onCleared()` 现会真正执行 `sourceRepository.clearCache()`；此时引擎可能仍在后台播放，缓存被清后下次取链需重新请求（可恢复，仅首次略慢）。
- 已知风险 3：退出界面后再进入会新建第二个引擎（既有问题，未在本次范围）。彻底解法是方案 B：把引擎、队列、`SourceRepository` 统一上移到 Application 容器，`PlaybackService` 与 ViewModel 只注入不创建。
- 回滚方式：回退提交 `9be0280` 即可；不涉及数据格式，无兼容负担。
