# 14 · 播放器专辑封面

> **状态**：已实现
> **负责人**：oliverbroken
> **关联**：Issue #IL1F0M / 功能分支 `feature/v1.0.0-player-album-cover`
> **最后验证**：2026-12-11，OPPO PKJ110 / Android 16 —— 黑胶盘心封面由 90dp 放大到 200dp（占 260dp 盘面的 77%），封面/盘面比从 34.5% 提升到 76.9%，纹路环带收窄到外侧 30dp；无封面时回落渐变盘心无空洞，自转、切歌、歌词切换动画与放大前一致（IL1ZD0，取证 `test-results/adb/2026-12-11-issues/IL1ZD0-fullplayer-before.png`、`IL1ZD0-fullplayer-after.png`、`IL1ZD0-lyrics-toggle.png`）。此前 2026-12-10，OPPO PKJ110（Android 16 / API 36，1080×2376）真机通过：底部播放栏圆盘显示当前曲真实封面，切歌（青花瓷 → 发如雪 → 蒲公英的约定 → 兰亭序）时圆盘与标题同步更换；全屏播放器黑胶盘心为同一封面，暂停冻结、续播继续旋转（取证 `test-results/adb/2026-12-10-issues/` 与第 8 节）

## 1. 一句话说明

播放页的黑胶盘心与底部播放栏的圆盘不再是纯色占位，而是这首歌真实的专辑封面。

## 2. 目标

- 全屏播放页：黑胶唱片中心那圈渐变蓝换成专辑封面，随唱片一起旋转，唱臂、纹路、唱针等既有视觉全部保留。
- 底部播放栏：42dp 圆盘显示专辑封面，播放时缓慢旋转，暂停时停在当前角度。
- 在线搜索、榜单、歌单、收藏、已下载曲目统一走同一套取图逻辑，不再出现「有的页面有封面、播放页却是色块」的割裂。
- 拿不到封面时保持原有的渐变占位与流光效果，不出现空白方块。

## 3. 非目标（这次不做）

- 不改通知栏 / 锁屏媒体卡片的封面（受 MediaSession 元数据限制，另行评估）。
- 不做封面模糊背景、取色联动主题、动态封面（GIF / 视频封面）。
- 不引入图片加载第三方库（沿用仓库自研的 `CoverLoader`）。
- 不改动列表行封面（搜索结果、歌单详情原有 50dp 缩略图逻辑不变）。

## 4. 用户可见行为

| 步骤 | 用户操作 | 期望结果 |
| --- | --- | --- |
| 1 | 播放任意一首有封面的在线歌曲 | 底部播放栏圆盘显示该曲专辑封面，播放时缓慢旋转 |
| 2 | 点击底部播放栏展开播放页 | 黑胶唱片盘心显示同一张封面，随唱片一起转动 |
| 3 | 暂停播放 | 唱片与底栏圆盘停在当前角度，不回弹到 0°，恢复播放从该角度继续 |
| 4 | 切换到下一首（有封面） | 封面随歌曲切换淡入更新，无残留上一首的图 |
| 5 | 播放一首平台未给封面的曲目 | 盘心与底栏回退到原有渐变占位，不出现空白或碎裂图片 |
| 6 | 播放已下载到本地的曲目 | 优先显示音频文件内嵌封面，离线也能看到图 |
| 7 | 弱网或封面域名不可达 | 加载失败静默回退占位，不弹错误、不阻塞播放 |

异常与边界：

- **无封面**：`picUrl` 为空、本地文件也没有内嵌图 → 占位（渐变盘心 + 强调色圆点）。
- **封面域名拒绝直链**：仍按平台补 `Referer` / `User-Agent`；升清地址 404 时自动回退到原始地址重试一次。
- **本地文件被删除**：播放侧已有「标记需重下」逻辑，封面侧只会拿到 null，走占位。
- **纯本地播放 `playUrl` 为 http 直链**：不会被当作本地文件去读内嵌封面（避免无谓的 MediaMetadataRetriever 调用）。

## 5. 数据与接口

- 数据来源：`SongItem.picUrl`（平台专辑图地址）、`SongItem.playUrl`（本地播放时为 `content://` 或 `file://`）、音频文件内嵌封面（`MediaMetadataRetriever.embeddedPicture`）。
- 无新增字段、无持久化格式变更、无需数据迁移。`picUrl` 原本就在 `SongItem` 里，本次只是把它渲染出来。
- 封面地址升清规则（`CoverUrlScaler`）：

| 平台 | 原始形态 | 升清方式 |
| --- | --- | --- |
| 酷我 | `https://img1.kuwo.cn/star/albumcover/120/s4s15/...jpg` | 路径中的纯数字尺寸段替换为目标档位（120/300/500/800） |
| 网易云 | `.../109951163574856190.jpg?param=200y200` | `param` 改写为 `{tier}y{tier}`，已存在则覆盖不重复追加 |
| QQ 音乐 | `.../T002R300x300M000<mid>.jpg` | `R{宽}x{高}` 替换为目标档位 |
| 其他 / 脚本自带 `{size}` | `.../cover_{size}.jpg` | 占位符替换为像素档位 |

## 6. 实现要点

- 分层落位：
  - `domain/media/CoverSourceResolver.kt`：纯 Kotlin 决策——本地播放优先读内嵌封面，在线只认 `picUrl`；纯函数，可在 JVM 单测直接跑。
  - `domain/media/CoverUrlScaler.kt`：纯 Kotlin 地址升清，含尺寸档位吸附与幂等保证。
  - `data/image/CoverLoader.kt`：唯一接触网络与 `MediaMetadataRetriever` 的地方（从 `ui/screens/download/` 上移，符合「data 层才能碰外部世界」的分层约束）。带 LruCache（8MB，按像素计费）、单张图片按目标尺寸降采样。
  - `ui/player/AlbumCoverArt.kt`：Composable，`produceState` 拉 bitmap + 交叉淡入，失败走 fallback 插槽。
  - `ui/player/RecordRotation.kt`：唱片/圆盘旋转状态，暂停冻结角度而非归零（底栏圆盘直连；全屏唱片经 `rememberVinylSpinDegrees(isPlaying)` 提到切换容器，角度跨歌词 ↔ 封面延续）。
- 关键变化：
  - `VinylHeroView` 新增 `coverSong: SongItem?` 参数，盘心由渐变方块 + 主轴孔改为封面 + 主轴孔；无封面时保留原渐变。
  - `MiniPlayerIsland` 42dp 圆盘由「渐变盘面 + 强调色圆点」改为封面；无封面保留原样式。
  - `VinylHeroView` 不再自带旋转状态：全屏唱片改吃父级传入的 `spinDegrees`（`rememberVinylSpinDegrees(isPlaying)`，合入 10 后统一），保证「歌词 → 封面」回来时角度不丢，暂停/恢复也同样冻结与续转。
  - 旋转实现从 `rememberInfiniteTransition` 改为 `Animatable` 递进循环，暂停时取消协程即冻结角度。
- 与其他模块的交互：仅读 `PlaybackUiState.currentSong`，不新增 Intent，不改变播放链路。

## 7. 验收条件

- [ ] 在线歌曲（有 `picUrl`）：底栏 42dp 圆盘与播放页盘心都显示该封面，无占位色残留。
- [ ] 暂停后封面停在当前角度，恢复播放从该角度继续，不跳变。
- [ ] 切歌时封面更新，且不出现上一首的图残留。
- [ ] 无封面的曲目：底栏与盘心都保持原渐变占位，不留空白框。
- [ ] 已下载曲目本地播放（断网）仍能看到内嵌封面。
- [ ] 封面在 310dp 唱片上不糊：酷我 120px 缩略图被升清到 500px 以上。
- [ ] 弱网/域名不可达时不崩、不弹错、播放不受影响。
- [ ] 车机 / 电视分栏布局（`PlayerLayout.SPLIT`）下盘心封面同比例缩放，不裁切。

## 8. 怎么测

**单元测试**

- `app/src/test/java/cn/toside/music/nativeapp/domain/media/CoverSourceResolverTest.kt`：在线/本地/空白 `picUrl`、`content://` 与 `file://`、http 直链不当本地文件。
- `app/src/test/java/cn/toside/music/nativeapp/domain/media/CoverUrlScalerTest.kt`：酷我/网易/QQ 三种升清、未知域名原样、`{size}` 占位符、档位吸附、幂等。

**真机步骤**

```bash
./gradlew testDebugUnitTest assembleDebug
adb -s <serial> install -r -t app/build/outputs/apk/mobile/debug/app-mobile-debug.apk
```

1. 搜索「红豆」并播放 → 观察底栏圆盘出现封面且旋转。
2. 点击底栏展开播放页 → 观察盘心封面与唱片同步旋转。
3. 暂停 → 观察角度停住；恢复播放 → 从该角度继续。
4. 点击「下一首」→ 观察封面切换无残留。
5. 播放一首无封面曲目（见 `docs/runbooks/device-test.md` 的已知数据依赖）→ 观察占位。
6. 打开下载管理，播放一首已完成的下载曲目并开启飞行模式 → 观察内嵌封面。

**取证**：`logcat -s CoverLoader`（失败时打印 `封面请求失败 <code>：<url>`）、截图归档到 `test-results/adb/<日期>/cover/`。

## 9. 风险与回滚

- **已知风险**：
  - 封面升清依赖平台 URL 结构，平台改版后可能失效；失败会回退原地址，最坏结果只是图糊，不影响播放。
  - 每张封面在打开播放页时最多一次网络请求（命中 LruCache 后不再请求）；弱网下先显示占位再淡入。
  - 旋转的 `Animatable` 循环在 Composable 离开组合时随协程取消，无常驻动画泄漏。
- **回滚方式**：`VinylHeroView` 与 `MiniPlayerIsland` 的 `coverSong` 传 `null` 即退回本次改动前的纯占位表现；或整提交回退，不影响播放与下载链路。
