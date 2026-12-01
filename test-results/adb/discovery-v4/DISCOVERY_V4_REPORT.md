# 发现页与歌单详情优化报告（v4）

- 分支：`develop/v1`
- 设备：23116PN5BC（1080x2400，Android 真机 ADB）
- 单元测试：`./gradlew testDebugUnitTest` → **76 项通过，0 失败**
- 构建：`./gradlew assembleDebug` → 成功

## 1. 发现页歌单尺寸与等高

| 项 | 调整前 | 调整后 |
| --- | --- | --- |
| 列数 | 2 列 | **3 列** |
| 单卡宽度 | 约 195dp | 约 121dp |
| 卡片高度 | 由标题行数决定，行内不等高 | **固定**（封面 1:1 + 标题 2 行 32dp + 简介 1 行 16dp） |

实现要点：

- `LeaderboardScreen.kt` 使用 `GridCells.Fixed(3)`，水平间距 10dp、垂直间距 18dp。
- 标题固定 `height(32.dp)` + `maxLines=2`，简介固定 `height(16.dp)` + `maxLines=1`，因此同一行卡片底边严格对齐。
- 播放量改为封面底部渐变浮层（`▶ 247万`），减少文字行数占用。

截图：`grid_final.png`、`mg_grid.png`。

## 2. 发现页点击进入详情页

### 2.1 根因

- 只有酷我、网易实现了歌单详情；酷狗 / QQ / 咪咕 直接返回"暂未接入歌单详情接口"。
- 酷我旧接口 `kuwo.cn/api/www/playlist/playListInfo` 已返回 `{"success":false,"message":"The request is illegal!"}`（需要 csrf），所以酷我卡片也打不开。
- 失败信息只渲染在"打开歌单"弹窗内，卡片入口失败时没有任何提示，表现为"点了没反应"。

### 2.2 修复

| 平台 | 接口 | 结果 |
| --- | --- | --- |
| 酷我 | `nplserver.kuwo.cn/pl.svc?op=getlistinfo`（PC 端公开接口） | 标题/简介/封面/播放量/歌曲全部可用 |
| 酷狗 | `mobilecdn.kugou.com/api/v3/special/song`（`filename` 拆「歌手 - 歌名」） | 歌曲可用，标题/封面/简介由卡片 seed 兜底 |
| QQ 音乐 | `c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg` | 标题/封面/简介/播放量/歌曲全部可用 |
| 网易云 | eapi `/api/v3/playlist/detail`（保持原有） | 正常 |
| 咪咕 | `MIGUM3.0/resource/playlist/v2.0` + `playlist/song/v2.0` 分页 | 标题/封面/简介/播放量/歌曲全部可用 |

配套改动：

- 链接 ID 解析覆盖五平台：`playlist_detail/{id}`、`single/{id}.html`、`playlist/{id}`、`?id=` 等。
- 点击卡片立即弹出阻塞式"正在打开 XX 歌单…"提示；失败通过 Toast 提示（不再静默）。
- 简介中的 HTML 实体（`&amp;`、`&#10;`、`<br>`）统一解码。

### 2.3 真机验证

| 平台 | 歌单 | 歌曲数 | 截图 |
| --- | --- | --- | --- |
| 酷我 | 原来情绪上头了，连听歌也会哭啊 | 200 | `kw_detail.png` |
| 酷狗 | 经典怀旧老歌400首｜捕捉8090的青春旧时光 | 237 | `kg_detail2.png` |
| QQ 音乐 | 90后回忆 \| MP3时代的流行歌曲 | 511 | `tx_detail.png` |
| 网易云 | 倾吐隐秘情绪｜百位 R&B 歌手精选 | 10 | `wy_detail2.png` |
| 咪咕 | 【经典老歌】岁月匆匆，旋律如酒 | 57 | `mg_detail2.png` |

链接入口回归：`https://music.163.com/m/playlist?id=17811079424...` → 「摇滚是生命的特效药」10 首（`link_open.png`）。

## 3. 详情页 UI 重做

不再照搬 LX 的三按钮横排，改为极光自有视觉：

- 固定顶部栏：返回箭头 + 「歌单详情」+ 右侧平台名，滚动时始终可用。
- Hero 区：居中方封面 168dp（20dp 圆角 + 0.5dp 描边），封面右下播放量浮层。
- 标题居中 18sp 粗体（最多 2 行），元信息为「平台 · N 首 · 时长」。
- 简介放入玻璃质感卡片（圆角 14dp + 描边），最多 3 行。
- 操作区：46dp 胶囊「播放全部」主按钮 + 圆形收藏按钮（已收藏时高亮描边与实心爱心）。
- 歌曲列表：序号 / 当前播放波形图标、歌名（当前播放橙色高亮）、音质徽标 + 歌手、时长、爱心；行间 0.6dp 细分隔线。
- 底部迷你播放器浮层，列表预留 96dp 底部内边距。

交互验证：播放全部（`wy_play_all.png` 首曲高亮 + 迷你播放器）、点击第 3 行从该曲播放（`wy_row_play.png`）、收藏全部（`wy_collect.png` Toast「已收藏 10 首歌曲到我喜欢」+ 爱心变橙）、顶部返回与系统返回均回到发现页（`after_back.png`）。

## 4. 回归结论

- 五平台卡片点击全部可进入详情页，加载中有提示、失败有 Toast。
- 三列网格等高、无文字裁切；详情页滚动、播放、收藏、返回均正常。
- 全程无 `FATAL` / `AndroidRuntime` 崩溃日志。
