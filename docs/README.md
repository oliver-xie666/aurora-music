# docs 索引

这里存放**给人看、也给 AI 读**的项目文档。规则只有一条：**代码里的行为必须在文档里能被验证，文档里的承诺必须在代码里能被找到。**

根目录的 [AGENTS.md](../AGENTS.md) 是硬约束（分支、提交、闸门、边界），本目录是它的"细节展开"。

## 新人 / 新 AI 上手路径（约 30 分钟）

1. [../README.md](../README.md) — 项目是什么、怎么构建
2. [../AGENTS.md](../AGENTS.md) — 什么能做什么不能做
3. [architecture.md](architecture.md) — 代码怎么分层、新文件放哪
4. [glossary.md](glossary.md) — 术语别搞混
5. [runbooks/device-test.md](runbooks/device-test.md) — 怎么在真机跑通
6. 挑一个 [features/](features/) 文档，对照对应代码读一遍

## 目录地图

| 目录 / 文件 | 放什么 | 什么时候写 |
| --- | --- | --- |
| `architecture.md` | 分层红线、模块依赖、关键数据流、存储位置 | 架构变动时同步更新 |
| `glossary.md` | 领域术语：音源、取链、换源、音质档… | 出现新概念就补 |
| `features/` | 每个功能一篇，编号递增 | **写代码之前或同一个 PR** |
| `adr/` | 架构决策记录，一件事一篇，编号递增 | 换库 / 跨层 / 改存储格式时 |
| `runbooks/` | 可照做的操作手册与排障树 | 每踩一个新坑就补 |
| `handoff/` | 阶段性结论、交接摘要 | 长任务收尾时 |
| `design/` | UI 交互规格与原型的既有资料 | 只在 UI 规范变化时更新 |
| `archive/` | 历史计划与过期文档，**不再维护** | 只归档，不新增 |

## 已实现功能（features 索引）

| 编号 | 文档 | 覆盖能力 |
| --- | --- | --- |
| 01 | [source-import-and-resolve.md](features/01-source-import-and-resolve.md) | 音源脚本导入（本地 / 订阅）、切换与删除、取链与 URL 缓存 |
| 02 | [discovery-and-playlist.md](features/02-discovery-and-playlist.md) | 五平台推荐歌单、歌单链接/ID 解析、搜索 |
| 03 | [background-playback.md](features/03-background-playback.md) | 前台服务、通知栏控制、MediaSession、切歌复用实例 |
| 04 | [cross-source-fallback.md](features/04-cross-source-fallback.md) | 主源失链时跨平台匹配换源、平台冷却、排除重试 |
| 05 | [song-download.md](features/05-song-download.md) | 下载队列、断点续传、换源重下、MediaStore 落盘、失败文案 |
| 06 | [playlist-multi-select.md](features/06-playlist-multi-select.md) | 歌单详情多选、全选/全不选、按选中批量下载 |
| 07 | [tvcar-product-flavor.md](features/07-tvcar-product-flavor.md) | tvcar 构建变体：独立包名、32 位 ABI、电视/车机可安装 |
| 08 | [tvcar-widescreen-ui.md](features/08-tvcar-widescreen-ui.md) | 响应式 UI：宽度档位 × 屏幕形状双轴判定，适配手机/平板/车机/电视 |
| 09 | [playback-state-config-change.md](features/09-playback-state-config-change.md) | 深色模式 / 字体缩放 / 语言等配置变更重建后，队列、当前曲目与播放状态延续；ViewModel 所有权红线 |
| 10 | [player-hero-transition.md](features/10-player-hero-transition.md) | 播放页封面 ↔ 歌词推拉过渡、容器高度恒定、歌词首帧定位、唱片角度接续 |
| 11 | [playlist-search.md](features/11-playlist-search.md) | 搜索页「单曲 / 歌单」分类切换、五平台歌单搜索、歌单卡片进详情 |
| 12 | [liked-songs-download-all.md](features/12-liked-songs-download-all.md) | 收藏曲目「下载全部」入队，音质交集与去重规则跟歌单页一致 |
| 13 | [mini-player-prev-next.md](features/13-mini-player-prev-next.md) | 底部胶囊栏常驻上一首 / 下一首，按播放模式切队列，不误触打开全屏 |
| 14 | [player-album-cover.md](features/14-player-album-cover.md) | 黑胶盘心与 42dp 胶囊圆盘显示专辑封面，统一取图、无图回落渐变占位 |
| 15 | [download-batch-actions.md](features/15-download-batch-actions.md) | 下载管理页批量模式：勾选、全选/全不选、批量下载（仅暂停/失败）、批量删除（需确认） |
| 16 | [favorite-playlist.md](features/16-favorite-playlist.md) | 「我的」页收藏曲目 / 收藏歌单双分类，详情页红心只收藏歌单本体、不含其歌曲 |
| 17 | [local-library.md](features/17-local-library.md) | 底部导航「本地」页：已下载的本地歌单按目录分组，散曲单独列出，支持本地队列播放 |
| 18 | [artist-search.md](features/18-artist-search.md) | 搜索页「歌手」分类：五平台歌手搜索、按热度排序、点击歌手名搜其歌曲 |
| 19 | [search-hot-charts.md](features/19-search-hot-charts.md) | 搜索页「热门榜单」：空关键词时展示平台热歌/新歌/飙升榜，站内展开并播放 |

## 命名规则

| 类型 | 格式 | 示例 |
| --- | --- | --- |
| 功能文档 | `features/NN-kebab-case.md`，两位编号，不复用 | `features/01-song-download.md` |
| 决策记录 | `adr/NNNN-kebab-case.md`，四位编号 | `adr/0002-quickjs-source-engine.md` |
| 操作手册 | `runbooks/<主题>.md`，主题即用途 | `runbooks/playback-troubleshoot.md` |
| 交接记录 | `handoff/YYYY-MM-DD-<topic>.md` | `handoff/2026-12-04-device-debug.md` |

编号只增不减。文档废弃时不要删文件，在开头标 `> 状态：已废弃（YYYY-MM-DD），替代文档：xxx` 并移入 `archive/`。

## 写作规则

- **短**：一篇文档解决一个问题。功能文档控制在 1-2 屏，ADR 控制在 1 屏。
- **可验证**：每个功能文档必须有「验收条件」和「怎么测」，写成能勾选、能复现的句子，而不是「体验流畅」。
- **写为什么**：结论后面跟一句原因。只说"用 ExoPlayer"没有价值，"因为切歌不重建实例、支持 content:// 与 OkHttp datasource"才有。
- **写非目标**：明确这次不做什么，防止后来人以为漏了。
- **相对链接**：文档之间引用一律用相对路径，禁止 `file:///C:/Users/...` 这类本机绝对路径。
- **标注状态**：每篇开头写 `> 状态：草案 / 已确认 / 已实现 / 已废弃`，AI 生成的内容默认是「草案」，必须有人确认后才能改成「已确认」。

## AI 协作约定

- AI 读文档的入口固定是 `AGENTS.md` → 本文件 → 与任务相关的那一篇，不需要通读全部。
- AI 产出新文档时先用 [features/00-template.md](features/00-template.md) 或 [adr/0000-template.md](adr/0000-template.md)。
- AI 不得凭空补全「未验证」的行为描述；不确定的地方写 `待验证` 并注明验证方式。
- 会话结束前，若产生了新的结论或踩坑，更新对应文档而不是只留在聊天记录里。
