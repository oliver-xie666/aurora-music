# 后台播放 / 通知栏控制真机验证报告

分支：`develop/v1`
基线提交：`697ec62 fix: 声明 WAKE_LOCK 权限并补充真机测试报告`
验证日期：2026-11-30
状态：**开发完成，真机验证通过，等待用户确认后提交**

## 1. 实现方案

为降低 v1 阶段的回归风险，采用 **前台 Service + MediaSessionCompat + 应用级播放引擎**，保留现有 `NativeAudioPlayer` 与 `PlaybackQueueManager`。

- 新增 `PlaybackEngine`：应用级播放单例，统一持有队列、播放状态、链接解析和播放器
- 新增 `PlaybackService`：前台服务，发布媒体会话与通知栏播放控件
- 改造 `PlaybackViewModel`：播放意图委托给引擎，UI 状态由引擎状态同步；搜索、歌单、音源、设置逻辑不变
- 通知栏控件：上一首 / 播放暂停 / 下一首，支持 MediaButtonReceiver
- Android 13+ 通知权限：在 `MainActivity` 运行时请求
- 依赖：`androidx.media:media:1.7.1`
- 权限：`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_MEDIA_PLAYBACK`、`POST_NOTIFICATIONS`

Media3 `MediaSessionService` 迁移仍作为后续技术债保留；本次先交付可验证、低风险的功能闭环。

## 2. 代码改动

已修改：

- `app/build.gradle.kts`
- `app/src/main/AndroidManifest.xml`
- `app/src/main/java/cn/toside/music/nativeapp/MainActivity.kt`
- `app/src/main/java/cn/toside/music/nativeapp/ui/mvi/PlaybackViewModel.kt`

新增：

- `app/src/main/java/cn/toside/music/nativeapp/data/player/PlaybackEngine.kt`
- `app/src/main/java/cn/toside/music/nativeapp/data/player/PlaybackService.kt`
- `app/src/test/java/cn/toside/music/nativeapp/data/player/PlaybackEngineTest.kt`

## 3. 单元测试

采用测试驱动流程：先新增红灯测试，再实现引擎使测试转绿。

执行命令：

```text
gradlew.bat --no-daemon testDebugUnitTest
```

结果：**64 项测试全部通过**，失败 0、错误 0。原 60 项测试无回归，新增 4 项 `PlaybackEngineTest` 覆盖：

- 队列设置后发布当前歌曲与播放器不可用状态
- 无音频播放器时上一首 / 下一首仍能推进队列
- 播放模式由引擎发布
- Seek 更新进度状态

## 4. 真机验证

设备：小米 23116PN5BC，Android 16 / API 36，1080×2400，ADB 已授权 USB 调试与 USB 安装。

| 验证项 | 操作 | 结果 |
| --- | --- | --- |
| 播放启动 | 搜索“海阔天空” → 播放全部 | 通过。日志显示 `MediaPlayer prepared successfully` |
| 前台服务 | `dumpsys activity services` | 通过。`PlaybackService` 运行中，`startForegroundCount=1` |
| 媒体会话 | `dumpsys media_session` | 通过。会话 `AuroraMusicPlayback` 为 `PLAYING` |
| 切桌面后台播放 | 播放后按 HOME，等待 4 秒 | 通过。会话仍为 `PLAYING`，进度从约 3.4 秒前进到 28.8 秒 |
| 通知栏显示 | 下拉通知栏 | 通过。显示歌曲名、歌手、进度条、上一首/暂停/下一首按钮 |
| 暂停 | 点击通知栏暂停 | 通过。会话状态变为 `PAUSED(2)` |
| 继续 | 点击通知栏播放 | 通过。会话状态恢复 `PLAYING(3)` |
| 下一首 | 完整队列下点击通知栏下一首 | 通过。标题从“海阔天空 (Live)-时光音乐会”切换到“海阔天空 (2025天赐的声音第六季现场)” |
| 上一首 | 点击通知栏上一首 | 通过。标题切回第一首 |
| 返回应用 | 从后台回到应用 | 通过。迷你播放条显示当前歌曲，暂停图标表示正在播放 |

关键证据：

- `background_shade.png`：后台播放通知栏
- `session_paused.txt` / `session_resumed.txt`：暂停与继续状态
- `session_queue_before_next.txt` / `session_queue_after_next.txt` / `session_queue_after_previous.txt`：切歌证据
- `returned_from_background.png`：返回应用后的状态同步
- `background_playback_logcat.txt`：播放与切歌日志

## 5. 验证中观察到的问题

1. **单曲队列的“下一首”会重播当前歌曲**  
   点击搜索结果中的单曲播放按钮时，只把该曲加入队列；此时通知栏“下一首”会按列表循环策略回到同一首。使用“播放全部”加载完整队列后，上一首/下一首正常切歌。该行为与既有队列策略一致，不属于本次回归。

2. **音源返回非 URL 字符串**  
   测试中曾因误选“酷狗音乐”音源，`resolveAudioUrl` 返回 `Promise { <state>: "pending" }`，导致 `MediaPlayer` 报错。清除应用数据恢复默认酷我音源后播放正常。建议后续增加 URL 合法性校验与音源结果解包处理。

3. **Media3 迁移未完成**  
   当前基于 MediaSessionCompat 实现，满足后台播放与通知栏控制。若需要 Media3 `MediaSessionService`、_ERR 与更完整的媒体生态集成，应另立任务迁移。

## 6. 待用户确认

以下提交信息建议在执行提交时使用：

```text
feat: 支持后台播放与通知栏控制
```

提交范围建议包含：

- 上述 4 个修改文件
- 上述 3 个新增源码/测试文件
- 本报告及关键截图/会话证据

不包含：

- `.workbuddy/`（本地工作区记忆，非项目交付物）
- 调试过程中产生的临时截图与 XML 转储（可按需清理）

**当前尚未提交任何本次功能改动。**
