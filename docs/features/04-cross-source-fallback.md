# 04 跨平台换源播放

> **状态**：已实现
> **负责人**：项目作者
> **关联**：ADR-0001（QuickJS 取链）、`features/01-source-import-and-resolve.md`
> **最后验证**：2026-12-04，OPPO PKJ110 / Android 16 —— 点击播放触发「已换源播放：咪咕音乐」并通过 MediaSession 确认为 PLAYING
> **补充（2026-12-15，Issue #IL31JS）**：取链失败时界面回滚到「底层播放器仍在播」的上一首，底栏不再显示取链失败的歌；单测 + 双变体构建通过。2026-12-15 真机（PKJ110 / Android 16）复现通过：在播「人生路漫漫」时点必然取链失败的旧收藏曲目，底栏仍显示「人生路漫漫」、MediaSession 持续 PLAYING（position 42 s），未出现歌名错配。取证 `test-results/adb/2026-12-15-issues/16-failed-resolve-rollback.png`。
> **补充（2026-12-15 晚，#IL31JS 回归）**：上一条只修了「取链返回 null」的终点回滚，没覆盖**取链/换源进行中的窗口**——`playAt` 在取链前就把 `currentSong` 切成新歌，而 `dispatchScript` 业务超时 10 s、换源还会逐个候选平台串行取链，窗口可达数十秒；期间底栏 / 通知 / MediaSession 宣称在播新歌，`onPlayerProgress` 却把旧歌进度一路写进新歌状态（真机现场：metadata「包容」+ BUFFERING + position 109 s→204 s 持续增长）。现改为 `EngineState.pendingSong` 表示待播曲目，只有 `publishResolvedSong()` 在 URL 交给 `player.play()` 前才把 `currentSong` 切到新歌；有旧歌在出声时取链窗口内 `currentSong`/进度/时长/队列/`playerStatus` 全部保持旧歌，底栏副行提示「正在准备《新歌》」。真机（PKJ110 / Android 16）复现闭环：在播「温柔」时点必然取链失败的旧 tx 收藏曲目，13 秒窗口内 MediaSession 始终「温柔」PLAYING、position 53 s→65 s 与实际音频同步，底栏「温柔 / 正在准备《无人知…》」；失败收敛后仍为「温柔 / 五月天 · SD」。取证 `test-results/adb/2026-12-15-miniplayer-mismatch/`。

## 1. 一句话说明

某首歌曲在当前平台取不到可播放地址时，自动去其它平台找同一首歌来播，用户不需要手动搜索。

## 2. 目标

- 主源取链失败（返回空 / 直链被拒）时，用「歌名 + 歌手 + 专辑 + 时长」在其余四个平台重新匹配同一首歌。
- 匹配结果按可信度排序后逐个尝试取链，任一成功即播放，并明确告知用户发生了换源。
- 播放过程中直链失效（403 / 过期）时，排除已失败的源再换一次。

## 3. 非目标（这次不做）

- 不做音质提升型换源（换源只求能播，不追求更高码率）。
- 不做用户手动指定「这首歌固定用某平台」的白名单（目前是自动排序）。
- 不换到 `CUSTOM`（用户脚本自定义 id）平台。
- 换源失败不继续无限重试，三层结束即置失败。

## 4. 用户可见行为

| 场景 | 表现 |
| --- | --- |
| 主源取链成功 | 直接播放，无提示 |
| 主源失败、换源成功 | 播放开始，Toast「已换源播放：<平台名>」 |
| 主源失败、换源也失败 | Toast「音源未能解析播放链接，请检查音源配置」，播放器停留原状态，底栏也回滚显示在播的上一首（不会把取链失败的歌冒充在播） |
| 取链/换源进行中（有旧歌在播） | 底栏与通知仍显示在播的旧歌、进度继续走，副行提示「正在准备《新歌》」；URL 交给播放器那一刻才切成新歌并从 0 开始计时 |
| 播放中途直链 403/过期 | 自动换源续播，Toast「已换源播放：<平台名>」；再失败则提示播放失败 |

换源是**静默降级**：封面、歌名、歌手仍显示原曲目信息，只有平台标签和 Toast 提示能看出换了源。

## 5. 数据与接口

- 入口：`SourceRepository.resolveAudioUrl(source, song, quality)` —— 主源返回空时内部调用 `toggleToOtherSource`。
- 显式换源：`SourceRepository.resolveFromOtherSource(song, quality, excluded: Set<String>)` —— 播放失败时由引擎调用，`excluded` 传入已失败的源。
- 匹配：`findOtherSources(song)` 对每个目标平台并发 `searchMusicResult("<歌名> <歌手>")`，每个平台用 `pickToggleCandidate` 只保留一条最匹配结果。
- 排序：`toggleMatchScore` 降序，同分按 `toggleSourcePriority`：`kw(0) → wy(1) → mg(2) → kg(3) → tx(4)`（酷我/网易官方通道实测最稳，酷狗/QQ 依赖第三方后端）。
- 打分规则：歌名归一化后相同 **+8**；时长差 ≤5 秒 **+4**；歌手归一化后相同 **+4**；专辑相同 **+2**。
- 候选缓存：`toggleCache`（每首歌一份平台候选列表），命中后不再重复搜索四个平台。

## 6. 实现要点

- **只换一次**：`toggleToOtherSource` 里 `if (result != null) return@withContext result` —— 任何平台取链成功就立刻返回，不会为了"更好的结果"继续尝试。
- **平台冷却**：同一平台连续 3 次取链失败 → 冷却 5 分钟，期间换源直接跳过（`isPlatformHealthy`），避免每次播放都等同一个坏通道超时。
- **排除机制**：播放失败后调用 `resolveFromOtherSource(..., excluded = setOf(当前源))`，保证不会再次拿到刚刚失效的那个直链。
- **免误判**：候选必须与原名有包含关系（`nameRelated`）或歌手一致（`singerRelated`），避免"同名不同歌"被当成同一首。
- **可关闭**：`enabledSources` 是平台白名单，用户关掉的平台不参与候选（与设置页的平台开关一致）。
- **日志可追溯**：每个平台搜到几条、匹配到哪首，都写入 `DebugLogStore`（tag `SOURCE`），提示标签取 `SourceType.displayName`。

## 7. 验收条件

- [ ] 关闭主源的可用通道（或用已失效直链的曲目），播放后能自动落到其它平台并提示「已换源播放：X」。
- [ ] Toast 里的平台名与实际出流的 host 一致。
- [ ] 同一首歌连续播放两次，第二次不再重复搜索四个平台（候选缓存生效）。
- [ ] 某平台连续失败 3 次后，5 分钟内的换源日志出现「换源跳过 X（近期连续取链失败）」。
- [ ] 用户关闭某平台开关后，候选里不再出现该平台。
- [ ] 播放中把网络切断，直链失效后不会死循环重试，最终给出失败提示且播放器可继续操作。
- [ ] 换源后进度条、歌词、通知标题仍显示原曲目信息，不出现空白。
- [x] 有旧歌在播时点另一首，取链/换源窗口内底栏、通知、MediaSession 均保持旧歌且进度同步增长，副行显示「正在准备《新歌》」；取链失败后仍停在旧歌。
- [x] 取链成功后新歌从 position 0 开始，界面与 MediaSession 同步切换（2026-12-15 真机：点「词不达意」后采样，切换前「至少还有你」PLAYING 18.9 s，切换后「词不达意」position 75 ms 起）。

## 8. 怎么测

**单元测试**：`SourceRepositoryTest.kt` 覆盖关闭的平台不参与候选、过滤后无可切换源、排除当前源、单候选直接返回、跳过不可用平台、按匹配分与平台优先级排序、按匹配/歌手/专辑/时长容忍度挑候选、开关全关时不换源等用例。
**取链窗口一致性**：`data/player/PlaybackResolveWindowTest.kt` 6 项（挂起的取链保持旧歌 / URL 到手才发布新歌 / 失败清 pending 且保持旧歌 / 首次播放从 IDLE 仍立即显示新歌 / 连点时旧请求不能改界面 / stop 清 pending），`PlaybackResolveFailureTest` 保留「取链失败回滚到在播曲目」的终点断言。

**真机步骤**

```bash
./gradlew testDebugUnitTest assembleDebug
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
```

1. 播放一首冷门/受限曲目（主源容易失链），观察 Toast 与出流 host。
2. `adb shell dumpsys media_session | grep metadata` 确认歌名歌手仍是原曲。
3. 用飞行模式打断播放 → 恢复网络 → 观察是否重新取链而不是直接失败。

**取证**：`logcat` 过滤 `[SOURCE] 换源搜索` / `换源跳过` / `已换源播放`。

## 9. 风险与回滚

- 换源依赖各平台搜索接口的稳定性；搜索接口降级会导致换源整体失效（此时只剩主源）。
- 同名不同版本（现场版 / remix）可能被误匹配，时长容差 ±5s 已尽量收敛，但无法彻底避免。
- 回滚：`resolveAudioUrl` 中注释掉 `toggleToOtherSource` 调用即可退回「只播主源」，不影响其它链路。
