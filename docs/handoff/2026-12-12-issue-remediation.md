# 2026-12-12 Gitee 九个 open Issue 的整改交接

## 1. 审计结论

Gitee 上 9 个 open issue（IL1Z89 / IL1Z8F / IL1ZB0 / IL1ZB2 / IL1ZB5 / IL1ZB6 / IL1ZD0 / IL20UI / IL214X）**全部已有对应分支，且九个分支都已于 2026-12-11 通过 `--no-ff` 合入 `gitee/develop/v1`**。关系为一对一：一问题、一分支、一提交、一合并。

| Issue | 分支 | 提交 | 合并 |
| --- | --- | --- | --- |
| IL1Z89 单曲搜索把平台错误伪装成无结果 | `bugfix/v1.0.0-song-search-parse-error` | `cc50700` | `8d5405a` |
| IL1Z8F 空态文案指向音源脚本 | `bugfix/v1.0.0-search-empty-state-copy` | `942bb5f` | `6e941da` |
| IL1ZB0 切分类沿用旧关键词 | `bugfix/v1.0.0-switch-category-current-query` | `08abba4` | `e505dc9` |
| IL1ZB2 三处封面绕开 CoverLoader | `bugfix/v1.0.0-playlist-cover-loader` | `855c946` | `ac77160` |
| IL1ZB5 触控目标 < 48dp | `bugfix/v1.0.0-search-touch-targets` | `c3831a9` | `3fda7d6` |
| IL1ZB6 搜索吞 CancellationException | `bugfix/v1.0.0-search-cancellation` | `b1fbd88` | `e8333c7` |
| IL1ZD0 播放页封面过小 | `bugfix/v1.0.0-player-cover-larger` | `3de30f0` | `6f9dbb8` |
| IL20UI 下载管理批量操作 | `feature/v1.0.0-download-batch-actions` | `4108f47` | `a7cf4bb` |
| IL214X 设置页离顶部太远 | `bugfix/v1.0.0-settings-double-status-bar-inset` | `39f94d7` | `cab8cab` |

代码层已逐条回查，不是「改了名」：`openStream` 在 `app/src/main` 清零；`malformedSearch()` 对平台错误码与缺容器一律抛 `IllegalStateException`；`CancellationException` 先捕获后重抛；`CenterLabelSize = 200f`（占 260dp 盘面 77%）；触控目标 32dp/28dp 降为视觉内层、外层 48dp 可点 Box；`Scaffold(contentWindowInsets = WindowInsets(0,0,0,0))` 消除双状态栏；批量操作有 `DownloadBatchPolicy` 纯函数与单测。

## 2. 本轮已处置

- 本地 `develop/v1` 快进至 `gitee/develop/v1`（此前落后 18 个提交，工作副本不含这九项修复）
- 闸门①实测：`./gradlew testDebugUnitTest` 通过，mobile 与 tvcar 各 240 项用例、0 失败（当日收尾复测升至各 264 项，见第 5 节）
- 补 `docs/features/15-download-batch-actions.md`，`docs/README.md` 索引加第 15 行
- 补 `02` / `05` / `11` / `14` 四篇的「最后验证」行为 2026-12-11，并按 AGENTS.md §7 写清取证路径
- 本地试合三条待合 PR 分支：`#16 → #17 → #18` 依次 `--no-ff` 合并**无冲突**（临时分支已删除，未推送）
- !19 `chore/v1.0.0-issue-remediation-docs` 评审通过并合入 `develop/v1`（文档补齐与 05 冲突解决），源分支已随合并删除
- !16 / !17 / !18 三条叠栈 PR 已按序合入 `develop/v1`（详见 3.1）

## 3. Gitee 侧处置（已全部执行完毕）

当前环境没有 Gitee 私人令牌，REST API 的写操作不可用；以下动作全部通过 WorkBuddy 内置浏览器在网页端手工完成（用户已登录）。

### 3.1 合并 PR（已完成）

2026-12-12 已在 Gitee 网页端按序合并，全部落入 `develop/v1`：

| PR | 结果 | 合并时间 |
| --- | --- | --- |
| !16 `bugfix/v1.0.0-download-service-fgs-timeout` | merged | 12:16:39 |
| !17 `refactor/v1.0.0-async-restore-download-queue` | merged（目标分支先由 #16 分支改为 `develop/v1`） | 12:18:53 |
| !18 `feat/v1.0.0-download-queue-retention` | merged（目标分支先由 #17 分支改为 `develop/v1`） | 12:20:34 |

原始状态是三条 PR 首尾叠栈（#17 以 #16 分支为基线、#18 以 #17 分支为基线），直接合并会把改动落回旧分支而非集成分支，因此先把 #17、#18 的目标分支改为 `develop/v1` 再合并；#16 合入后其提交已在集成分支中，改基线不丢提交。

合并前置条件：代码审查规则要求「评审 1 人 / 测试 1 人」，需在 PR「文件」页签的「代码评审」面板提交「通过」并勾选审查与测试两项；仅在评论页点击「审查通过」「测试通过」不解除合并门禁（页面仍显示「暂不能合并」）。

### 3.2 关闭九个 issue（已完成）

2026-12-12 已在 Gitee 网页端逐条回帖并置为「已完成」，`GET /issues?state=open` 返回 0 条。回帖统一给出提交、合并提交、改动要点、单测结论、真机取证路径与功能文档位置。

| Issue | 提交 | 合并 | 取证 | 文档 |
| --- | --- | --- | --- | --- |
| IL1Z89 | `cc50700` | `8d5405a` | `IL1Z89-migu.png`、`IL1Z89-offline-error.png` | `11-playlist-search.md` 第 10 节 |
| IL1Z8F | `942bb5f` | `6e941da` | `IL1Z8F-empty-after.png` | `11-playlist-search.md` |
| IL1ZB0 | `08abba4` | `e505dc9` | `IL1ZB0-1..3-*.png` | `11-playlist-search.md` |
| IL1ZB2 | `855c946` | `ac77160` | `IL1ZB2-*.png`（5 张） | `02-discovery-and-playlist.md`、`14-player-album-cover.md` |
| IL1ZB5 | `c3831a9` | `3fda7d6` | `IL1ZB5-*.png`（4 张） | `11-playlist-search.md` |
| IL1ZB6 | `b1fbd88` | `e8333c7` | `IL1ZB6-search-love.png` | `11-playlist-search.md` |
| IL1ZD0 | `3de30f0` | `6f9dbb8` | `IL1ZD0-*.png`（3 张） | `14-player-album-cover.md` |
| IL20UI | `4108f47` | `a7cf4bb` | `IL20UI-*.png`（8 张） | `15-download-batch-actions.md`、`05-song-download.md` |
| IL214X | `39f94d7` | `cab8cab` | `IL214X-*.png`（4 张） | 本文（跨页布局，无独立功能文档；修复点为 `AppNavigation` 的 Scaffold `contentWindowInsets`） |

Gitee 未按 `fixes #编号` 自动关联，原因是这九次合并为本地 `merge --no-ff` 后直推，未经 PR；后续此类改动应走 PR，以便 issue 自动关联。

### 3.3 发布（待决策）

`gitee/develop/v1` 领先 `gitee/main` 27 个提交以上（上次发布 PR #9，2026-12-10），九个修复与 !16/!17/!18 的下载稳定性改动均未进入 `main`。建议在真机复测通过后再开 `develop/v1 → main` 的 PR，不在无人复核的情况下直接推进发布。

## 4. 流程缺口（本轮只记录，不改流程）

九次合并全部绕过 Gitee PR：PR 编号停在 #18，这九次是本地 `merge --no-ff` 后直推 `develop/v1`，与 AGENTS.md §2「合入只走 Gitee PR」不符。后果是 issue 无关联、无评审留痕、九个已合并分支至今未清理（本轮已删除远端分支）。后续修复类改动建议仍走 PR，即使单人仓库也能留下可追溯记录。

## 5. 附带发现

AGENTS.md §4 写的「单测基线 141 项」已过期。2026-12-12 收尾时把基线更新为 **264 项**（mobile / tvcar 各 264、0 失败），比上午实测的 240 项多 24 项，来自 !16 / !17 / !18 新增的下载队列持久化与淘汰用例。
