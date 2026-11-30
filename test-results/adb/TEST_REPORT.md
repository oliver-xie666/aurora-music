# Aurora Music 环境搭建与真机功能测试报告

日期：2026-11-30
执行方式：ADB 连接真实 Android 手机，配合 Gradle 构建、截图、UI 层级转储与 logcat 分析。

## 1. 环境检查与安装结果

检查结论：安装前本机无可复用的 JDK 17 / Android SDK；系统目录存在旧版 `adb 1.0.41`，但无设备授权。按用户确认的 `D:\dev-env` 目录完成安装。

| 组件 | 安装位置 / 版本 | 状态 |
| --- | --- | --- |
| JDK | `D:\dev-env\jdk-17`，Temurin 17.0.21.1 | 已安装并验证 |
| Android SDK | `D:\dev-env\android-sdk` | 已安装 |
| SDK Platform | `platforms\android-34` | 已安装 |
| Build Tools | `build-tools\34.0.0` | 已安装 |
| Platform Tools | `platform-tools\adb.exe`，版本 37.0.3-16887417 | 已安装并验证 |
| Gradle | Wrapper 分发 Gradle 8.9，来自腾讯镜像 | 已下载并验证 |
| 环境变量 | `JAVA_HOME`、`ANDROID_HOME`、`ANDROID_SDK_ROOT`，并前置 PATH | 已写入用户级配置 |

注意：用户级环境变量需要新开终端才会自动生效。本次后续命令已在进程内显式设置环境后执行。

## 2. 构建与单元测试

执行命令：

```text
gradlew.bat --no-daemon testDebugUnitTest assembleDebug compileDebugAndroidTestKotlin
gradlew.bat --no-daemon assembleDebugAndroidTest
```

结果：

| 项目 | 结果 |
| --- | --- |
| JVM 单元测试 | 60 项，全部通过；失败 0、错误 0、跳过 0 |
| Debug APK | `app\build\outputs\apk\debug\app-debug.apk`，12.38 MB |
| Instrumentation 测试 APK | `app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk`，1.03 MB |
| 构建警告 | `QuickJsSourceEngine.kt:106` 存在可空调用的 Kotlin 编译警告，未阻断构建 |

## 3. 真机信息

| 项目 | 值 |
| --- | --- |
| 型号 | 23116PN5BC（小米 / HyperOS） |
| Android 版本 | Android 16 |
| API Level | 36 |
| 分辨率 | 物理 1440x3200，当前覆盖 1080x2400 |
| ADB 状态 | `device`，已授权 USB 调试与 USB 安装 |

真机连接过程中曾出现 `INSTALL_FAILED_USER_RESTRICTED`，原因是 HyperOS 默认限制 ADB 安装；开启开发者选项中的“USB 安装”并确认弹窗后安装成功。

## 4. 功能测试结果

| 测试项 | 操作 | 结果 |
| --- | --- | --- |
| 首页渲染 | 启动应用，观察“发现”页 | 通过。显示 AURORA 标题、酷我/酷狗/QQ 音乐分区与歌单卡片 |
| 底部导航 | 依次点击搜索、我的、设置、发现 | 通过。四个页面均正常渲染，选中态正确 |
| 搜索页 | 点击“搜索”标签 | 通过。搜索框、平台切换、热门标签与空状态说明正常 |
| 热门搜索 | 点击“海阔天空” | 通过。搜索框回填关键词，返回 30 条结果，含歌曲名、歌手、KW/SQ 标签和播放按钮 |
| 我的页 | 点击“我的”标签 | 通过。显示“极光音乐家”、0 首收藏和“我喜欢的音乐”空状态 |
| 设置页 | 点击“设置”标签 | 通过。主题、强调色、音源管理、音质偏好均可见 |
| 主题切换 | 点击“纯白通透” | 通过。界面由深色切换为浅色，选中态正确 |
| 强调色切换 | 点击“电光蓝” | 通过。主题按钮、播放按钮、选中描边均变为蓝色 |
| 播放链路 | 点击首条搜索结果的播放按钮 | 通过。迷你播放条出现，歌曲信息正确 |
| 全屏播放器 | 点击迷你播放条 | 通过。黑胶动效、歌词提示、进度条、播放控制与队列按钮均可见 |
| 实际音频播放 | 观察全屏播放器进度与 logcat | 通过。进度从 00:02 前进，日志显示 `MediaPlayer prepared successfully`，时长 263602 ms |

关键截图：

- `home.png`：首页
- `search.png`：搜索页
- `search_result.png`：热门搜索结果
- `mine.png`：我的页
- `settings.png`：设置页
- `light_theme.png` / `blue_accent.png`：主题与强调色切换
- `playback_fixed.png`：修复后正在播放的全屏播放器

日志：`logcat.txt`、`playback_logcat.txt`、`playback_fixed_logcat.txt`。

## 5. 发现并修复的缺陷

### 缺陷：缺少 WAKE_LOCK 权限导致播放启动失败

- 现象：首次真机播放时，全屏播放器顶部显示“播放启动失败: Neither user 10512 nor current process has android.permission.WAKE_LOCK.”
- 根因：`NativeAudioPlayer` 使用 `MediaPlayer.setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK)`，但 `AndroidManifest.xml` 未声明 `android.permission.WAKE_LOCK`。
- 修复：在 `app/src/main/AndroidManifest.xml` 增加：

```xml
<uses-permission android:name="android.permission.WAKE_LOCK" />
```

- 回归：重新执行 `assembleDebug`、ADB 安装并按相同路径播放。错误提示消失，进度正常前进，logcat 显示 `MediaPlayer prepared successfully`。
- 当前文件改动：`app/src/main/AndroidManifest.xml` 一行权限声明；未提交 Git。

## 6. 待跟进问题

1. **Compose instrumentation 测试在真机挂起**  
   `ComposeInteractionTest.bottomNavigationTapSelectsDestination` 启动后长时间不返回，instrumentation 仅输出 `STATUS_CODE: 1`。JVM 单元测试不受影响，ADB 手工功能测试可正常完成。建议后续排查 Compose 测试 idle 机制、动画/unbounded coroutine 与 Android 16 测试运行器兼容性，必要时重写为确定性更强的测试。

2. **酷我音乐推荐接口 TLS 校验失败**  
   发现页酷我分区显示 `Hostname mobilecdnbj.kugou.com not verified`。搜索与播放链路使用其他接口且工作正常；若需要恢复推荐歌单，需单独处理证书主机名匹配问题。

3. **残留临时目录**  
   `D:\dev-env\downloads\cmdline-tools-tmp` 中保留了一份重复的 cmdline-tools 副本。由于环境的安全删除确认机制未自动清理，可手动删除；不影响构建与测试。

4. **后台播放/通知栏控制**  
   当前工程尚未实现基于 Media3 `MediaSessionService` 的后台播放，计划文档中亦标注为未完成。后续功能开发时建议优先补齐。

## 7. 后续测试命令

```powershell
# 新开终端后确认环境
java -version
adb version
adb devices -l

# 安装与启动
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell monkey -p cn.toside.music.nativeapp -c android.intent.category.LAUNCHER 1

# 截图与日志
adb shell screencap -p /sdcard/screen.png
adb pull /sdcard/screen.png .\test-results\adb\screen.png
adb logcat -d -v threadtime
```
