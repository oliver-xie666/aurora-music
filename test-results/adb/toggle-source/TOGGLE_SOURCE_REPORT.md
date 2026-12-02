# 换源播放（Toggle Source）实现报告

日期：2026-12-01
结论：**用户判断正确 —— LX 确实会自动换源播放，极光此前没有这一层，这才是「同一音源 LX 能播、极光不能播」的真正原因。**

## 1. 之前的结论错在哪

上一轮把 LX 的正常播放归因为「URL 持久缓存」，这个解释不成立：缓存只能解释听过的歌，不能解释新歌单的新歌。

## 2. LX 真实机制（源码证据）

`src/core/music/online.ts`：

```ts
export const getMusicUrl = async({ musicInfo, quality, isRefresh, allowToggleSource = true, onToggleSource = () => {} }) => {
  const cachedUrl = await getStoreMusicUrl(musicInfo, targetQuality)
  if (cachedUrl && !isRefresh) return cachedUrl
  return handleGetOnlineMusicUrl({ musicInfo, quality, onToggleSource, isRefresh, allowToggleSource })
```

`src/core/music/utils.ts` → `handleGetOnlineMusicUrl`：

1. 先用**原平台**取链；
2. 失败且 `allowToggleSource` 为真（默认真）→ 调 `getOtherSource(musicInfo)`；
3. `getOtherSource` → `findMusic({name, singer, albumName, interval, source})`：**并发搜索其余 4 个平台**（每平台 limit 25），用「歌名 + 歌手 + 专辑 + 时长 ±5 秒」逐条严格匹配；
4. `getOnlineOtherSourceMusicUrl`：按匹配排序逐平台取链，每个平台只试一次，非限流错误就继续下一个；
5. 成功后 `onToggleSource(musicInfo)` 通知 UI 已换源，并把链接按**换源后的歌曲**另存缓存。

真机证据：LX 播酷狗歌单里的《错错错 - 五月天》，底部播放栏副标题变成「错错错 - 五月天 (May...」，时长 03:45（原曲 03:44）——播放的是另一个平台的同名版本。

## 3. 极光这次的改动

### 3.1 换源核心（`SourceRepository`）

| 方法 | 作用 |
|---|---|
| `findOtherSources(song)` | 并发搜索其余 4 个平台，每平台只保留 1 首最匹配的候选，按匹配度排序 |
| `pickToggleCandidate` | 移植 LX `findMusic` 三段匹配：歌名全等+歌手相符 → 歌手全等+歌名互含 → 专辑/歌手/歌名同时相符；时长 ±5 秒过滤；伴奏/live/remix 等版本标记必须一致 |
| `toggleMatchScore` | 排序权重：歌名 8 > 时长 4 = 歌手 4 > 专辑 2 |
| `toggleToOtherSource` | 逐候选取链，命中即返回并记录 `lastToggledSource` |
| `resolveFromOtherSource` | 播放失败专用：支持排除已失败平台 |

单次播放的请求量控制：原源 1 次 + 换源搜索 4 次（仅在原源失败时发生，且候选按 `song.source:song.id` 缓存）。

### 3.2 平台可用性排序与冷却

- 匹配度相同时，按实测可用性排序：酷我 > 网易 > 咪咕 > 酷狗 > QQ；
- 某平台连续 3 次取链失败 → 冷却 5 分钟，期间换源直接跳过（不再白等）。

### 3.3 播放失败也能换源（`PlaybackEngine`）

拿到直链却播不了（CDN 403、链接过期）时，`onPlayerError` 会排除当前平台再换一次源，只重试一次防止死循环。

### 3.4 播放器补齐请求头（`NativeAudioPlayer`）

按音频 host 自动补 `Referer`（QQ→y.qq.com、酷狗→kugou、酷我→kuwo、网易→music.163.com、咪咕→migu）与桌面 UA。QQ 的 `ws.stream.qqmusic.qq.com` 缺 Referer 会直接 403。

### 3.5 QQ 歌单详情修复

广场推荐返回的歌单在老接口上返回 `{"code":0,"subcode":4000,"msg":"check privacy error!"}`。按 LX 的做法回退到 `musicu.fcg` 的 `music.srfDissInfo.aiDissInfo / uniform_get_Dissinfo`（分页 200 首），公开歌单均可打开。

## 4. 真机验证（小米 23116PN5BC）

| 场景 | 结果 |
|---|---|
| QQ 歌单《一听就落泪！哪首是 emo 天花板》打开 | ✅ 389 首 |
| 播《关一下月亮 - 李雨霏》 | ✅ 原源 tx 失败 → **换源到酷我** → ready 293s 与歌单 04:53 一致 |
| 播《眼泪是最小的海 - 王樾安》 | ✅ 原源 QQ 直连成功 238s |
| 播《失重 - 许凯》《除名 - 漆琬林》 | ❌ 酷我/网易/咪咕曲库均无同名版（酷我搜「失重 许凯」只返回其他歌手同名曲），LX 同样无法换源 |
| 酷狗歌单《热爱105℃的你 - 阿肆》 | ✅ 原源直连 `fsandroid.tx.kugou.com` |
| 咪咕歌单《Head In The Clouds - Hayd》 | ✅ 原源直连 184s（与 03:04 一致） |
| 单元测试 | ✅ 83 项全过（新增 5 项换源匹配用例） |

## 5. 仍需说明

- 换源是**跨平台同名歌曲**，不是「同一个链接换条通道」。一首歌若其他平台没有，LX 与极光都播不了。
- 换源会多花 3–8 秒（4 个平台搜索 + 取链），命中后同歌后续播放走缓存。
- 界面上会提示「已换源播放：酷我音乐」，避免用户以为放错歌。
