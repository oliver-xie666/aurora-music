# 下载管理批量操作

> **状态**：已实现
> **负责人**：oliverbroken
> **关联**：Gitee Issue IL20UI / 合并提交 `a7cf4bb`（分支 `feature/v1.0.0-download-batch-actions`）
> **最后验证**：2026-12-11，OPPO PKJ110 / Android 16（API 36，1080×2376 @420dpi）

## 1. 一句话说明

在下载管理页可以一次勾选多条任务，统一执行下载、删除或取消，不必逐条点。

## 2. 目标

- 清空一批失败/暂停任务时，不用一条一条点「删除」并逐个确认
- 已完成的任务能一次性批量删除
- 暂停、失败的任务能一次性重新入队

## 3. 非目标（这次不做）

- 不做下载优先级排序、限速、并发数调整
- 不做跨筛选的隐式全选：全选只作用于当前筛选下的可见项，避免把看不见的任务一起删掉
- 不提供批量「暂停」：暂停全部仍走顶栏既有的一键入口

## 4. 用户可见行为

| 步骤 | 用户操作 | 期望结果 |
| --- | --- | --- |
| 1 | 点下载页顶栏的批量按钮 | 每行左侧出现勾选圈；标题变为「已选择 0 项」；左侧返回箭头变为关闭图标；底部播放岛让位给动作条 |
| 2 | 点某一行 | 该行进入选中态，标题计数 +1 |
| 3 | 点顶栏「全选」 | 当前筛选下所有可见项被选中；再点变为「全不选」，清空选择 |
| 4 | 点动作条「下载 N」 | 把选中项里**处于暂停或失败状态**的任务重新入队，随后退出批量 |
| 5 | 点动作条「删除 N」 | 弹确认框；确认后删除所选项，已完成的任务连本地文件一起删除 |
| 6 | 点动作条「取消」或系统返回键 | 退出批量并清空选择 |

异常与边界：

- 选中项里没有暂停/失败任务时，「下载」按钮置灰不可点，避免重复入队丢掉已下好的分片
- 未选中任何项时，「删除」按钮置灰
- 空筛选下进入批量，全选不生效（没有可见项）
- 退出批量后再次进入，选择为空，不残留上一轮勾选

## 5. 数据与接口

- 无新增平台接口；批量下载复用既有的 `PlaybackIntent.RetryDownload(id)` 单条入队路径
- 无新增持久化字段：选择集合只存在于页面状态，不写入 prefs
- 不涉及旧数据迁移

## 6. 实现要点

- `domain/download/DownloadBatchPolicy.kt`：把「批量下载该动哪些任务」抽成纯函数
  - `startable()` 只保留 `PAUSED` / `FAILED`，因为已完成再下没有意义，而下载中/排队中的任务重复入队会重新排队并丢掉分片
  - `removable()` 对全部选中项生效，是否确认由界面决定，规则不下沉到领域层
- `ui/screens/download/DownloadManagerScreen.kt`：`batchMode` 与 `selectedIds` 为页面状态；批量模式下底栏由 `BatchActionBar` 替换 `MiniPlayerIsland`，同一位置不放两块可点区域，降低误触
- 全选判定基于 `filtered`（当前筛选结果）而非 `tasks`，是「全选只选可见项」的实现依据
- 顶栏的批量入口与返回键在批量模式下都收敛到 `exitBatch()`，顺手清空选择

## 7. 验收条件

- [x] 顶栏可进入/退出批量模式，进出时标题、左侧图标、底部区域随之切换
- [x] 全选只选中当前筛选下的可见项，切筛选后全选状态按新筛选重算
- [x] 「下载 N」只对暂停/失败任务生效，无可下载项时置灰
- [x] 「删除 N」需二次确认，已完成任务提示会连文件一起删除
- [x] 退出批量（取消/返回键/顶栏关闭）后选择清空

## 8. 怎么测

**单元测试**

- `app/src/test/java/.../domain/download/DownloadBatchPolicyTest.kt`：覆盖`startable()` 的五种状态组合与 `removable()` 全量返回

**真机步骤**

```bash
./gradlew testDebugUnitTest assembleDebug
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
```

1. 下载页点批量按钮 → 观察勾选圈与标题计数
2. 点「全选」→ 观察计数等于当前筛选条数；切到别的筛选 → 观察全选态重置
3. 选 2 条失败任务点「下载」→ 观察任务回到队列并开始下载
4. 选若干已完成任务点「删除」→ 观察确认框文案，确认后文件与记录同时消失

**取证**：`test-results/adb/2026-12-11-issues/IL20UI-*.png`（batch-mode、select-all、single-selected、failed-selected、delete-dialog、download-done、batch-download-verified）

## 9. 风险与回滚

- **已修复的历史缺陷**：批量下载会在短时间内连续发起多次入队，队列持久化若在主线程执行（实测 2268 条任务、1.28 MB prefs，O(n²) 串行化、ANR 超 5 s），会挤占 `startForegroundService()` 之后的 `startForeground()` 时间窗，真机上触发 `ForegroundServiceDidNotStartInTimeException` 崩溃。修复为 !16（`bugfix/v1.0.0-download-service-fgs-timeout`，2026-12-12 合入 `develop/v1`）：持久化移到 worker dispatcher，进入前台路径无条件调用 `startForeground()`，服务停止时清理等待记录。真机复测 1134 条队列无 ANR、无 FGS 超时，回归用例 `DownloadRepositoryPersistTest`、`DownloadServicePolicyTest`（见 `features/05-song-download.md` 的 2026-12-11 复测记录）。
- 批量删除不可撤销，只能重下；确认框是唯一防线
- 回滚方式：去掉顶栏批量入口（`onBatchToggle`）即可退回单条操作，领域层 `DownloadBatchPolicy` 无副作用可保留
