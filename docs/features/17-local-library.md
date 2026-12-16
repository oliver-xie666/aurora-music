# 17. 本地页（本地歌单与散曲）

> **状态**：草案（代码已实现，构建与真机待验证）
> **负责人**：AI
> **关联**：Issue #IL33LT
> **最后验证**：未验证（当前环境无 JDK / Android SDK，待 `./gradlew testDebugUnitTest assembleDebug` 与真机补验）

## 1. 一句话说明

在底部导航「我的」和「设置」之间新增「本地」页：上方按歌单目录展示已下载的本地歌单，下方展示没有归入任何歌单的已下载歌曲。

## 2. 目标

- 用户能在「本地」页一眼看到自己下载过哪些歌单，并进入歌单播放整张列表。
- 单曲下载的歌曲与歌单下载的歌曲分开呈现，不再混在一起。
- 被外部删除文件的下载记录不再出现在本地页（复用既有的本地文件可读性检查）。

## 3. 非目标（这次不做）

- 不扫描系统媒体库里的其它音频文件，只展示本应用下载完成且文件仍可读的任务。
- 不支持在本地页内编辑歌单、重命名目录或批量删除文件（沿用下载管理页的能力）。
- 不读取歌单目录中由用户手动放入的额外文件。

## 4. 用户可见行为

| 步骤 | 用户操作 | 期望结果 |
| --- | --- | --- |
| 1 | 打开底部导航 | 依次为 发现 / 搜索 / 我的 / 本地 / 设置，共 5 项 |
| 2 | 进入「本地」 | 顶部显示「本地歌单」卡片区，下面显示「未归入歌单的歌曲」列表 |
| 3 | 点一张本地歌单卡片 | 进入歌单详情，列出该目录下所有已完成曲目；点「播放全部 ▶」或某一首即用本地文件建立播放队列 |
| 4 | 点一首散曲 | 直接以本地文件播放该曲 |
| 5 | 长按一首散曲 | 弹出与其它列表一致的长按操作面板（收藏 / 下载等） |
| 6 | 本地没有任何可读文件 | 显示「还没有本地歌曲」空态 |

异常与边界：

- 下载任务未完成（排队 / 下载中 / 暂停 / 失败）不显示。
- 文件被用户在文件管理器删除后，回到应用触发刷新，对应条目从本地页消失；点播时若文件刚好缺失，标记为需要重新下载并提示。
- 歌单目录只有最后一段作为展示名（如 `Music/Aurora/深夜电台` 显示「深夜电台」）。
- 歌单按最近完成时间倒序；歌单内歌曲按入队时间正序；散曲按完成时间倒序。

## 5. 数据与接口

- 数据来源：`PlaybackUiState.downloadTasks`（已完成任务）与 `localDownloadIndex` 同一套文件可读性判定，不新增网络接口。
- 新增纯领域模型 `domain/local/LocalLibrary.kt`：
  - `LocalPlaylist(folder, name, songs, latestCompletedAt)`
  - `LocalLibrary(playlists, looseSongs)`，`LocalLibrary.from(tasks, available)` 负责分组与排序。
- 状态新增 `PlaybackUiState.localLibrary`，与 `localDownloadIndex` 在 `refreshLocalDownloadIndex()` 同一 IO 任务里一次算出。
- Intent 新增 `PlayLocalDownloads(taskIds, startIndex)`；`PlayLocalDownload(taskId)` 保留。

## 6. 实现要点

- `domain/local/LocalLibrary.kt`：纯 Kotlin 分组，无 Android 依赖，可在 JVM 单测覆盖。
- `PlaybackViewModel`：可读性探测只做一次，同时产出 `LocalDownloadIndex` 与 `LocalLibrary`；整队列播放时用 `LocalFileResolver` 解析 `content://` 或文件路径，缺失的就地 `markMissing` 并跳过。
- `ui/screens/local/LocalLibraryScreen.kt`：本地页与本地歌单详情，入口挂在 `AppNavigation` 的 `Screen.Local`。
- `ui/navigation/Screen.kt`：`Screen.Local` 插在 `My` 与 `Settings` 之间，底部栏和宽屏侧栏自动跟随 `Screen.items`。

## 7. 验收条件

- [ ] 底部导航显示 5 项，顺序为 发现 / 搜索 / 我的 / 本地 / 设置。
- [ ] 存在已完成的歌单目录下载任务时，「本地歌单」显示对应卡片，卡片名为目录最后一段，数量为该目录可读任务数。
- [ ] 存在 `folder` 为空的已完成任务时，「未归入歌单的歌曲」逐个列出。
- [ ] 暂停 / 失败 / 排队任务与文件已删除的任务不出现在本地页。
- [ ] 点本地歌单卡片能进入详情，点「播放全部」后底栏显示该歌单第一首，队列为歌单内歌曲且以本地文件播放。
- [ ] 点散曲立即播放，长按散曲弹出操作面板。
- [ ] 无任何可读下载时显示空态文案。

## 8. 怎么测

**单元测试**

- `app/src/test/java/cn/toside/music/nativeapp/domain/local/LocalLibraryTest.kt`：分组、排序、过滤未完成/不可读、空列表、目录名无斜杠兜底。

**构建与真机步骤（待执行）**

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
```

1. 在收藏歌单里下载一张歌单，再单独下载一首歌 → 打开「本地」：歌单卡片在上、散曲在下。
2. 点歌单卡片 → 播放全部 → 核对底栏曲名、队列与 `dumpsys media_session`。
3. 用文件管理器删除其中一首的文件，回到应用 → 对应条目不再显示（若停留在详情页返回列表后刷新）。

**取证**：`test-results/adb/2026-12-16-local-library/`（待补）。

## 9. 风险与回滚

- 已知风险：本地页完全依赖 `DownloadTask.folder` 区分歌单与散曲；旧版本 12-15 之前下载、`folder` 为空的任务统一归到散曲，符合「没有放进歌单」的语义。
- 回滚方式：撤回 `Screen.Local` 与 `LocalLibraryScreen` 引用即可恢复 4 个主标签；领域模型与状态字段可保留无副作用。
