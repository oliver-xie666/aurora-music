# 发现页对齐 LX 第一排序 + 下拉换一批

- 日期：2026-12-01 22:20 – 22:45
- 设备：23116PN5BC（Android 真机）
- 构建：`assembleDebug` 成功；单测 **78 项通过**

## 一、发现页排序改为 LX 的「第一项」

LX Music Mobile 每个平台的排序定义在 `src/utils/musicSdk/<source>/songList.js` 的 `sortList`，
UI 默认选中第一项、标签为空（「默认」）。极光此前用的接口与它对不上：

| 平台 | LX 第一项 | LX 实际接口 | 极光旧接口 | 处理 |
| --- | --- | --- | --- | --- |
| 酷我 | 最新 | `getRcmPlayList?order=new` | 同 | 保持 |
| 酷狗 | 推荐 | `yueku/v9/special/getSpecial?t=5` | `tag/specialList`（分类页） | 已换 |
| QQ | 推荐 | `PlaylistSquare/GetRecommendWhole` | `get_hot_recommend` | 已换 |
| 网易 | 最热 | `api/playlist/list?cat=全部&order=hot` | `playlist/highquality/list`（精品） | 已换 |
| 咪咕 | 推荐 | `playlist-square-recommend` | 同 | 保持 |

网易用 `api/playlist/list` 而非 LX 的 `weapi/playlist/list`：前者不需要 weapi 加密，
返回结构与字段（`playlists[].name / id / coverImgUrl / playCount / description`）完全够用，
省掉一整套 AES+RSA 移植。实测第一条与 LX 网易首页一致。

酷狗 `getSpecial` 的封面模板带 `{size}` 占位，沿用原有 `replace("{size}", "400")`；
播放量是「1723.1万」这类字符串，新增 `parseChineseCount` 转数值。

## 二、下拉刷新改成「换一批」

旧实现下拉只是重复请求同一页，而各平台第一页推荐位是固定列表，所以内容永远一样，
看起来像「没刷新」。

现在 `PlaybackViewModel.discoveryPage` 随每次下拉 +1（1→5 循环），`fetchAllPlatformPlaylists(page)`
把页码透传到各平台接口（`pn` / `p` / `FeedReq.From` / `offset` / `pageNo`）。

真机验证：酷狗 tab 下拉后，第一屏从「新一天快乐依旧 / 想剪下一米阳光 / 韩语叮咚」整屏换成
「那些陪着你长大的动… / 琏波影像·古典音… / 对韵歌」。

## 三、顺带补的排障能力

`QuickJsSourceEngine`：
- 进程内 `CookieJar`（与 RN fetch 一致，跨请求保留 Cookie）；
- 非 2xx 时记录 `host + HTTP 码 + 响应前 160 字`；
- 网络层失败记录异常类型与 message。

正是靠这两条日志才看清：`api.music.lerd.dpdns.org` 返回的是 Cloudflare **Error 1027**，
而不是脚本自己报的「code:undefined」。
