# AGENTS.md — 本仓库的人与 AI 通用硬约束

> 这是本仓库**唯一**的人 / AI 共同遵守的规则文件。与其他文档冲突时以本文件为准；细节索引见 [docs/README.md](docs/README.md)。
> 适用于所有落到 `main` / `develop/v1` 的改动，无论提交者是人还是 AI。

## 0. 项目定位与技术栈

Aurora Music：Kotlin + Jetpack Compose 原生 Android 音乐播放器（对齐 Aurora Music）。能力范围：五平台歌单发现、搜索、收藏、播放队列、沉浸式播放器、双语歌词、下载管理、JavaScript 音源引擎。

| 项 | 版本 |
| --- | --- |
| Kotlin / AGP / JDK | 2.0.21 / 8.5.2 / 17 |
| compileSdk / minSdk / targetSdk | 34 / 24 / 34 |
| Compose BOM | 2024.09.00 |
| 播放内核 | androidx.media3 1.4.1（ExoPlayer + OkHttp datasource，ADR-0003） |
| 音源引擎 | io.github.dokar3:quickjs-kt 1.0.0-alpha13（ADR-0001） |
| 网络 | OkHttp 4.12.0 |

## 1. 目录与落位规则（硬）

包根：`app/src/main/java/cn/toside/music/nativeapp/`

- `domain/`：纯 Kotlin 领域层。**禁止** `import android.*`，保证能在 JVM 单测里直接跑。
- `data/`：唯一接触外部世界的地方（网络、SharedPreferences、MediaStore、QuickJS、ExoPlayer）。Repository / Engine / Player 都在这层。
- `ui/`：只放 Compose 与 MVI 状态。**禁止**在 Composable 里 new Repository、直接发网络请求、直接读写文件。
- **对象所有权（硬）**：Composable 内**禁止**用 `remember` 持有带协程作用域或 Android 上下文的长生命周期对象（`XxxViewModel()` / `XxxRepository()` / `XxxEngine()` / `XxxQueueManager()`）。`remember` 的寿命等同 Composition，配置变更（显示大小、字体缩放、语言、深浅色——注意 `MainActivity` 已声明 `configChanges`，转屏与分屏**不**会重建）就丢弃实例，且该实例从未注册进 `ViewModelStore`，`onCleared()` 永不执行。跨配置变更的状态一律用 `viewModel()`；寿命等于进程的对象（播放引擎、下载仓库）与其 `CoroutineScope` 交给 `data/ProcessScope` 或 Service 持有。
- 现有判定：`app/src/test/.../architecture/UiOwnershipGuardTest` 会扫描 UI 层并令闸门①失败。确需豁免时在违规行写 `// ownership-ok: <理由>`。
- 新文件先想清归位再命名：领域模型 → `domain/model/`；循环策略 → `domain/player/strategy/`；页面 → `ui/screens/<feature>/`；播放器组件 → `ui/player/`。
- 单元测试镜像主源包名放 `app/src/test/java/...`；仪器测试放 `app/src/androidTest/java/...`。

## 2. 分支规范（硬）

### 2.1 唯一事实源：目标集成分支 `I`

分支名版本号**不由文档写死，也不由 AI 凭记忆推断**，而是从「本次改动要合入的集成分支 `I`」机械推导。`I` 形如 `develop/vX.Y.Z`（如 `develop/v1.0.1`），或历史两段名 `develop/vN`（如 `develop/v1`）。

- **当前活动集成分支：`develop/v1.0.1`**（版本段 `v1.0.1`）；`develop/v1` / `v1.0.0` 属已发布 v1.0.0 历史线，不再从它拉出新分支。
- 版本线升级时（新建 `develop/v1.0.2`、`develop/v2.0.0` 等），**只改本行的「当前活动集成分支」**，其余条款全部使用 `I` / `V` 占位符；禁止把某个具体版本号写进通用规则。
- 不确定 `I` 时先列远端集成分支并与人确认，禁止按文档中的历史示例选：`git ls-remote --heads gitee 'develop/*'`。

### 2.2 分支名版本段 `V` 的推导（硬）

给定 `I`：

1. `I` 为三段 `develop/vX.Y.Z` → `V = vX.Y.Z`（逐字复制 `develop/` 后的部分，如 `develop/v1.0.1` → `V = v1.0.1`）。
2. `I` 为历史两段 `develop/vN` → `V = vN.0.0`（如 `develop/v1` → `V = v1.0.0`，仅用于维护旧线）。
3. 除 `main`、`develop/*`、`release/*`、`hotfix/*` 外，分支名格式一律为 `<类型>/<V>-<描述>`，类型与版本之间**统一用斜杠**，描述用 kebab-case。
4. **禁止**把 `V` 写成其它版本号：当前 `I = develop/v1.0.1` 时出现 `*/v1.0.0-*` 一律视为错误；后续 `I = develop/v1.0.2` 时同理禁止 `*/v1.0.1-*`（`hotfix` 除外）。

### 2.3 分支表

| 分支 | 用途 | 从哪拉 | 合回哪 |
| --- | --- | --- | --- |
| `main` | 发布 | — | 只接受当前 `I` 或 `release/<V>` 的 PR 合并，**禁止直推** |
| `I`（当前 `develop/v1.0.1`） | 集成 | `main` 或上一版本线集成分支 | — |
| `release/<V>` | 正式发布（必带 CHANGELOG） | `I` | `main` + `I` |
| `feature/<V>-<desc>` | 新功能 / 新模块 | `I` | `I` |
| `bugfix/<V>-<desc>` | 缺陷修复 | `I` | `I` |
| `refactor/<V>-<desc>` | 重构（行为不变） | `I` | `I` |
| `chore/<V>-<desc>` | 文档 / 工程维护 | `I` | `I` |
| `hotfix/vX.Y.(Z+1)-<desc>` | 线上紧急修复 | `main` | `main` + `I` |

- 描述必须说清改动本身：`feature/v1.0.1-song-download-resume`、`bugfix/v1.0.1-lyric-empty-lines`；禁止 `update`、`fix-bug`、`test1`。
- **分支名由 AI 起名**：AI 拿到需求后先按 §2.2 推导 `V`，给出分支名与基分支 `I` 并说明含义，再动手。
- 小版本号怎么定：`main` 上的补丁发布走 `v1.0.1`、`v1.0.2`；每个补丁/功能版本线对应自己的集成分支 `develop/vX.Y.Z`，功能累积到下一大版本才进 `develop/v2.0.0`。
- `release/vX.Y.Z`：正式发布分支，从当前 `I` 拉出；合入前必须在根目录 `CHANGELOG.md` 补齐对应版本条目（含日期与新增/修复/已知限制）；先合 `main` 并打 `vX.Y.Z` tag，再并回 `I`。允许直接以 `release/vX.Y.Z → main` 提 PR。
- 合入只走 PR（`gitee` 为主平台，`origin` 指向 GitHub 双端同步；合并用 `--no-ff` 保留分支历史）；禁止 `push --force` 到 `main` 或任何 `develop/*`。
- 一个分支只做一件事。需求变了先改文档再改代码。

### 2.4 新建分支前的推导、pull 与落位自检（硬）

每次新建对话、从集成分支 `I` 拉取新分支前，必须先推导 `I`、`V` 并 pull `I`：

```bash
I=develop/v1.0.1                       # 取自 §2.1 当前活动集成分支，或列远端后与人确认
case "$I" in
  develop/v[0-9]*.[0-9]*.[0-9]*) V=${I#develop/} ;;
  develop/v[0-9]*)               V="${I#develop/}.0.0" ;;
  *) echo "非法集成分支: $I"; exit 1 ;;
esac
BRANCH="<feature|bugfix|refactor|chore>/${V}-<kebab-desc>"

git switch "$I"
git pull gitee "$I"                    # 本仓库 gitee 为 PR 主平台；origin(GitHub) 为双端备份
git switch -c "$BRANCH" "$I"
```

- `git switch -c "$BRANCH" "$I"` 基于的是**本地** `I`，不先 pull 会让新分支缺失最近提交，PR 阶段产生冲突。
- **拉出后自检（不通过则立即停止，不得继续开发）**：
  - `git merge-base --is-ancestor "$I" HEAD` 必须为真（证明确实从 `I` 拉出）；
  - `git branch --show-current` 必须等于 `$BRANCH` 且包含 `/${V}-` 版本段（证明版本段与 `I` 一致）。
- 有未提交改动时先处理（提交或 stash），再执行 pull。
- pull 出现分叉时先在本地解决，禁止用 `--force` 覆盖集成分支。

## 3. 提交规范（硬）

- 格式：`<type>: <中文描述>`，type 白名单 `feat | fix | refactor | perf | test | docs | chore | build`。
- 首行 ≤ 50 字，不加句号，动词开头（实现 / 修复 / 重构 / 补充）。
- **一次提交只做一件事**；格式化、重命名不跟功能混在一个提交里。
- 行为有变化必须写 body：改了什么 → 为什么 → 怎么验证（贴命令或真机步骤）。
- 不提交：构建产物、`*.jks` / `.keystore`、`.env`、`local.properties`、`.workbuddy/tmp/`、`*.log`。
- **真机取证产物一律不入库（硬）**：`test-results/adb/` 下的截图（`*.png`）、日志（`*.txt` / `logcat`）、录制、临时目录（如 `now/`）属于本地验证证据，**禁止 git add / commit / 推送**。此类二进制取证曾累积 293 MB，占仓库历史体积 97%，已于 2026-12-20 从全 history 清除。验证结论按 §5 写入功能文档的「最后验证」行即可；截图/日志仅保留在本地或外部附件，仓库只留路径引用。`.gitignore` 已排除 `test-results/adb/`，禁止用 `-f` 绕过。

## 4. 开发流程：TDD 先写测试（硬）

所有逻辑改动按 **Red → Green → Refactor** 推进，顺序不可颠倒：

1. **Red**：先写一个失败的测试，断言「用户可观察的行为」而不是实现细节；跑 `./gradlew testDebugUnitTest` 确认它确实失败，且失败原因是断言不符（不是编译错）。
2. **Green**：写能通过该测试的最小实现，不做测试没要求的扩展。
3. **Refactor**：测试保持绿的前提下整理结构，重复 1-3 直到功能完整。

**必须有单测**：`domain/` 的纯逻辑（队列、循环策略、歌词同步、目录与命名校验、音质策略）；`data/` 的解析与匹配分支（平台字段映射、换源打分、URL 识别、错误分类）；状态机转移。

**可以不写 JVM 单测**：纯 Compose 渲染（走仪器测试或真机截图）；只能靠 Android 框架触发的行为（走真机验证）。

**禁止**：
- 先写实现、事后补测试凑绿；
- 为了让测试通过而修改断言或删除用例；
- 在没有失败测试的情况下宣称"已按 TDD 实现"。

单测基线：当前 **345 项**（mobile / tvcar 两个变体各 345 项，0 失败，2026-12-15 实测；随 #IL31K2 / #IL31JS / #IL31JE 三条分支合入由 287 升为 313：+9 / +2 / +15，再随音源切换超时快速失败修复 +6、取链窗口一致性修复 +6、收藏歌单批量准备并发与进度反馈 +4、已下载标记与重复下载跳过 +11、歌单详情已下载计数 +1、文件被移除后重新下载与回前台刷新标记 +4）。新增功能只增不减；确需删除时要说明原因。

## 5. 质量闸门与真机闭环（提交前必须全绿）

```bash
./gradlew testDebugUnitTest    # 闸门①：全部通过，新增逻辑必须有对应用例
./gradlew assembleDebug        # 闸门②：BUILD SUCCESSFUL
```

**闸门③：真机闭环（不可跳过）**

新功能或修复改完后，**必须装到真机上跑一遍**，不能只凭单测和编译通过就认为完成。

1. 按 [docs/runbooks/device-test.md](docs/runbooks/device-test.md) 安装、启动、取证（截图 + logcat + `dumpsys media_session`）。
2. 逐条对照 `docs/features/` 里该功能的「验收条件」执行，全部打勾才算通过。
3. **发现问题 → 改代码 → 重新构建安装 → 再验一遍**，循环直到没有问题。不允许把"已知问题"带进提交，也不允许只修表面现象。
4. 修复后回归相邻路径：改播放要回归切歌/暂停/后台；改下载要回归续传/失败/删除；改解析要回归五个平台。
5. 验证结果写进功能文档的「最后验证」行：日期 + 设备型号 + 系统版本 + 结论。

**例外**：确实无法真机验证（无设备、无账号、平台侧不可用）时，必须在 PR 描述里逐条列出未验证项和原因，禁止默认视为通过。

**仪器测试**不要用 `./gradlew connectedDebugAndroidTest`：ColorOS 上会卡在 `pm install-commit`，且 UTP 会**卸载重装清空应用数据**。走 `adb install -r -t` + `am instrument`。

## 6. AI 边界与权限

**可自由修改**：`app/src/**`、`docs/**`、`test-results/**`、`AGENTS.md`、`README.md`。

**必须先问人**：升级 Gradle wrapper / AGP / Kotlin / 依赖大版本；新增 Android 权限；删除或重命名数据模型字段；更改持久化格式（prefs key、JSON 结构、文件目录）；引入新的第三方库。

**绝对禁止**：`git push --force`、`--no-verify` 跳过钩子、改写已推送历史、删除 `.workbuddy/`、提交密钥与签名文件、为了过测试而放宽断言、未经验证就宣称「已修复 / 已通过」、提交 `test-results/` 下的截图/日志/取证产物（见 §3；确需历史级清除须走专项授权，2026-12-20 的全仓瘦身即经用户明确授权后执行）。

## 7. 文档义务

| 场景 | 产出 |
| --- | --- |
| 新功能 / 新模块 | `docs/features/NN-<kebab>.md`（从 `00-template.md` 复制，含验收条件与测试方式） |
| 换库、跨层依赖、存储格式变更 | `docs/adr/NNNN-<kebab>.md`（写清替代方案与否决理由） |
| 踩到新的排障坑 | 补进 `docs/runbooks/` |
| 长任务的阶段结论 | `docs/handoff/YYYY-MM-DD-<topic>.md` |

功能文档与代码同一个 PR 提交，不允许「先上线后补文档」。

## 8. 事实优先

- 结论必须可复现：贴命令、贴日志关键字、贴真机截图路径。
- 不编造 API 行为、平台字段或第三方接口；平台差异写进 runbook 并标注设备与系统版本。
- 不确定时先查证再说，宁可输出「未验证」也不输出「应该可以」。
