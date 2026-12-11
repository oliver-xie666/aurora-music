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

## 4.5 点「全部继续」直接崩到桌面 / 报前台服务超时

**现象**：队列累积到上千条后点「全部继续」或「全部暂停」，界面卡死数秒到数分钟，随后应用被杀；
再打开时 `logcat` 出现

```
android.app.RemoteServiceException$ForegroundServiceDidNotStartInTimeException:
Context.startForegroundService() did not then call Service.startForeground():
ServiceRecord{... cn.toside.music.nativeapp/.data.download.DownloadService}
```

**先别去改前台服务**——那只是受害者。按下面顺序取证：

```bash
# ① 主线程当时在干什么（有 ANR 时最直接）
adb -s <serial> shell "dumpsys dropbox --print data_app_anr" | sed -n '/"main"/,/^$/p'
# ② 系统怎么处理这条前台服务记录
adb -s <serial> shell logcat -d | grep -E "Bringing down service while still waiting|Background started FGS"
```

**2026-12-11 实测根因（OPPO PKJ110 / Android 16）**：ANR 栈顶是
`JSONObject.checkName ← DownloadRepository.toJson ← persist ← updateTask ← resume ← resumeAll`。
`resumeAll()` 原本 `forEach { resume(it.id) }`，每个任务都触发一次**全量队列序列化**（2268 条 = 1.2 MB），
而且 `updateTask` 内已持久化一次、`resume()` 又显式 `persist()` 一次 → O(n²) 写放大，主线程被占住 5 s 以上
→ 输入分发超时 ANR → 进程被杀 → 那条排队中的 `startForegroundService` 永远等不到 `startForeground()`，
新进程一起来就抛上面的异常。

**修复**（`bugfix/v1.0.0-download-service-fgs-timeout`）：

1. `persist()` 改为后台协程序列化，并取消尚未执行的旧写入，只落最新快照；调用线程零序列化。
2. `pauseAll` / `resumeAll` 改为一次 `_tasks.update` + 一次 `persist()`，不再逐条调用。
3. `DownloadService.onCreate()` 第一件事就是无条件 `startForeground()`，不再「先判断仓库/队列再决定是否进前台」。
4. 上层按 `DownloadService.isRunning` 去重，不再每个进度回调都下发 `startForegroundService()`。

回归用例：`DownloadRepositoryPersistTest`（调用线程零写盘、连续请求合并、快照为最新状态）、
`DownloadServicePolicyTest`。

**排查提示**：这类「服务超时」错误几乎总是别的主线程阻塞的后果。只看异常本身会误判成服务实现问题。

## 4.6 冷启动首帧迟滞 / 下载页先闪「还没有下载」

**现象**：应用启动后首帧明显迟滞，历史队列越大越明显；下载管理页偶发先显示「还没有下载的歌曲」，
随即跳出上百条记录。

**根因（2026-12-11 之前）**：`DownloadRepository.init` 里直接 `_tasks.value = restoreTasks()`，
而本类由 `PlaybackViewModel.init` 在**主线程** `new` 出来。2268 条 / 1.28 MB 队列的 `JSONArray`
解析全部压在启动首帧上。

**修复**（`refactor/v1.0.0-async-restore-download-queue`）：

1. 恢复改到 `workerDispatcher`（IO）执行，构造函数只登记一个协程。
2. 恢复完成前 `persist()` 一律延后、恢复后补写一次——否则「启动瞬间点下载」会拿只含一条任务的内存
   队列把 1.28 MB 历史队列覆盖成空表，那是真丢数据。
3. 恢复结果与内存队列**合并**而非赋值：恢复期间新入队的任务代表更新的意图，优先保留。
4. 新增 `loaded` 信号，界面据此区分「载入中」与「确实一条都没有」。

**排查提示**：先看 `adb shell am start -W` 的 `TotalTime`；再看 `Choreographer: Skipped N frames`
是否属于**本进程**——多应用共存时很容易抓到别的进程（例如企业微信）的告警，误判成本应用卡顿。

回归用例：`DownloadRepositoryRestoreTest`（构造线程不解析、恢复前不落盘、恢复期间入队不丢、`loaded` 翻转时机）。

## 5. 排障时容易踩的两个方法学坑

1. **Gradle 会骗人**：同样的 `--tests` 过滤条件 + 输入未变，第二次起直接 UP-TO-DATE 跳过执行。
   反复跑同一个用例必须带 `--rerun`，否则「连跑 12 次全过」是假样本。
2. **`Thread.sleep` 不是并发测试**：把 sleep 放在读之前只是让两条线程一起晚一点，没拉开「读 → 写」的窗口。
   要确定复现，要么把抢占点插在读与写**之间**（仅用于定位，不进仓库），要么用同步点断言不变量：
   `CountDownLatch` 卡在「状态写入之后、下一步动作之前」，再对齐 `CyclicBarrier` 让两次写入重叠。
