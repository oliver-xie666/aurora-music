# Runbook：播放排障

> 状态：已确认（2026-12-04，条目均来自真机日志与历史报告）
> 用途：按现象快速定位到底是「音源没取到链」「链被平台掐了」「播放器起不来」还是「系统层看不见」。

## 0. 先看三行，别猜

```bash
adb -s <serial> shell dumpsys media_session | grep -E "state=PlaybackState|metadata:"
adb -s <serial> shell logcat -d | grep -E "AURORA_LOG|AURORA_PLAYER" | tail -40
adb -s <serial> shell cmd appops get cn.toside.music.nativeapp POST_NOTIFICATION
```

- `state=PLAYING(3)` + `metadata: 歌名, 歌手` → 播放链路是通的，问题在别处（UI/通知/歌词）。
- `state=ERROR` 或无 session → 卡在取链或播放器初始化。
- `POST_NOTIFICATION: ignore` → 通知栏控制必然不显示，与代码无关。

## 1. 判定顺序

```
点了播放没声音
├─ 有「已换源播放：X」toast？ → 正常降级，播放成功，别再查
├─ 有「连接被服务器中断 / 稍后重试」→ 见 §2 直链被掐
├─ 有「请先导入音源」类提示 → 见 §3 无音源
├─ logcat 出现 ExoPlaybackException → 见 §4 播放器层
└─ 什么都没有，UI 一动不动 → 见 §5 事件没到
```

## 2. 直链被掐（最常见）

**现象**：`403 Forbidden`、`Connection reset`、播放几秒后停、下载中断。

1. 看日志里取的 host：`[PLAYER] 开始加载音频流；host=...`。若 host 属于酷我/酷狗 CDN，多为临时 token 失效或 UA/Referer 不匹配。
2. 音频请求头统一在 `data/network/AudioRequestHeaders.kt`，缺 `Referer` / `User-Agent` 会被 403。
3. 换源逻辑（`SourceRepository.resolveFromOtherSource`）会自动去别的平台搜同曲；同源续传只重试**传输层抖动**（`isTransient`），403 不重试。
4. 结论口径：平台侧限制，不是 App bug。若某个音源高频失败，记进本节并注明平台与日期。

## 3. 无音源 / 音源未激活

- 发现页、搜索、歌单详情**不依赖** JS 音源（原生解析），所以"能看到歌单但播不了"是正常表现。
- 检查：设置 → 自定义音源管理 → 已添加音源是否为 1 个且已激活；`bind_failed` / 脚本报错会直接提示。
- 脚本要求：初始化必须 emit `lx.EVENT_NAMES.inited`，请求处理器返回 Promise。QuickJS 不是浏览器，没有 `fetch` / `XMLHttpRequest` / Node API（见 ADR-0001）。
- 脚本文件路径：`/data/data/cn.toside.music.nativeapp/files/sources/<uuid>.js`；重装应用后会全部丢失，需要重新导入。

## 4. 播放器层异常

| 现象 | 可能原因 | 处理 |
| --- | --- | --- |
| `Malformed URL`（本地曲目） | 用了裸 `DefaultDataSource`，不认 `content://` | 必须 `DefaultDataSource.Factory(context, OkHttpDataSource.Factory(...))` |
| `duration=0` / 一直 BUFFERING | 服务端未返回 `Content-Length` 或分片流 | 换源验证；确认不是脚本返回了 m3u8 却按 mp3 解析 |
| 切歌后无声 | 播放器实例被重建 / 状态机拦截 | 查 `AudioPlayerStateMachine` 是否把合法转移判成非法 |
| `-38` 类崩溃 | 未 prepare 就 seek/stop | 状态机守卫应拦下，若复现说明漏了入口 |

ExoPlayer 起播成功会有 `AURORA_PLAYER: ✔ ExoPlayer ready. duration=...ms`；没有这行说明还没到播放器层。

## 5. 通知与后台

- 通知已发布但看不见 → 通知权限被拒（appop `ignore`）。ColorOS 禁止 `pm grant`，只能在系统设置里允许。
- 通知存在但按钮点了没反应 → `PlaybackService` 的 MediaButtonReceiver 分支；查 `dumpsys media_session` 的 actions 位。
- 息屏后停止 → 缺 `WAKE_LOCK` 或前台服务类型不对（`mediaPlayback`）。

## 6. 歌词

- 无歌词：全屏播放器只显示提示文案。日志 `[PLAYER] 歌词加载完成，song=X，N 行`，`N` 很小（如 2）说明平台只返回了极简 LRC，属于数据问题。
- 时间轴错位：`LyricSyncEngine` 二分查找依赖 LRC 时间戳单调递增，解析异常时先 dump 原始 LRC。
- 双语歌词不显示：`LyricParser` 需要成对时间戳，单语 LRC 只显示原文，属预期。

## 7. 切换音源卡住后报「音源初始化等待超时」

**现象**：设置页点另一个音源的「启用」后长时间无反馈，约 10 秒后 Toast「音源切换失败：音源初始化等待超时（10000ms）：脚本可能依赖未实现的宿主 API，或未发送 inited 事件」。

**根因（2026-12-15，PKJ110 / Android 16）**：部分脚本（如「聚合API接口 (CF)」）不在 evaluate 期间同步发 `inited`，而是先请求远程配置（`/init.conf`），响应回来才 `send('inited')`。后端限流返回 HTTP 429 时，脚本拿到非预期 body 后抛未捕获的 Promise 异常，`inited` 永远不发；旧宿主只有一个 10s `withTimeoutOrNull` 干等，且该上限**短于脚本自身 HTTP 超时（默认 13s、最大 20s）**，任何异步初始化脚本都没机会完成，提示还误导成「宿主 API 未实现」。

**判定**：`adb logcat -d | grep AURORA_LOG`。`[SOURCE] QuickJS 开始加载脚本` 之后若没有 `[SOURCE] 音源 inited 事件已收到`，就是初始化链路没完成；再看 `[HTTP] <host> 返回 HTTP 429` / `请求失败：...timeout` 区分限流与断连。

**已修**：`QuickJsSourceEngine` 引入 `SourceInitializationGate`，把「inited」与「初始化期间 HTTP 失败」汇成同一可等待结果，失败信号让等待立刻带真实原因返回；`initTimeoutMs` 提升到 25s（> 脚本 HTTP 最大 20s）；失败/超时时取消新 runtime 的挂起请求与定时器、保留旧 runtime。修复后约 2.8 秒给出「音源初始化请求失败：api.music.lerd.dpdns.org 返回 HTTP 429（后端限流或不可用）」。取证 `test-results/adb/2026-12-15-source-init-fix/`。

**注意**：429 / 后端 timeout 是上游限流，App 修不了其可用性；修的是「干等 10 秒 + 误导提示」，切换仍会失败但会立刻说明原因。换一个后端正常的音源即可。

## 8. 记录要求

每次排障在本文末尾追加一行：日期 / 设备与系统 / 现象 / 根因 / 是否已修。别把结论只留在聊天记录里。

- 2026-12-15 / PKJ110 Android 16 / 切换音源卡约 10s 后报初始化等待超时 / 异步 inited 脚本遇后端 429，宿主 10s 超时短于脚本 HTTP 超时且无失败信号 / 已修（快速失败 + 25s 上限 + 资源清理）。
