# LX Music 接口契约对照与播放问题排查报告

日期：2026-12-01
分支：`develop/v1`
结论先行：**极光已按 LX 音源契约逐项对齐；当前酷狗等平台取链失败的直接原因是第三方音源服务返回 HTTP 429 限流，而非 app 代码缺陷。**

---

## 1. 关键事实纠正

上一轮报告曾判定"星海音源接口失效，酷狗在 LX 与极光都播不了"。本轮真机验证推翻该结论：

- LX Music 设置页显示勾选的正是 **裤佬 SVIP 音源 v3.0.0**（`👖裤佬SVIP音源(二改整合版)`），状态"初始化成功"。
- 极光激活的是同一份脚本（文件 `bd9c58f6-...js`）。
- 真机 LX 播放页显示歌曲"死结-姜蔓"进度 00:12/04:12，播放与时长正常。
- 因此同一音源在 LX 可用，问题在极光实现侧。

## 2. LX 音源运行契约（逐层检索所得）

| 层次 | 文件 | 关键机制 |
|---|---|---|
| 预载脚本 | `android/app/src/main/assets/script/user-api-preload.js` | `lx.on('request', handler)` 注册异步 handler；`lx.request(url, opts, cb)` 发网络请求；`lx.send('inited',...)` 声明平台/音质/能力；musicUrl 必须返回 `https?://` 字符串，lyric 返回 `{lyric,tlyric,rlyric}` |
| 请求配对 | `src/core/init/userApi/index.ts` | requestKey 配对 Promise，20s 超时；脚本 request → RN fetchData → response 回传 |
| 网络层 | `src/core/init/userApi/request.js` | 默认 `User-Agent: Mozilla/5.0 (Windows NT 10.0...) Chrome/69`；`Accept: application/json`；JSON body 二次 `JSON.stringify`；响应体 `JSON.parse` |
| 参数构造 | `src/utils/index.ts` `toOldMusicInfo` | 只写有值字段；`hash` 仅酷狗有；QQ 用 `strMediaMid/songId/albumMid`，咪咕用 `copyrightId` |
| 音质选择 | `src/core/music/utils.ts` `getPlayQuality` | 高音质不可用时按歌曲 `_qualitys` 从高到低回退 |
| 播放管理 | `src/core/player/player.ts` | URL/歌词并行加载；切源 `getOtherSource`；延迟重试（2-6s）；防竞态 `diffCurrentMusicInfo` |
| 持久化 | `src/core/music/online.ts` | `saveMusicUrl`/`getStoreMusicUrl`、`saveLyric`/`getStoreLyric` 缓存 |
| 原生引擎 | `android/.../userApi/QuickJS.java` | `com.whl.quickjs.android` + `__lx_native__` 同步调用 |

## 3. 极光已实施的对齐修复

1. **musicInfo 构造**（`buildMusicInfo`）：只写非空字段；`hash` 仅酷狗输出；补 `types`/`_types`/`img`/`albumId`/`strMediaMid`/`copyrightId`。根因：音源脚本用 `hash ?? songmid ?? id` 取主键，空串会使 `??` 不回退。
2. **HTTP 层**（`httpRequest`）：加默认浏览器 UA 与 Accept（脚本 UA 优先覆盖）；JSON body 按 LX 二次序列化；响应体合法 JSON 解析为对象后交给脚本。
3. **音质降级**（`qualityCandidates`）：hires→flac→320k→128k，按歌曲 `qualityHashes` 取交集，始终保留 128k 兜底。
4. **持久化 URL 缓存**：新增 `aurora_url_cache`，24h TTL，对齐 LX `saveMusicUrl`，接口限流时可直接读缓存播放。
5. Promise await、歌词接入、时长归一化、详情页等前序修复保持。

## 4. 真机决定性证据（logcat）

```
AURORA_HTTP: 429 https://api.music.lerd.dpdns.org/kg -> {"type":"https://developers.cloudflare.com/...429..."}
AURORA_HTTP: 429 https://zrcdy.dpdns.org/lx/api/?source=kg... -> {"msg":"未授权用户每日上限 10000 次，今日已用完..."}
AURORA_ERR: musicUrl: 所有接口均失败: 酷狗安妮: ...; 星海后端: undefined; 星海后端(备): 未授权用户每日上限...
```

- 脚本本身**执行正常**、参数正确（songmid/mainHash 均为正确 hash）、Promise 等待正常。
- 失败发生在脚本向第三方后端取链时，被 **HTTP 429 限流**。
- 由 curl 独立验证：安妮接口 `error code: 1027` / Cloudflare 429；星海备用域 429。
- 推断 LX 之所以此刻能播，是命中了历史 `saveMusicUrl` 缓存（外网 IP 配额对两 App 共享）。

## 5. 验证结果

- 单测 78 项全过，`assembleDebug` 成功。
- 真机网易：播放正常（暂停图标）、时长 03:23 正确、双语歌词高亮正常（`06_wy_verify.png`、`07_wy_lyric.png`）。
- 真机酷狗：音质降级链正确触发（flac→320k→128k），但各音质取链均被第三方 429 拒绝。

## 6. 可选后续方案

1. 等待第三方音源每日配额重置（次日）后重试。
2. 更换网络出口 IP（限流按 IP 计）。
3. 在音源脚本配置里申请/填入密钥（星海提示的 `yy1.zddyr.top/auth/dashboard.php`），走授权通道。
4. 换用带内置直链的音源或为酷狗/QQ/咪咕实现不依赖第三方的直链解析（公开接口实测均需签名，成本高）。
5. 播放已在 LX 缓存过的歌曲——但两 App 缓存不互通，需极光自身先成功缓存一次。

## 7. 截图索引

- `lx_00_home.png`：LX 正在播放"死结"，时长正常。
- `lx_02_back2.png`：LX 设置页勾选裤佬音源 v3.0.0，初始化成功。
- `03_kg_after_quality.png` ~ `05_kg_ua.png`：极光酷狗播放状态演进。
- `06_wy_verify.png`、`07_wy_lyric.png`：极光网易播放与歌词正常。
