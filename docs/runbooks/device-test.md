# Runbook：真机调试

> 状态：已确认（2026-12-04 在 OPPO PKJ110 / Android 16 上实测通过）
> 用途：把当前代码装到真机上跑通「构建 → 安装 → 启动 → 取证 → 仪器测试」全流程。

## 0. 前置检查

```bash
adb devices -l          # 必须有一行 device，不能是 unauthorized / offline
java -version           # 必须是 17
echo $ANDROID_HOME      # 本机为 D:\dev-env\android-sdk
```

- 手机需开启开发者选项 + USB 调试 + **USB 安装**（ColorOS 默认关）。
- 通知权限必须由用户在弹窗里点「允许」：`POST_NOTIFICATIONS` 被拒后通知栏控制不可见，且 ColorOS 禁止 `adb shell pm grant` 代授权（会抛 `SecurityException`）。

## 1. 构建

```bash
./gradlew testDebugUnitTest        # 闸门①：当前基线 133 项
./gradlew assembleDebug            # 闸门②：产出 app/build/outputs/apk/debug/app-debug.apk
```

## 2. 安装与启动

```bash
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <serial> shell am start -n cn.toside.music.nativeapp/.MainActivity
adb -s <serial> shell dumpsys activity activities | grep topResumedActivity
```

`Success` 后若 App 闪退，先看 `adb logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime"`。

## 3. 取证三件套

```bash
# 截图（Git Bash 下重定向即可，二进制不会损坏）
adb -s <serial> exec-out screencap -p > shot.png

# 应用日志：项目自带 AURORA_LOG / AURORA_PLAYER 标签
adb -s <serial> logcat -c
adb -s <serial> logcat -d -v brief | grep -E "AURORA_LOG|AURORA_PLAYER"

# 播放状态（不依赖 App 日志，最可信）
adb -s <serial> shell dumpsys media_session | grep -E "state=PlaybackState|metadata:"
```

截图归档到 `test-results/adb/YYYY-MM-DD/`，并在同目录写一份 `REPORT.md`（模板见该目录历史文件）。

## 4. 仪器测试：**不要用 `connectedDebugAndroidTest`**

**坑（已实测）**：`./gradlew connectedDebugAndroidTest` 会走 UTP，先卸载主包再装 androidTest 包。在 ColorOS 上卡在 `pm install-commit`（`ShellCommandUnresponsiveException`），任务失败；更严重的是**卸载会清空应用私有数据**——收藏、下载记录、已导入音源脚本、设置全丢。

正确做法：

```bash
# ① 先只编译两个 APK
./gradlew assembleDebug assembleDebugAndroidTest

# ② 手动装（-t 允许 test-only 包）
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <serial> install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

# ③ 直接跑测试
adb -s <serial> shell am instrument -w \
  -e class cn.toside.music.nativeapp.ui.ComposeInteractionTest \
  cn.toside.music.nativeapp.test/androidx.test.runner.AndroidJUnitRunner
```

已知现象：整包冷启动首跑偶发 `Cannot run onActivity since Activity has been destroyed already`（`createComposeRule` 宿主 Activity 被销毁的竞态）。按类重跑可稳定通过，不要据此判定代码有问题。

## 5. 跑之前先备份应用数据

因为第 4 步涉及卸载重装，动 UTP 或 `uninstall` 之前先备份：

```bash
adb -s <serial> exec-out run-as cn.toside.music.nativeapp tar -cf - files shared_prefs > aurora-data.tar
```

恢复：

```bash
adb -s <serial> push aurora-data.tar /data/local/tmp/aurora-data.tar
adb -s <serial> shell run-as cn.toside.music.nativeapp tar -xf /data/local/tmp/aurora-data.tar
```

> 备份命令已于 2026-12-04 实测可用（`run-as` 依赖 debuggable 包）。恢复命令首次使用前先确认 `files/`、`shared_prefs/` 已存在；数据丢失后最坏情况是重新收藏 + 重新导入音源脚本。

## 6. 重装后必做

1. 重新导入音源脚本：设置 → 本地 JS → 选择文件。本轮脚本原文件在
   `/sdcard/Download/WeiXin/裤佬SVIP音源(二改整合版) v3.0.0.js`
   （搜索与歌单发现走原生解析，不依赖脚本；**在线播放取链**依赖它）
2. 确认通知权限已允许，否则后台播放的通知栏按钮不显示。
3. 确认 `adb shell cmd appops get cn.toside.music.nativeapp POST_NOTIFICATION` 不是 `ignore`。

## 7. 本机环境备忘

| 项 | 值 |
| --- | --- |
| JDK | Temurin 17.0.21.1 |
| SDK | `D:\dev-env\android-sdk`（platform 34 + build-tools 34.0.0） |
| adb | `C:\Users\23944\bin\adb` |
| Git Bash 路径陷阱 | `adb shell` 传 `/sdcard/...` 会被 MSYS 改写成 Windows 路径，需 `MSYS_NO_PATHCONV=1 adb shell '...'` |
| 已测设备 | OPPO PKJ110（Android 16 / API 36，1080×2376）；小米 23116PN5BC（Android 16） |

## 8. 2026-12-04 实测记录（问题清单）

| 现象 | 结论 | 状态 |
| --- | --- | --- |
| `gradlew connectedDebugAndroidTest` 失败 | ColorOS 安装校验阻塞，非代码问题 | 已知，走手动 instrument |
| 应用数据被清空 | UTP 卸载导致（收藏 192 首、下载记录、音源、设置） | 已知，见第 5 节备份 |
| 搜索结果歌手名出现 `\u0026` / `\u00b0` 字面量 | `SourceRepository.decodeEntities` 缺 `\uXXXX` 反转义 | 待修 |
| `兰亭序` 歌词只解析出 2 行，全屏歌词区空 | 待定性：音源数据 or 解析截断 | 待查 |
| 通知已发布但通知栏不可见 | 系统 appop `ignore`（用户拒绝过通知权限） | 用户侧授权 |
| 在线曲目封面为渐变占位 | 该曲 `picUrl` 为空，非渲染 bug | 数据依赖 |

## 10. 2026-12-08 新增排障记录（播放栏真机验证）

| 现象 | 结论 | 做法 |
| --- | --- | --- |
| `uiautomator dump` 报 `ERROR: could not get idle state`，控件树为空 | 迷你播放栏的唱片是 `rememberInfiniteTransition` 无限旋转，窗口永不 idle（播放态必现） | 先暂停播放再 dump；或改看截图 + `dumpsys media_session` |
| dump 失败时仍读到上一次的控件树 | `uiautomator dump <file>` 失败不会清空旧文件 | dump 前先 `rm -f <file>`，失败即判样本无效 |
| `wm size 720x1600` 后控件边界看起来被压窄 | 覆盖尺寸后 uiautomator 报告的坐标落在 1440 宽空间（屏幕 720），与输入坐标系不一致，是工具错位不是布局缺陷 | 不要用 `wm size` 做窄屏结论；换真机小屏或调 density 再验 |
| `wm size reset` 后变成 1440×3168 @640dpi | 该机原生为 1440×3168@640，此前 1080×2376@480 本身是覆盖值，reset 会同时清掉 size 和 density 覆盖 | 恢复现场用 `wm size 1080x2376` + `wm density 480`，再核对 `screencap` 尺寸 |
| 验证中途 APK 被换掉、播放在一半消失 | 多会话共用同一工作目录与同一台设备，别的会话会 `install` 覆盖并 `force-stop` | 每次操作后校验 `dumpsys package <pkg> | grep lastUpdateTime` 与 `base.apk` 的 md5；构建用 `git worktree` 独立目录，避免共享 `app/build/outputs` |

