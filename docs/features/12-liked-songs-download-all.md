# 12 收藏列表批量下载

> **状态**：已实现
> **负责人**：项目作者
> **关联**：Issue #IL1EZL、`features/05-song-download.md`（下载队列与音质策略）、`features/06-playlist-multi-select.md`（歌单页「下载全部 / 下载选择」）
> **最后验证**：2026-12-10，OPPO PKJ110（Android 16 / API 36，1080×2376）真机通过（「下载全部」路径）：收藏页右上「下载全部」弹出音质面板，确认后提示「已加入下载队列：350 首 · Hi-Res」，下载管理计数从 9 涨到 26 并持续增长；歌单详情页同款面板提示「已加入下载队列：30 首 · 128K」。同期修复面板底部操作行被底部播放岛遮挡的缺陷（见第 10 节），修复后按钮边界高度由 12px 恢复为 144px。
> **批量态（长按进入）**：2026-12-11 真机（OPPO PKJ110 / Android 16）通过——长按进入并选中该行、全选 155 首、勾选 2 首后「下载 2」弹出「下载选择」面板（共 2 首）并成功入队后自动退出批量、「取消收藏 2」一次移除并 Toast「已取消收藏 2 首歌曲」、返回键只退批量。取证 `test-results/adb/2026-12-11-library-batch/`。

## 1. 一句话说明

在「我的」页的收藏曲目列表里，可以一次性把收藏的歌全部加入下载队列，不用一首一首点。

## 2. 目标

- 收藏曲目区提供「下载全部」入口，一次把整份收藏加入下载队列。
- 与歌单详情页的「下载全部」表现完全一致：同一个音质面板、同一套音质交集规则、同样跳过已在队列中的同音质任务。
- 不改变原有单曲操作路径（点击播放、取消收藏、更多菜单）。

## 3. 非目标（这次不做）

- 不做批量排序、批量移动；批量动作只有「下载选择」与「取消收藏」。
- 不做下载完成后的收藏态联动（下载不会自动收藏，取消收藏也不删文件）。
- 不新增持久化字段，不改任何 prefs key 或 JSON 结构。

## 4. 用户可见行为

| 步骤 | 用户操作 | 期望结果 |
| --- | --- | --- |
| 1 | 打开「我的」页，收藏非空且下载已解锁 | 「收藏曲目 (N)」这一行右侧出现胶囊按钮「下载全部」 |
| 2 | 点「下载全部」 | 底部弹出音质面板：标题「下载全部」、副标题「共 N 首 · 已在队列中的同音质歌曲会跳过」 |
| 3 | 选择音质（默认取用户偏好档）后点「加入队列」 | 面板关闭；Toast「已加入下载队列：M 首 · <音质>」；M 为去重后实际新增数 |
| 4 | 再点一次「下载全部」并选同一音质 | 面板不重复入队，Toast「这些歌曲已在下载列表中」 |
| 5 | 面板打开时点遮罩 / 点「取消」/ 按返回键 | 面板关闭，不产生任何任务 |
| 6 | 长按任意一首收藏曲目 | 直接进入批量态并选中该行：分类胶囊保留，下方出现「已选 1 首 / 全选」条，行首出现勾选圈，行内红心/播放/更多暂时隐藏，底部浮出「下载 1 / 取消收藏 1 / 取消」 |
| 7 | 批量态下点其它行 | 切换该行的勾选，不播放；点「全选 / 全不选」按当前列表整体切换；点分类胶囊可切到另一侧，各自的勾选互不丢失 |
| 8 | 点「下载 N」 | 弹出与「下载全部」同一个音质面板，标题为「下载选择」，只入队勾选的曲子；确认后退出批量态 |
| 9 | 点「取消收藏 N」 | 一次写盘移除勾选的曲目，Toast「已取消收藏 N 首歌曲」，退出批量态；未勾选的曲目、收藏歌单都不受影响 |
| 10 | 批量态下按返回键 / 点顶部关闭 | 只退出批量态，仍停在「我的」页 |

**边界**：

- 收藏为空：整块「收藏曲目」区不渲染，自然也没有「下载全部」入口。
- 下载功能未解锁（设置页口令未通过）：入口不渲染，与歌单页的可见性规则一致。
- 收藏里的歌曲在冷启动后 `playUrl` 为空（流地址会过期，见 `SettingsRepository.readFavoriteSongs`），下载链路会按 `source:id` 重新取链，不需要页面另行处理。
- 面板打开期间收藏变动不影响本次批次：点按钮那一刻列表已定格。
- 批量态下「下载入口卡」与「我喜欢的音乐」hero 卡让位，列表直接顶上来；分类胶囊常驻，批量期间可直接切分类。两个分类各自持有一份勾选状态，底部动作条只跟随当前分类显示或隐藏，不会串台。
- 转屏会重建 Activity，`ListSelection` 用 `remember` 保存，横屏回来会退出批量态；分类选择用 `rememberSaveable`，不受影响。
- 下载未解锁时「下载 N」置灰不可点，但「取消收藏 N」仍可用。
- 长按进入批量与歌单详情页、下载管理的多选手势一致；「批量」文字入口保留，便于发现。

## 5. 数据与接口

无新增接口、无持久化变更。

| 项 | 值 |
| --- | --- |
| 批次模型 | `ui/screens/download/DownloadBatch(songs, title = "下载全部")` |
| 构造规则 | `DownloadBatch.of(songs, title)` 在 `songs` 为空时返回 `null`，页面据此不弹面板 |
| 音质选项 | `domain/download/DownloadQualityPolicy.forSongs`，取整批曲目能力的交集 |
| 默认音质 | `SettingsRepository.settings.preferredQuality`，不在可选范围时退到最高可用档 |
| 入队 | `PlaybackIntent.EnqueueDownload(songs, quality)` → `DownloadRepository.enqueue`，按 `source:id|quality` 去重 |
| 解锁开关 | prefs `downloads_unlocked`（既有 key，本次未改动） |

## 6. 实现要点

- `ui/screens/download/DownloadBatch.kt`（新增）：批量下载的入参模型，把「空列表不弹面板」从散落在页面里的 `if` 收成一处可测的构造函数。
- `ui/screens/my/MyLibraryScreen.kt`：外层改为 `Box`，`Column` 内是原有内容，`DownloadAllSheet` 作为第二层覆盖整页；收藏曲目标题行改为 `Row`，「下载全部」按 `downloadsUnlocked` 决定是否渲染。
- `ui/screens/playlist/PlaylistDetailScreen.kt`：删除私有 `DownloadRequest`，改用共用 `DownloadBatch`，并移除面板外层重复的 `songs.isNotEmpty()` 判断（构造阶段已保证）——行为不变。
- 复用而非复制：音质面板 `DownloadAllSheet`、音质交集规则、去重与 Toast 全部沿用歌单页既有实现，本次没有分叉出第二套逻辑。

## 7. 验收条件

- [x] 收藏非空 + 下载已解锁：「收藏曲目 (N)」右侧显示「下载全部」，图标与文字同排不换行。
- [x] 点「下载全部」面板标题为「下载全部」，副标题「共 N 首」，N 等于当前收藏数。
- [x] 面板可选音质为整份收藏的交集档位；选档后「加入队列」使任务进入下载管理页，Toast 数量等于实际新增数。
- [x] 重复下载同音质不新增任务，Toast 为「这些歌曲已在下载列表中」。
- [x] 收藏为空或下载未解锁时不出现该入口，页面其余区域与改造前一致。
- [x] 歌单详情页的「下载全部 / 下载选择」表现与改造前完全一致（回归）。

## 8. 怎么测

**单元测试**

- `app/src/test/java/cn/toside/music/nativeapp/ui/screens/download/DownloadBatchTest.kt` —— 5 项：空列表返回 `null`（含自定义标题）、默认标题「下载全部」、保序与数量、自定义标题透传。

**真机步骤**

```bash
./gradlew testDebugUnitTest assembleDebug
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
```

1. 设置页输入口令解锁下载 → 「我的」页确认「收藏曲目」行右侧出现「下载全部」。
2. 点「下载全部」→ 核对标题与「共 N 首」→ 选最底档 → 「加入队列」→ 看 Toast 与下载管理页任务数。
3. 再次点「下载全部」选同一音质 → 期望 Toast「这些歌曲已在下载列表中」。
4. 回归歌单详情页：非多选态「下载全部」、多选态「下载选择」、0 选中时按钮置灰。

**取证**：`adb logcat -d | grep AURORA_LOG`，关键字 `加入下载队列 N 首`；截图归档 `test-results/adb/YYYY-MM-DD-liked-download-all/`。

## 9. 风险与回滚

- **批量规模**：收藏可能数百首，一次入队会生成同等数量的 WAITING 任务；并发受 `download_concurrency` 限制（默认 1），不会同时压满网络，但队列很长。若后续有反馈再考虑上限提示。
- **取链成本**：收藏的 `playUrl` 冷启动后为空，入队后每首都要经音源脚本取链，脚本不支持该音质时会走既有的换源/失败路径。
- 回滚：删除 `MyLibraryScreen` 中的批次状态、入口与面板，并把 `PlaylistDetailScreen` 的 `DownloadBatch` 换回原私有 `DownloadRequest` 即可；`DownloadBatch` 单独保留无副作用。

## 10. 面板被底部播放岛遮挡（2026-12-10 修复）

**现象**：播放中打开「下载全部」面板，底部的「取消 / 加入队列」被悬浮播放岛整块盖住，只露出 12px 高的可点细缝。真机 `uiautomator dump` 取证：修复前操作行 `bounds=[558,1942][1020,1954]`（高 12px），播放岛占 `y≈1975–2107`。

**根因**：`MiniPlayerIsland` 由 `AppNavigation` 绘在页面内容之上（Z 更高），而 `DownloadAllSheet` 只用 `navigationBarsPadding()` 让出了系统导航栏，没有让出播放岛那 58dp + 8dp 的高度；面板底边与播放岛重叠，`clip(RoundedCornerShape)` 又把溢出的按钮裁掉。

**修复**：`DownloadAllSheet` 新增 `bottomInset: Dp = 0.dp`，在操作行之后追加等高 `Spacer`，把按钮整体抬到播放岛上方；`MyLibraryScreen` 与 `PlaylistDetailScreen` 在 `currentSong != null` 时传 `72.dp`（播放岛 58dp + 8dp 外边距 + 余量，与列表既有 `bottom_spacer` 一致）。

**真机复验**：两处入口面板的「取消 / 加入队列」均完整可见、可直接点按；`bounds` 恢复为高 144px；点「加入队列」分别提示「已加入下载队列：350 首 · Hi-Res」与「30 首 · 128K」。

**分支**：`bugfix/v1.0.0-download-sheet-mini-player-overlap`。纯 Compose 布局改动，按 `AGENTS.md` §4 走真机截图取证，不新增 JVM 用例。
