# Aurora Music

Aurora Music 是一个使用 Kotlin 和 Jetpack Compose 构建的 Android 原生音乐播放器。项目包含歌单发现、搜索、个人收藏、播放队列、沉浸式播放器，以及可管理的 JavaScript 音源功能。

## 功能概览

- **歌单发现**：按音乐平台展示在线推荐歌单，支持查看歌单内容及从链接或 ID 打开歌单。
- **音乐搜索**：通过当前已接入的平台搜索歌曲。
- **播放器**：原生音频播放、播放队列、播放模式、进度控制和收藏。
- **音源管理**：从本地文件或 HTTP(S) 地址导入 JavaScript 音源；可同时保存多个音源，在设置中启用或删除。
- **个性化设置**：支持主题模式、强调色、播放音质和睡眠定时。
- **排障支持**：可复制音源和播放诊断日志，日志会对 URL 路径、参数及常见凭据进行隐藏处理。

在线歌单和音频依赖各平台服务及网络环境；可用性、返回内容和接口行为可能随平台变化。导入的脚本由用户选择，请仅使用可信来源。项目不附带音乐版权内容，也不保证第三方服务持续可用。

## 技术栈

- Kotlin、JVM 17
- Android SDK 34、Gradle Kotlin DSL
- Jetpack Compose、Material 3
- OkHttp
- QuickJS
- Android `MediaPlayer`

## 构建

需要 JDK 17 和 Android SDK（包括 Android SDK 34 平台及构建工具）。在 PowerShell 中运行：

```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
.\gradlew.bat compileDebugAndroidTestKotlin
```

Debug APK 输出路径：

```text
app/build/outputs/apk/debug/app-debug.apk
```

安装到已连接的 Android 设备：

```powershell
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

`testDebugUnitTest` 在开发主机上运行 JVM 单元测试；`compileDebugAndroidTestKotlin` 仅编译 Android UI 测试。运行 `connectedDebugAndroidTest` 需要已启动的模拟器或已连接的 Android 设备。音源脚本、在线平台接口及音频输出也需要在 Android 设备或模拟器上进行实际验证。

## 项目结构

```text
app/src/main/java/
├── data/       # 音源引擎、网络请求、持久化和音频播放
├── domain/     # 歌曲模型、播放队列、歌词和播放器状态
└── ui/         # Compose 页面、导航、播放器、设置和主题
```
