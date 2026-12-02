# 五平台播放全链路验证报告

- 日期：2026-12-01 21:15 – 21:45
- 设备：23116PN5BC（Android 真机，1080×2400）
- 音源：👖裤佬SVIP音源(二改整合版) v3.0.0（providers: wy / tx / kw / kg / mg）
- 构建：`assembleDebug` 成功；单测 **78 项通过，0 失败**
- 截图目录：`test-results/adb/verify-all/`

## 一、验证结果总览

| 平台 | 播放 | 时长 | 歌词 | 结论 | 证据 |
| --- | --- | --- | --- | --- | --- |
| 酷狗 KG | 正常（flac 直链） | 2026-12-01 04:23 正确 | 47 行，逐行高亮 | 通过 | `kg_03_playing.png` / `kg_05_lyric.png` |
| 网易 WY | 正常（完整 FLAC） | 03:23 正确（此前为 00:30 试听） | 51 行双语 | 通过 | `wy_04_lyric.png` |
| 酷我 KW | 正常（flac，不再取加密档） | 04:40 正确（此前 02:40 且解码报错） | 56 行 | 通过 | `kw_07_lyric.png` |
| 咪咕 MG | 正常（128k MP3） | 04:53 正确 | 43 行 | 通过 | `mg_02_lyric.png` |
| QQ TX | 免费曲正常 | 03:51 正确 | 67 行 | 通过（VIP 曲受限） | `tx_05_player.png` / `tx_06_lyric.png` |

切歌：媒体键下一首 → 解析、准备、时长、歌词链路均正常（`璨然（Shine on）` 02:03；该曲网易接口返回 `pureMusic:true`，故无歌词，属正确表现）。

## 二、本轮定位并修复的问题

### 1. 音源脚本的接口回退链被 JS 异常打断（系统性根因）

**现象**：同一脚本在 LX 能逐个接口回退，在极光里第一个接口失败就整体失败。

**证据**（logcat）：
```
[SOURCE] 脚本请求异常：musicUrl QuickJsException: Error: ChKSz未配置apikey
```
只报了第一个接口的错误，后面的 GD Studio / c.wwwweb.top / 星海后端从未执行。

**原因**：`lx.__dispatch` 声明为 `async` 并直接返回 Promise，宿主 `evaluate()` 拿到未决对象；
脚本内某个 provider 抛错时，异常以「消费者异常」形式污染 JS 上下文，在下一次 `evaluate`
时抛出，从而跳过脚本自身的 `try/catch` 回退循环。

**修复**（`QuickJsSourceEngine.kt`）：
- `lx.__dispatch` 改为同步函数、返回 `undefined`，内部用 `.then/.catch` 串接，异常只经
  `nativeBridge.onResolve({__error})` 回传。
- `dispatchScript` 中 `evaluate` 改为 `runCatching`，抛异常仅记录，仍等待 `onResolve`。

**验证**：修复后 QQ 一次请求完整跑完四个 provider 并汇总错误：
```
脚本请求失败：musicUrl 所有接口均失败: ChKSz QQ: ChKSz未配置apikey;
vkeys QQ: 系统运行错误！; 星海后端: 该音源仅对认证用户开放…; 星海后端(备): 每日上限已用完…
```

### 2. 酷我取到加密容器 `.mflac`，MediaPlayer 解码失败

**现象**：酷我切歌后时长跳到 02:40（歌单显示 03:30），播放中途
`MediaPlayer onError what=1 extra=-1004`，随后自动跳歌。

**根因**：`q=hires` 返回酷我加密 `.mflac`（`car-lv.kuwo.cn/.../xxx.mflac`），普通播放器无法解码。
实测同一接口：`hires`→`.mflac`（加密）、`flac`→`.flac`、`320k/128k`→`.mp3`。

**修复**（`SourceRepository.kt`）：
- `qualityCandidates` 对 `kw` 剔除 `hires`/`flac24bit`，最高取无损 flac。
- 新增 `isUndecodableUrl()`：命中 `.mflac/.mgg/.mmp3`（含代理 url 参数内嵌地址）即跳过该音质档；
  缓存读取同样过滤，避免脏链接复用。
- URL 缓存增加 `cache_version`，结构变更后旧链接整体失效。

### 3. 网易落到 30 秒试听直链

**现象**：网易歌曲 duration 恒为 30024ms（00:30）。

**根因**：取链顺序为「脚本 → 内置直链 → 星海后端」，而内置直链
`music.163.com/song/media/outer/url` 对 VIP 歌曲只给 30 秒试听，且抢先命中，
星海后端永远轮不到。

**修复**：顺序调整为「脚本 → 星海后端 → 内置直链」，内置直链降为最后兜底。

### 4. 酷我歌词接口失效

- `antiserver.kuwo.cn/anti.s` 恒返回 `failed`（且被 `getJson` 当 JSON 解析必抛异常）。
- 改用 `m.kuwo.cn/newh5/singles/songinfoandlrc`（返回 `lrclist`，`time` 为秒浮点）并自行拼 LRC；
  该接口随后被限流（全量 301），因此再加跨平台兜底。

### 5. 歌词跨平台兜底（覆盖所有平台）

平台自有歌词接口普遍不稳定（酷我被限流、咪咕路由失效、脚本 `lyric` 恒返回空），
新增：平台接口失败时统一走 **酷狗歌词库**（`lyrics.kugou.com` 搜索 + 下载），
按「歌手 - 歌名」匹配，并对全角括号等特殊字符做关键词变体重试（如 `en（王翊恩）`
直接搜不到，去掉括号后 `en` 可命中 11 条）。

### 6. QQ 官方 vkey 直链兜底

新增 `resolveTxVkeyUrl()`：调用官方 `u.y.qq.com/cgi-bin/musicu.fcg`
（`vkey.GetVkeyServer / CgiGetVkey`）换取 purl，无需登录即可播免费曲；
VIP/版权受限曲返回空 purl 时记日志并返回 null。

### 7. 播放准备超时保护

`NativeAudioPlayer` 增加 25 秒准备超时：音频流长时间不返回数据时报
「音频流加载超时，请重试或切换音源」，避免界面永久停在加载中。

## 三、外部限制（非应用缺陷）

| 项目 | 说明 |
| --- | --- |
| QQ VIP 曲 | 音源四方接口均要求认证：ChKSz 未配 apikey、vkeys 部分曲 503、星海主域「仅对认证用户开放」、备域每日配额用完。极光内置 vkey 仅覆盖免费曲。 |
| 酷我歌词接口 | `m.kuwo.cn` 全量限流（同为 21:15 可用的 id 在 21:34 已 301），已由酷狗歌词库兜底。 |
| 咪咕歌词接口 | `MIGUM3.0/.../resourcejson/lyric` 返回「路由请求不支持」，旧 `music.migu.cn/v3` 301。 |
| 纯音乐 | 部分曲目网易接口明确返回 `pureMusic:true`，界面显示「纯音乐，请欣赏」为正确表现。 |

## 四、结论

五平台的「解析 → 播放 → 时长 → 歌词 → 切歌」链路已在真机逐项验证通过；
酷狗/网易/酷我/咪咕全项正常，QQ 免费曲正常、VIP 曲受音源服务认证限制。
