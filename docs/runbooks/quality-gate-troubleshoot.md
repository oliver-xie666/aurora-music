# Runbook：质量闸门「假通过」——测试没跑却也 BUILD SUCCESSFUL

> 状态：已确认（2026-12-08，`develop/v1` @ `108b9e8` 实测复现）
> 用途：判定一次 `./gradlew testDebugUnitTest` 到底有没有真的执行用例，以及怎么可靠地强制重跑。

## 0. 一句话判定，别信 BUILD SUCCESSFUL

只看输出末尾那一行任务统计：

```
44 actionable tasks: 44 executed      ← 真的跑了
44 actionable tasks: 44 up-to-date    ← 一个都没跑
```

`BUILD SUCCESSFUL` 只说明「没有任务失败」，**不说明任务被执行过**。`executed=0` 时这条结论没有任何证据价值。

## 1. 现象（2026-12-08 发布闸门实测）

在干净工作区、代码零改动的前提下连跑两次：

| 命令 | 结果 | 耗时 | 任务统计 |
| --- | --- | --- | --- |
| `./gradlew testDebugUnitTest` | BUILD SUCCESSFUL | 12s | 44 up-to-date |
| `./gradlew testDebugUnitTest --rerun` | BUILD SUCCESSFUL | 12s | 44 up-to-date |
| `./gradlew testDebugUnitTest --rerun-tasks` | BUILD SUCCESSFUL | 1m29s | **44 executed** |

前两次都是「假通过」：测试 JVM 根本没启动，用例一条都没执行。

## 2. 为什么 `--rerun` 不够

两个事实叠加导致：

1. `testDebugUnitTest` 是 AGP 生成的**聚合任务**（lifecycle task），自身没有 action，只依赖 `testMobileDebugUnitTest` 与 `testTvcarDebugUnitTest`。
2. Gradle 的 `--rerun` 是**任务级**开关：只对命令行里显式点名的那一个任务生效，**不向下传导**给它的依赖任务。

因此 `--rerun` 把聚合任务「重跑」了一遍（它没有 action，等于空转），真正执行用例的两个子任务仍按 `UP-TO-DATE` 跳过。

## 3. 正确姿势

按代价从小到大，三条命令够用：

```bash
# ① 定向验证单个测试类（TDD 红绿阶段用这个，最快）
./gradlew :app:testMobileDebugUnitTest --tests "*DownloadRepositoryConcurrencyTest*" --rerun-tasks

# ② 全量单测闸门（提交前）
./gradlew testDebugUnitTest --rerun-tasks

# ③ 等价替代：先让测试结果失效再跑（复用编译产物，比 ② 快）
./gradlew cleanTest testDebugUnitTest
```

两条硬约束：

- `--tests` 必须挂在**风味任务**上（`:app:testMobileDebugUnitTest` / `:app:testTvcarDebugUnitTest`）。挂在聚合任务 `testDebugUnitTest` 上会报「找不到匹配的测试」。
- 本仓库是 mobile / tvcar 双 flavor，单测要两边都跑（`testDebugUnitTest` 已聚合两者，但定向过滤时要各跑一次）。

## 4. 三个信号，至少对两个才算「真的跑过」

```bash
# ① 任务统计：executed 应等于总数
./gradlew testDebugUnitTest --rerun-tasks 2>&1 | tail -3

# ② 结果文件时间戳：应是刚才那几分钟
ls -l --time-style=+%H:%M:%S app/build/test-results/testMobileDebugUnitTest/TEST-*.xml | head -3

# ③ 用例数 / 失败数（读 XML，不看控制台汇总）
python -c "
import glob,xml.etree.ElementTree as ET
for d in ['testMobileDebugUnitTest','testTvcarDebugUnitTest']:
    t=f=e=s=0; files=glob.glob('app/build/test-results/%s/TEST-*.xml'%d)
    for p in files:
        r=ET.parse(p).getroot()
        t+=int(r.get('tests',0)); f+=int(r.get('failures',0))
        e+=int(r.get('errors',0)); s+=int(r.get('skipped',0))
    print('%s: classes=%d tests=%d failures=%d errors=%d skipped=%d'%(d,len(files),t,f,e,s))
"
```

2026-12-08 在 `108b9e8` 上的实测基线：**每 flavor 26 个测试类 / 217 项用例**，失败 0、错误 0、跳过 0（双 flavor 合计 434 项）。

> 口径提醒：`AGENTS.md` §4 目前写「单测基线：当前 141 项」，与实测 217 / flavor 不一致，属文档滞后。判断「只增不减」时以 `test-results/*.xml` 的实测为准，基线数字待校对后更新。

## 5. 相邻坑

- **结果目录被占用**：其他会话的 Gradle 进程持有 `app/build/test-results/.../binary/output.bin` 时，任务删除目录会失败并报错。这不是测试失败，等对方结束或重跑即可。
- **并发会话同时构建**：`--no-daemon` 能降低锁竞争，但两个会话写同一个 `build/` 仍会互相踩。不确定时用独立 `git worktree` 隔离。
- **噪音日志**：`xargs: environment is too large for exec` 来自 Gradle 启动脚本，与测试结果无关；`OpenJDK 64-Bit Server VM warning: Sharing is only supported for boot loader classes` 同理。
- **`UP-TO-DATE` 的正面用途**：日常小改后想快速确认「没有回归」时，`UP-TO-DATE` 说明输入未变、上次结果仍有效——但它**不能**作为「本次改动已验证」的证据。

## 6. 与真机闸门的关系

本 runbook 只解决「闸门①到底跑没跑」。单测与构建双绿**不代表**功能可用，`AGENTS.md` §5 的真机闭环（闸门③）照旧不可跳过；无设备时未验证项必须在 PR 里逐条声明，不能按通过处理。
