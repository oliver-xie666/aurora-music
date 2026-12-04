# 03 后台播放与通知

> **状态**：已实现
> **负责人**：项目作者
> **关联**：ADR-0003（Media3 ExoPlayer）
> **最后验证**：2026-12-04，OPPO PKJ110 / Android 16 —— MediaSession 状态 `PLAYING(3)`、元数据正确、通知已发布（`aurora_playback` + 3 个动作）；**通知栏可见性未验**（该机通知权限被拒，appop `ignore`），息屏续播本轮未复测

## 1. 一句话说明

退出界面、锁屏或切到别的应用后，音乐继续播放，并且能用通知栏或系统媒体面板控制上一首 / 暂停 / 下一首。

## 2. 目标

- 前台服务承载播放，离开 App 不断音。
- 通知栏提供三个动作（上一首 / 暂停或播放 / 下一首），点击通知回到 App。
- 与系统 MediaSession 打通，锁屏与蓝牙耳机按键可用。
- 切歌复用播放器实例，不重建 ExoPlayer。

## 3. 非目标（这次不做）

- **不处理音频焦点**：`handleAudioFocus = false`，全局没有 `requestAudioFocus/abandonAudioFocus`。来电、导航播报、其它 App 播放时不会自动降音或暂停。
- 不做播放速度 / 均衡器 / 淡入淡出。
- 不做通知封面与 `MediaMetadata` 的专辑图（只设 title/artist，亮屏锁屏不显示封面）。
- 不做 Android Auto / Wear 专用界面。
- 不注册 `FLAG_HANDLES_MEDIA_BUTTONS` / `FLAG_HANDLES_TRANSPORT_CONTROLS`，控制依赖 `MediaButtonReceiver`。

## 4. 用户可见行为

| 场景 | 表现 |
| --- | --- |
| 播放中按 Home | 通知常驻（`setOngoing(true)`），音乐继续 |
| 通知按钮 | 「上一首」「暂停/播放」「下一首」三个动作，状态与播放器同步 |
| 点通知 | 打开 `MainActivity`（回到当前界面，不新开页面栈） |
| 暂停 | 通知保留但不再 ongoing，按钮变「播放」 |
| 停止 / 队列清空 | 移除前台通知（`STOP_FOREGROUND_REMOVE`），服务退到后台 |
| 播放失败 | 状态转 `PAUSED` 并保留 UI 可操作，Toast 提示失败原因，不把播放器卡死 |

## 5. 数据与接口

| 项 | 值 |
| --- | --- |
| 服务 | `PlaybackService`，`foregroundServiceType="mediaPlayback"` |
| 通知渠道 | `CHANNEL_ID = "aurora_playback"`（IMPORTANCE_LOW，无声） |
| 通知 id | `NOTIFICATION_ID = 2026` |
| Session tag | `"AuroraMusicPlayback"` |
| Session 回调 | `onPlay` / `onPause` / `onSkipToNext` / `onSkipToPrevious` / `onSeekTo` → 转发给 `PlaybackEngine` |
| 状态来源 | `PlaybackEngine.state: StateFlow<EngineState>`，含 `playerStatus / currentSong / isPlaying / currentPositionMs` |
| 状态映射 | `PLAYING→STATE_PLAYING`、`PAUSED→STATE_PAUSED`、`PREPARING/BUFFERING→STATE_BUFFERING`、`ERROR→STATE_ERROR`、`STOPPED/IDLE→STATE_STOPPED` |
| 暴露 actions | `PLAY_PAUSE | SKIP_TO_PREVIOUS | SKIP_TO_NEXT | SEEK_TO` |

## 6. 实现要点

- **状态由 ExoPlayer 的 `Player.Listener` 回调驱动**，不是由 `AudioPlayerStateMachine` 驱动。
  ⚠️ 重要事实：`domain/player/AudioPlayerStateMachine` 与 `NativeAudioPlayer` 没有互相引用，**生产路径里没有任何 `transitionTo` 调用**，只有 `AudioPlayerStateMachineTest` 在用它。历史计划里「状态机彻底防 -38 崩溃」的说法不成立，别按那个理解现状。
- **前台升级时机**：`syncNotification` 只在有当前曲目且状态不是 `STOPPED/IDLE` 时 `startForeground`；否则 `stopForeground(REMOVE)`。冷启动不常驻通知。
- **切歌不重建**：`NativeAudioPlayer` 复用同一个 `ExoPlayer` 实例，切歌只换 media item；取链是协程，切歌时取消上一首的解析，避免旧链接晚到覆盖新歌。
- **单曲循环的副作用**：队列在单曲循环下会把同一首歌重新走一遍取链（不是 `repeatMode=ONE`），所以每轮循环都会发一次上游请求，弱网时可能短暂缓冲。
- **播放失败处理**：`USER_VISIBLE_CODE_PLAYBACK_FAILED` 时引擎把状态置回 `PAUSED`，保留「可再次点播放」，同时触发一次排除当前源的换源（见 `features/04-cross-source-fallback.md`）。
- **Android 13+ 前提**：`POST_NOTIFICATIONS` 未授权时通知不显示（服务仍在前台运行）。ColorOS 禁止 `pm grant` 代授权，必须用户手动允许。

## 7. 验收条件

- [ ] 播放中按 Home，5 分钟后音乐仍在播（通知权限已允许时可从通知栏看到）。
- [ ] 通知三个按钮分别执行上一首 / 暂停 / 下一首，与界面状态一致。
- [ ] 点通知回到 App，界面显示当前曲目。
- [ ] 暂停后通知按钮变为「播放」，点击恢复播放。
- [ ] 队列播完 / 手动停止后，通知消失，服务不再是前台状态。
- [ ] 连续切歌 10 次不崩溃、不出现双声重叠（实例复用未出错）。
- [ ] 播放失败时给出提示，界面仍可点播放重试，不需要杀进程。
- [ ] `adb shell dumpsys media_session` 能看到 `state=PLAYING` 与正确的 `metadata`（歌名/歌手）。

## 8. 怎么测

**单元测试**：`PlaybackEngineTest`、`PlaybackQueueManagerTest`、`PlaybackViewModelTest`、`AudioPlayerStateMachineTest`（后者只测状态机自身，不代表生产路径）。

**真机步骤**

```bash
./gradlew testDebugUnitTest assembleDebug
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <serial> shell dumpsys media_session | grep -E "state=PlaybackState|metadata:"
```

1. 播放 → 按 Home → 等 30s → 回 App 看进度是否前进。
2. 通知栏操作三个按钮，逐项核对界面。
3. 手动停止队列，确认通知消失。
4. 无通知权限时，先在系统设置里允许，再复测第 2 步。

**取证**：`logcat` 过滤 `AURORA_PLAYER` / `[PLAYER]`；`dumpsys media_session` 的 `actions=816` 表示四个 action 已暴露。

## 9. 风险与回滚

- 没有音频焦点管理：来电或导航播报时不会自动暂停，这是体验缺口，修复前需要在文档与 FAQ 里明确。
- 通知缺封面、`MediaMetadata` 不完整，部分车机与手表的媒体面板显示较简陋。
- 单曲循环每轮重新取链，会消耗音源额度（参见 `features/01` 的配额说明）。
- 回滚：`PlaybackService` 可改为仅前台播放不发布 MediaSession，界面内播放不受影响。
