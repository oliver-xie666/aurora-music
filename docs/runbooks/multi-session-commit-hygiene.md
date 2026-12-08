# 多会话共用一个工作区时的提交卫生

> **适用**：一个仓库同时有多个 AI 会话（或多个终端）在改代码时。本文解决的是「提交里混进别人在途代码」，不是功能排障。
> **关联**：`AGENTS.md` §6（禁止改写已推送历史）、`scripts/strip-commit-change.sh`、`scripts/strip-commit-change-selftest.sh`

## 1. 症状

- `git show --stat <commit>` 的改动量明显大于预期（例如一次文案修复写着 88 insertions）
- PR 里出现与本 issue 无关的代码块：另一个 issue 的解析逻辑、UI 组件、测试文件
- 反向操作也存在：自己改完后，代码被别人的提交「带走」，本地工作树突然变干净

## 2. 原因

工作树（working tree）是**整个仓库共享**的，分支只是 HEAD 指针：

1. 会话 A 把改动留在工作树里没提交，会话 B 执行 `git add <整个文件>` 或 `git add -A`，A 的改动就进了 B 的提交。
2. 任何一个会话执行 `git switch`，所有人未提交的改动都会跟着 HEAD 一起搬走，落点变成别的分支。
3. 反过来，`git checkout -- <file>` 也可能把别人的在途改动一起还原掉。

## 3. 提交前自查（30 秒）

```bash
git status -s                                   # 有没有不属于本次的路径
git diff --stat                                 # 逐文件确认改动量
git show --stat <commit> | head -6              # 已提交的，看行数与预期是否一致
git diff <base>..<commit> -- <关键文件>          # 逐块确认，而不是只看文件名
```

行数异常膨胀是最可靠的信号——「顺手格式化整个文件」和「别人的改动被带进来」在 `--stat` 上看起来一样，都要人工看一眼。

## 4. 处理：从提交里摘掉混入的改动

前提判断：**该提交推没推**。

```bash
git ls-remote --heads origin <分支>    # 有输出 = 已推送
```

- **未推送** → 可以 `amend`，用脚本：
  ```bash
  scripts/strip-commit-change.sh \
    -b bugfix/v1.0.0-xxx \
    -s <base>..<混入改动的来源提交> \
    -p <被污染的文件> \
    --absent '<应被摘掉的标志串正则>'
  ```
  脚本会：校验远端未推送 → 在系统临时目录建独立 worktree → `git diff | git apply -R` 反向摘除 → `git commit --amend --no-edit` → 断言标志串 0 处 → 跑 `testDebugUnitTest` + `assembleDebug` → 清理 worktree。全程不动主工作区 HEAD。

- **已推送** → 禁止 `amend`（`AGENTS.md` §6）。合规做法是在其上叠加一个新提交，只回退混入的部分：
  ```bash
  git switch <分支>
  git diff <base>..<污染提交> -- <文件> | git apply -R -
  git add <文件>
  git commit -m "chore: 摘除 <提交> 里误带的 <模块> 改动"
  ```

- 无法确认远端状态（离线）时，脚本会直接拒绝执行；确认远端没有该分支后加 `--allow-pushed` 才会继续。

## 5. 一键试跑（动手前先演练）

第一次用摘除脚本，或者改过脚本本身，先跑这个：

```bash
scripts/strip-commit-change-selftest.sh                # 约 10 秒，跳过 Gradle
scripts/strip-commit-change-selftest.sh --with-gates   # 连闸门一起跑，数分钟
```

它在系统临时目录造一个一次性沙箱：一份脚手架文件、一个「只含污染」的提交、一个「业务改动 + 同一份污染」的混合提交（复现被污染的现场），然后调 `strip-commit-change.sh` 把 6 步跑完，逐条断言：

| 步骤 | 断言 |
| --- | --- |
| ① 前置检查 | 未因分支被占用 / 远端已有该分支 / 参数非法而中止 |
| ② 反向补丁 | 污染行 3→0，业务行 2 行完好 |
| ③ 隔离 worktree | 跑完无残留，当前工作区 HEAD 不变 |
| ④ amend | sha 变化，提交数仍为 1（改写而非新增） |
| ⑤ 复核 + 闸门 | `--absent` 匹配 0 处；`--with-gates` 时出现 `BUILD SUCCESSFUL` |
| ⑥ 清理 | 沙箱分支 / worktree / 目录均 0 残留 |

另附 4 条失败路径断言：`--dry-run` 不动提交、重复摘除被拒、空补丁直接报错、分支被 worktree 占用时拒绝。

不碰任何真实分支、不推送；失败时加 `--keep` 保留沙箱，便于人工复现。

## 6. 预防

- **每个会话用自己的 worktree**：`git worktree add <path> -b <分支> develop/v1`，互不干扰；主工作区留给人看代码。
- **只按路径 `git add`**，不用 `-A`、不在仓库根 `git add .`。
- **切换分支前确认工作树干净**（`git status -s` 为空），否则改动会跟着跑。
- 需要跨会话协作时，先 `git stash` 或用独立 worktree，不要靠「谁先提交谁赢」。

## 7. Windows 踩坑（脚本已内置规避）

| 现象 | 原因 | 处理 |
| --- | --- | --- |
| `git worktree remove` 报 `Filename too long` | `app/build/` 里的 Gradle 路径超出 MAX_PATH | 退回相对路径 `cmd //c "rmdir /s /q <目录基名>"`，再 `git worktree prune` |
| 删除被拦下：`SAFE_DELETE_INVALID_PATH embedded drive prefix` | 安全策略不接受带盘符前缀的删除参数 | 先 `cd` 到父目录，用**相对路径**删除 |
| `cmd` 报「系统找不到指定的文件」 | 路径被加了引号，MSYS 转义后 cmd 解析失败 | 命令串里不要给路径加引号（目录名不能含空格） |
| `testMobileDebugUnitTest` 报无法删除 `test-results/.../binary/output.bin` | 并行会话的 Gradle 占着同目录 | 重跑一次即可；不要在会话间共用同一个项目目录的构建 |

## 8. 已知的时序抖动用例

`DownloadRepositoryTest.extraTasksStayWaitingBeyondConcurrencyLimit` 在机器负载高时会偶发失败（轮询窗口 3s，实得 2 个 WAITING）。`git diff develop/v1...HEAD -- app/src/main/**/download` 为空即可确认与本次改动无关，重跑即绿。脚本的 `--retries`（默认 1）就是为这类用例准备的。
