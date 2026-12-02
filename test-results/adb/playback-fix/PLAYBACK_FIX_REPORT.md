# 播放链路修复报告

- 分支：`develop/v1`
- 设备：23116PN5BC（Android 真机 ADB）
- 单元测试：`./gradlew testDebugUnitTest` → **78 项通过，0 失败**
- 构建：`./gradlew assembleDebug` → 成功

## 一、根因诊断

对照 `lx-music-mobile-ref` 源码与真机已导入的「星海音乐源」脚本，确认四个层面问题：

| 问题 | 根因 |
| --- | --- |
| 播放链接失败 | 极光调用音源脚本时只传 `songmid/songId/id` 三个 id 字段；LX 传完整 `musicInfo`（name/singer/albumName/interval/hash/strMediaMid/copyrightId/_types）。酷狗必须靠 hash 取链，缺失即失败 |
| 对象返回值被丢弃 | 星海等脚本返回 `{url, lyric, cover}` 对象，极光 `resolveUrl` 只认纯字符串 |
| Promise 未 await | 脚本 request handler 是 async 函数，`lx.__dispatch` 返回 Promise；极光早期直接把 Promise 当 URL（`Promise { pending }`），MediaPlayer 解码报错 -2147483648 |
| 时长错误 | 各平台时长字段单位不统一（秒/毫秒混用），酷我毫秒值被当秒再乘 1000；MediaPlayer 初始 duration 偏小时覆盖元数据时长，出现 00:30 而实际 03:23 |
| 歌词缺失 | 极光从未调用音源的 `lyric` action，`lyrics` 恒为空 |

## 二、修复内容

1. **SongItem.meta（SongMeta）**：新增平台补充字段（songmid/albumId/hash/strMediaMid/copyrightId/qualityHashes 等），歌单详情与搜索结果解析时填充。
2. **QuickJsSourceEngine**：
   - `buildMusicInfo` 按 LX 契约构造扁平 musicInfo，含各音质 hash 的 `_types`。
   - `resolveUrl`/`resolveLyric` 支持完整 SongItem；`parseResultUrl`/`parseResultLyric` 兼容字符串与对象两种返回。
   - 新增 `dispatchScript`：`lx.__dispatch` 的 Promise 由 nativeBridge.onResolve 回填到 CompletableDeferred，正确等待异步结果，且不持 JS 锁等待（避免与 HTTP 回调死锁）。
3. **时长归一化**：`normalizeDurationMs` 统一秒/毫秒到毫秒；`onPlayerProgress` 在 MediaPlayer 时长明显小于元数据（<60%）时保留元数据时长。
4. **歌词链路**：新增 `fetchLyrics`（先脚本 lyric、再五平台公开接口兜底）+ `LyricParser` 解析；`EngineState` 增加 lyrics，`PlaybackUiState` 用 lyricSongKey 切歌时正确重置，避免串歌。
   - 网易 legacy 歌词接口 `music.163.com/api/song/lyric` 实测返回完整双语 LRC。
   - 仅接受含 `[mm:ss]` 时间标签的有效歌词，过滤脚本返回的提示串。

## 三、真机验证

| 项 | 结果 | 截图 |
| --- | --- | --- |
| 网易歌单时长 | 10 首 35 分钟；单曲 03:23（此前错误显示 00:30） | `08_lyric_fixed.png` |
| 网易播放 | 正常播放（迷你播放器暂停图标、首曲高亮） | `21_wy_verify.png` |
| 网易歌词 | 中英文歌词、当前行高亮，正常滚动 | `22_final_lyric.png` |
| 酷狗歌单时长 | 237 首 17 小时 2 分；单曲 04:23 | `13_kg_detail.png` |
| 崩溃日志 | 全程无 FATAL / AndroidRuntime | — |

## 四、遗留说明（非代码问题）

真机已导入的「星海音乐源 v3.2.20」第三方接口当前不可用，脚本返回的真实错误为：

> 所有接口均失败：酷狗安妮获取失败；星海后端未授权；星海后端(备) 未授权用户每日上限 10000 次，今日已用完

因此酷狗等依赖该音源的歌曲 **在 LX Music 与极光上都无法播放**，属于音源服务配额/授权问题，不是 app 代码缺陷。代码层已具备：脚本有效时能正确解析并播放；网易内置 fallback 保证主流平台可用；错误码可经"复制播放排障日志"查看。

如需彻底摆脱对第三方音源的依赖，下一步可为酷狗/QQ/咪咕接入内置直链解析（这些平台公开接口普遍需要签名或 Cookie，需单独评估稳定性）。
