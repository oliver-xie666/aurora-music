# Aurora Music（LX Music Mobile 重构实验）

这是一个 Android 原生音乐播放器项目，使用 Kotlin、Jetpack Compose 和 QuickJS，目标是复用 **LX Music Mobile 自定义音源脚本协议**，而不是提供内置音乐版权源。歌曲搜索与播放链接由用户配置的音源脚本或当前明确实现的平台适配提供。

> 当前状态：V1 核心流程仍在完善中。功能以源码和实际验证为准；历史计划中的“全部完成”不代表真机验证通过。在线音源可用性取决于第三方脚本、服务和网络环境。

## 已有模块

- Compose 页面：发现、搜索、我的、设置，以及迷你播放器、播放队列和全屏播放器。
- 播放队列、播放模式、歌词解析/同步与原生 Android `MediaPlayer`。
- 自定义音源脚本导入（本地/订阅 URL）、脚本及元数据保存、音源 URL 缓存。
- 当前内置的搜索适配范围以实现为准；自定义脚本遵循 LX Music Mobile 的 `lx` 事件和 `request` 协议。

## 导入音源

在设置页导入本地 JavaScript 音源脚本，或输入可信来源提供的 HTTP(S) 订阅地址。请只使用你有权使用的音源，并自行确认脚本来源可信。脚本运行在 QuickJS 中，不具备浏览器或 Node.js 的完整宿主 API；可用接口以 LX Music Mobile 自定义源说明为准：

- [LX Music Mobile 自定义源脚本编写说明](https://lxmusic.toside.cn/mobile/custom-source)
- [LX Music Mobile 项目](https://github.com/lyswhut/lx-music-mobile)

第三方源可能失效、返回错误歌曲或受服务端限制；本项目不提供、不保证任何平台的音频资源。

## 构建和测试

需要 JDK 17、Android SDK，以及已安装的 Android SDK 34 平台和构建工具：

```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
```

APK 输出路径：`app/build/outputs/apk/debug/app-debug.apk`。在 PowerShell 中可直接用 `adb install -r app/build/outputs/apk/debug/app-debug.apk` 安装（需要已安装 Android SDK Platform Tools 和可用的 Android 目标设备；可以是真机，也可以是模拟器）：

```powershell
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

测试分两类：`testDebugUnitTest` 是可在电脑直接运行的 JVM 单元/状态测试；`connectedDebugAndroidTest` 是 Compose 实际渲染与交互测试，必须有 Android 运行目标（电脑模拟器或 USB/无线连接的手机）。本仓库已包含基础 Compose 交互测试，但当前开发电脑没有安装 emulator/system image，也没有连接设备，因此这里只能编译 instrumentation tests，不能执行它们。QuickJS 原生运行时、第三方音源网络行为和音频输出也需要模拟器/设备端到端验证。

## 架构概览

```text
Compose UI → PlaybackViewModel (MVI) → SourceRepository → QuickJsSourceEngine
                                             └──────────→ NativeAudioPlayer
```

主要代码位于 `app/src/main/java/cn/toside/music/nativeapp/`：

- `ui/`：导航、页面、播放器 UI、主题
- `ui/mvi/`：界面状态、用户意图、播放协调
- `data/engine/`：音源引擎与原生桥接
- `data/repository/`：音源导入、搜索、设置
- `data/player/`：Android 音频播放
- `domain/`：歌曲/播放队列/歌词模型
