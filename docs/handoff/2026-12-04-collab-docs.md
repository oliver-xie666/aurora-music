# 2026-12-04 协作规范落地

> 状态：已实现（第一批）
> 参与：项目作者 + AI

## 这次做了什么

1. 新增根目录 `AGENTS.md`：分支、提交、闸门、AI 边界与权限的唯一硬约束来源。
2. 新增 `docs/` 体系：`README.md`（索引与命名规则）、`architecture.md`、`glossary.md`、`features/00-template.md`、`adr/0000~0003`、`runbooks/device-test.md`、`runbooks/playback-troubleshoot.md`。
3. 旧文档归位（`git mv`，保留历史）：
   - `plan.md` → `docs/archive/plan-v1.md`（加归档说明，修掉 `file:///C:/Users/...` 绝对链接）
   - `ui.md` → `docs/design/ui.md`
   - `LX_MUSIC_MOBILE_UI_SPEC.md` → `docs/design/LX_MUSIC_MOBILE_UI_SPEC.md`
   - `ui_design_preview.html` → `docs/design/ui_design_preview.html`

## 关键决策

| 决策 | 结论 |
| --- | --- |
| AGENTS.md 厚度 | 精简硬约束（2 屏内），细节进 docs |
| 文档语言 | 中文正文，路径/命令/字段保持英文 |
| docs 结构 | hybrid：`features/NN-` 编号 + `adr/`、`runbooks/`、`handoff/` 分区 |
| 质量闸门 | 只用现有命令：`testDebugUnitTest` + `assembleDebug`，不引入 ktlint/detekt/CI |
| 额外内容 | 架构地图、ADR、真机 runbook、交接与术语，全部纳入首批 |

## 第二轮更新（同日）

- AGENTS.md 增补：§4 TDD（Red→Green→Refactor，含"禁止先实现后补测试"）、§2 分支统一为 `feature/v1.0.0-` / `bugfix/v1.0.0-` / `refactor/v1.0.0-`（AI 起名）、§5 闸门③「真机闭环」（改完必须真机验、循环修到通过、回归相邻路径）。
- 补 5 篇功能文档：01 音源导入与取链、02 歌单发现与详情解析、03 后台播放与通知、04 跨平台换源播放、05 歌曲下载与管理。
- ADR 按决策时间线重排：0001 QuickJS（11-30 初始）、0002 prefs+JSON（11-30 初始）、0003 Media3（12-02 替换 MediaPlayer）；全部交叉引用已同步。
- 事实纠正：`AudioPlayerStateMachine` 未接入生产（仅单测），无音频焦点管理；发现页首次加载实际请求 `page=2`（`refreshLeaderboard` 先自增）。已写入 02/03 与 architecture/glossary。

## 待办（下一步）

- [ ] 提交本次文档变更（`docs:` 前缀），PR 目标 `develop/v1`
- [x] 把已完成能力补成功能文档（01-05）
- [x] ADR 按时间线重排
- [ ] 修 `SourceRepository.decodeEntities` 缺 `\uXXXX` 反转义（详见 `runbooks/device-test.md` 第 8 节）
- [ ] 修发现页首屏 `page=2` 的页码偏移（`refreshLeaderboard` 的自增时机）
- [ ] 定性「歌词只解析出 2 行」是数据问题还是解析截断
- [ ] 视需要补 Gitee PR 模板（`.gitee/PULL_REQUEST_TEMPLATE.md`）与 `.editorconfig`

## 给接手者的提示

- 真机任务先读 `runbooks/device-test.md`：**不要**直接跑 `connectedDebugAndroidTest`，会清空应用数据。
- 想改存储格式，先看 ADR-0002 的「触发重议条件」，再决定要不要换 Room。
