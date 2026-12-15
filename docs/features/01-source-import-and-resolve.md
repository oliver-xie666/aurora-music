# 01 音源导入与取链

> **状态**：已实现
> **负责人**：项目作者
> **关联**：ADR-0001（QuickJS 音源引擎）、ADR-0002（prefs + JSON 持久化）
> **最后验证**：2026-12-04，OPPO PKJ110 / Android 16 —— 脚本加载、切源、取链、换源通过；**本地文件选择器完整路径未复验**（导入入口被系统中断），下次真机需补
> **补充（2026-12-08，Issue #IL1F18）**：设置页「清理缓存」改为清内存 + 磁盘 + 换源候选 + 平台健康度并回显条数，单测与 `assembleDebug` 通过。
> **补充（2026-12-10，Issue #IL1F18 真机闭环）**：PKJ110 / Android 16 上按钮下方显示「已缓存 62 条播放链接 · 清理后重新取链」，点击后 Toast「已清理 67 条播放链接缓存」，回显同步变为「暂无缓存的播放链接」，交互与清理均生效（取证 `test-results/adb/2026-12-10-issues/36-clear-cache-toast.png`）。
> **补充（2026-12-15，Issue #IL31K2）**：QQ 取链新增官方 vkey 原生兜底；收藏曲目的取链关键字段（songmid / hash / copyrightId / 各音质 hash）改为随 prefs 落盘。单测 + 双变体构建通过；2026-12-15 真机（PKJ110 / Android 16）验证 QQ 歌单列表与详情（617 首）解析正常、点首曲成功播放（MediaSession PLAYING，Toast「已换源播放：网易云」），取链失败→换源链路健康。取证 `test-results/adb/2026-12-15-issues/14-qq-play.png`。**边界**：历史收藏里纯数字 id、无 meta 的 tx 曲目仍取链失败，旧数据无法补 songmid；官方 vkey 兜底命中未在本轮单独取证。
> **补充（2026-12-15，切换音源初始化超时修复）**：修复「点启用后卡约 10 秒、随后报『音源初始化等待超时（10000ms）：脚本可能依赖未实现的宿主 API』」。根因是异步 inited 脚本要先拉远程配置，后端 429 时脚本不发 inited，而宿主 10s 上限短于脚本 HTTP 超时（默认 13s、最大 20s）且没有任何失败信号。改为 `SourceInitializationGate` 汇总 inited 与初始化 HTTP 失败、快速返回真实原因，`initTimeoutMs` 提到 25s，失败时清理新 runtime 的挂起请求并保留旧 runtime。2026-12-15 真机（PKJ110 / Android 16）复现并验证：切换「聚合API接口 (CF)」由 10s 干等变为约 2.8 秒提示「音源初始化请求失败：api.music.lerd.dpdns.org 返回 HTTP 429（后端限流或不可用）」，正常音源切换与 inited 事件照常成功。取证 `test-results/adb/2026-12-15-source-init-fix/`，排障见 `docs/runbooks/playback-troubleshoot.md` §7。

## 1. 一句话说明

用户可以导入一份 Aurora Music 格式的 JavaScript 音源，让 App 通过它去解析歌曲的真实播放地址。

## 2. 目标

- 支持两条导入路径：本地 `.js` 文件、HTTP(S) 在线订阅地址。
- 支持同时保存多个音源，随时切换激活、删除。
- 播放时由当前激活音源完成「取链」，即把 `SongItem` 换成可播放 URL。

## 3. 非目标（这次不做）

- 不做音源市场 / 脚本商店，不内置任何第三方脚本。
- 不支持多个音源同时生效（同一时刻只有一个激活音源）。
- 不做脚本沙箱审计与权限隔离；仅提示「请使用可信来源」（见 ADR-0001 后果）。
- 不内置平台级取链兜底：取链只走用户脚本。

## 4. 用户可见行为

| 步骤 | 用户操作 | 期望结果 |
| --- | --- | --- |
| 1 | 设置 → 自定义音源管理 → 本地 JS → 选文件 | 脚本执行成功 → Toast「本地脚本导入成功」，列表出现新条目并激活 |
| 2 | 粘贴订阅 URL → 在线导入 | Toast「音源加载成功: <名称>」，条目来源标记为「在线订阅」 |
| 3 | 点列表某项的「启用」 | Toast「已切换音源：<名称>」，该项显示「当前使用」 |
| 4 | 点「删除」 | 弹确认框「确定删除"<名称>"？删除后需要重新导入才能使用。」→ 删除文件与记录 |
| 5 | 播放任意在线歌曲 | 由脚本取链；失败时提示「音源未能解析播放链接，请检查音源配置」 |

异常与边界：
- 空文件 → Toast「脚本文件为空」；读取失败 → 「无法读取所选文件：<原因>」。
- 脚本没 emit `lx.EVENT_NAMES.inited` → 「脚本执行失败或未完成音源初始化」。
- 需要联网才发 inited 的脚本，若初始化请求失败（HTTP 429 / 5xx / 断连）→ 立即报「音源初始化请求失败：<host> 返回 HTTP <code>」或「连接失败（<原因>）」，不再干等超时；后端限流属上游问题，换音源即可。
- 初始化请求成功但脚本仍未发 inited → 「音源初始化等待超时（25000ms）：脚本未发送 inited 事件，初始化所需的网络请求可能失败或后端不可用」。
- 脚本执行成功但落盘失败 → 「音源已加载，但无法保存到本地管理列表」（本次仍可播，重启后丢失）。
- 订阅 URL 非 http/https → 「仅支持 HTTP/HTTPS URL」；非 2xx → 「HTTP 请求失败: 状态码 <code>」；空响应 → 「订阅返回内容为空」。
- 删除当前激活源后**不会自动激活**列表中的其它音源，需要用户手动启用。

## 5. 数据与接口

**存储**

| 内容 | 位置 |
| --- | --- |
| 脚本文件 | `<filesDir>/sources/<uuid>.js`（路径经 `canonicalFile` 校验，防目录穿越） |
| 已安装列表 | `SharedPreferences("aurora_source_prefs")` → `installed_sources`（JSON 数组：id / name / version / author / description / providers / origin / scriptFile / subscriptionUrl） |
| 当前激活 | 同 prefs → `active_source_id`、`subscription_url` |
| 遗留迁移 | 列表为空时把旧版 `filesDir/active_source.js` 复制进 `sources/` 并登记 |

**脚本契约（`lx` 对象）**

`lx.version`、`lx.env`（固定 `mobile`）、`lx.currentScriptInfo`、`lx.utils`（占位）、`lx.EVENT_NAMES`（`request` / `inited` / `updateAlert`）、`lx.on(event, handler)`、`lx.send(event, data)`、`lx.request(url, options, callback)`（返回取消函数）。

`lx.request` 支持的 options：`headers`、`method`（默认 GET）、`form`（对象 → x-www-form-urlencoded）、`body`（Content-Type 含 json 时按音源脚本语义二次 stringify）、`timeout`（钳制 1000–20000ms）。
响应对象在 音源脚本 基础上补：`statusCode`、`statusMessage`、`headers`、`body`（能被 JSONTokener 解析则给对象，否则给原文）、`url`（最终 URL）、`ok`。
全局还注入了 `window`/`globalThis`、`console.*`、`setTimeout/setInterval`（延时钳制 0–60s）。

**取链接口**

`SourceRepository.resolveAudioUrl(source, song, quality): String?` —— 失败返回 `null`，不抛业务异常。

## 6. 实现要点

- **一次只请求一个音质**：`pickQuality` 从 `song.meta.qualityHashes` 里挑，酷我 `hires`/`flac24bit` 强制降为 `flac`（返回 .mflac 加密容器）；无声明时按 `hires → flac → 320k → 192k → 128k` 取第一个可用。旧实现跑整条音质链，单曲能打出十几次上游请求，会烧穿音源日配额（代码注释已标注该原因）。
- **三层 URL 缓存**：内存 LRU 200 条（`LruMemoryCache`）；磁盘 `SharedPreferences("aurora_url_cache")`，值为 `{url, ts}`，TTL 24 小时，结构版本 `cache_version=2`（版本不符直接清空）。切源 / 删除源 / 清空激活源 / ViewModel 销毁只清内存（`clearMemoryCache`），磁盘链接留给下次启动命中；设置页「清理缓存」走 `clearCache`，内存 + 磁盘 + 换源候选（`toggleCache`）+ 平台健康度（`platformFailures`）一起清空，并在按钮下方回显条数、点击后 Toast 报出清理结果。
- **并发合并**：同 `source:id:quality` 的在途请求共享一个 `CompletableDeferred`，防连点与预取重复打上游。
- **降级**：非 hard reject（认证 / 配额 / 版权）才降一档到 `128k` 重试一次；hard reject 直接返回 null，避免二次烧额度。
- **不可播放直链过滤**：`.mflac` / `.mgg` / `.mmp3`（含 URL decode 后判断）视为不可用。
- **QQ 官方 vkey 兜底**：音源脚本的 QQ 后端依赖第三方代理（vkeys / ChKSz / 星海），限流或关停时会整段失败。脚本未取到链接时，用匿名 `guid=10000` 调官方 `vkey.GetVkeyServer`，从 `sip[0] + purl` 拼出直链；付费曲目返回 `result=104003`，如实留空并交给换源流程。兜底不写 URL 缓存（vkey 有时效）。解析规则见 `data/repository/QqVkeyResolver.kt`。
- **收藏曲目的取链字段**：`favorite_songs` 的 `meta` 段保存 `songmid` / `strMediaMid` / `albumId` / `hash` / `copyrightId` / `qualityHashes` / `declaredQualities`，旧版顶层 `qualities` 继续兼容；杀进程后从收藏再播无需重新搜索即可取链。
- **初始化门闩**：`SourceInitializationGate` 把「脚本发 inited」与「加载期间脚本发起的 HTTP 请求失败」汇成同一结果，`loadScript` 等待它而不是空等固定超时。失败信号让切换立刻带真实原因返回（不再等满 10s）；`initTimeoutMs = MAX_HTTP_TIMEOUT_MS + 5s` 保证慢但有效的异步初始化脚本有机会完成。失败/超时统一走 `failLoad()`：取消新 runtime 的挂起请求与定时器、关闭新 runtime、保留旧 runtime 与 `_isReady`，避免残留回调污染后续切换。回归用例 `SourceInitializationGateTest`。
- **日志脱敏**：`DebugLogStore` 保留 250 条，URL 重写为 `host/[路径参数已隐藏]`，`token/cookie/authorization/password/secret` 一律打码，整体截断 1200 字。

## 7. 验收条件

- [ ] 本地导入成功后出现一条「本地脚本」条目并自动成为当前音源。
- [ ] 杀进程重启后，已导入列表与当前激活音源都还在。
- [ ] 同一脚本重复导入会产生两条独立记录，互不覆盖。
- [ ] 点「启用」能在两个音源之间来回切换，切换后取链走新音源。
- [ ] 删除当前激活源后，播放会提示需要导入音源，不会崩溃。
- [ ] 订阅 URL 填 `ftp://...` 被拒绝，提示「仅支持 HTTP/HTTPS URL」。
- [ ] 同一首歌连续点两次播放，日志里只出现一次上游取链请求。
- [ ] 设置页「清理缓存」下方显示当前已缓存条数；点击后 Toast 报出清理条数，再点一次提示「暂无可清理的缓存」。
- [ ] 清理后再播同一首歌，日志出现新的上游取链请求（不再命中磁盘缓存）。

## 8. 怎么测

**单元测试**（`app/src/test/java/.../data/repository/SourceRepositoryTest.kt`、`data/engine/QuickJsSourceEngineTest.kt`、`data/engine/SourceInitializationGateTest.kt`）

- `importedScriptsAreKeptAsSeparatePackagesWhenContextIsAvailable`、`clearActiveSourceRemovesMetadataUrlAndCachedPlaybackUrls`
- `testResolveUrlCaching`（二次取链命中缓存，`loadScript` 后缓存失效）
- `clearCacheForcesNextResolveToMissDiskCache`（清理后二次取链必须重新打上游，覆盖 Issue #IL1F18）
- `cacheSizeCountsEntriesThatOnlySurviveOnDisk`、`clearCacheOnEmptyCacheLeavesNothingBehind`
- `importedUrlValidationAcceptsOnlyHttpAndHttps`、`testSubscriptionUrlEmptyByDefaultAndUpdatable`
- `scriptRequestAndPromiseHandlerResolveMusicUrl`、`initializationMayBeDeferredBySetTimeout`、`invalidScriptIsRejected`、`closeResetsReadyState`
- `SourceInitializationGateTest`（6 项）：inited 成功、HTTP 失败快速唤醒且不等满超时、无信号返回超时、先到先定、失败原因含 host 与状态码

**真机步骤**

```bash
./gradlew testDebugUnitTest assembleDebug
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
```

1. 设置 → 本地 JS → 选 `/sdcard/Download/WeiXin/裤佬SVIP音源(二改整合版) v3.0.0.js` → 看是否出现条目。
2. 播放一首在线歌曲 → `logcat` 应有 `[SOURCE] 已切换音源` 与 `[PLAYER] 开始加载音频流；host=...`。
3. 杀进程重开 → 列表与激活态保留。

## 9. 风险与回滚

- 脚本来自社区二改，返回值可能未解码（本轮真机已见歌手名含 `\u0026` 字面量），App 侧需要防御性清洗。
- `quickjs-kt` 仍是 alpha，升级需回归全部取链路径。
- 回滚：清空激活音源即可让 App 回到「只能浏览、不能播放」的安全态，不涉及数据迁移。
