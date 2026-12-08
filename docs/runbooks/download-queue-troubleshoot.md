# Runbook：下载队列卡住 / 状态不对

> 状态：已确认（2026-12-08，由单测与受控实验复现，修复见 `bugfix/v1.0.0-download-status-lost-update`）
> 用途：区分「任务真的在下载但界面不更新」「队列确实停滞」「平台侧取不到链」三种表象。

## 0. 先看三行，别猜

```bash
adb -s <serial> shell logcat -d | grep -E "DOWNLOAD" | tail -30
adb -s <serial> shell run-as cn.toside.music.nativeapp ls -l cache/downloads
adb -s <serial> shell dumpsys activity services | grep -i download
```

- `cache/downloads` 里 `.part` 文件在增长，但界面进度不动 → §2 状态写入丢失。
- 有多条记录停在「等待中」，且在跑的 `.part` 数量小于并发上限 → §3 并发名额被僵尸占住。
- 完全没有 `加入下载队列` 日志 → 根本没入队，问题在入口（`SongActionSheet` / 下载全部）。

## 1. 判定顺序

```
界面不对
├─ 文件在长、界面不动 ─────────────→ §2 状态丢失更新（已修）
├─ 明明没到并发上限却不启动 ───────→ §3 僵尸名额（已修）
├─ 有「取链成功」但立刻失败 ───────→ 平台侧 403/404，见 §4
└─ 有「取链接失败」 ───────────────→ 音源脚本或换源，见 features/04
```

## 2. 状态写入丢失（lost update）

**现象**：任务实际在网络传输，界面永久停在「等待中」；或完成后又退回「下载中」；重启后仍是错的。

**机制**：`DownloadRepository` 的状态写入曾是 `_tasks.value = _tasks.value.map { ... }`。
`MutableStateFlow.value` 的 setter 线程安全，但「读 → 改 → 写」是复合操作：两个 IO 线程读到同一份快照再各自写回，
后写的把先写的状态覆盖回旧值。覆盖是**永久性**的，并会被 `persist()` 写进 SharedPreferences。

**取证方式**（不依赖运气，可直接在单测里复现）：

```bash
./gradlew testMobileDebugUnitTest --tests "*DownloadRepositoryConcurrencyTest*" --rerun
```

**修复**：5 处写入点（`enqueue` / `retryWithQuality` 合并 / `remove` / `clearCompleted` / `updateTask`）统一改为
`_tasks.update { }`（CAS 重试）。`init` 里的 `restoreTasks()` 保持直接赋值——构造期单线程，不需要 CAS。

## 3. 并发名额被僵尸任务占住

**现象**：并发上限 2，实际只有 1 个甚至 0 个任务在跑，其余永远「等待中」；重启也不恢复。

**机制**：`startTask` 曾在 `launch` **之后**才 `activeJobs[id] = job`。协程体若在 `launch` 返回前跑完
（`Dispatchers.Unconfined`、取链失败等快速路径），`finally` 里的 `remove` 扑空，随后 `put` 留下一条已结束的
僵尸条目 → `activeJobs.size` 永久虚高 → `schedule()` 认为名额已满，新任务再也不启动。

**修复**：`CoroutineStart.LAZY` + 先注册再 `job.start()`。回归用例 `finishedWorkersReleaseTheirConcurrencySlot`。

## 4. 平台侧（不是状态机问题）

`logcat` 里出现 `取链成功` 但随后 `HTTP 403` / `404` / `reset`：这是直链被平台掐，走的是「同源续传 → 换源」两层
降级，不是队列缺陷。判定与处置见 `docs/runbooks/playback-troubleshoot.md` §2。

## 5. 排障时容易踩的两个方法学坑

1. **Gradle 会骗人**：同样的 `--tests` 过滤条件 + 输入未变，第二次起直接 UP-TO-DATE 跳过执行。
   反复跑同一个用例必须带 `--rerun`，否则「连跑 12 次全过」是假样本。
2. **`Thread.sleep` 不是并发测试**：把 sleep 放在读之前只是让两条线程一起晚一点，没拉开「读 → 写」的窗口。
   要确定复现，要么把抢占点插在读与写**之间**（仅用于定位，不进仓库），要么用同步点断言不变量：
   `CountDownLatch` 卡在「状态写入之后、下一步动作之前」，再对齐 `CyclicBarrier` 让两次写入重叠。
