# 真机调试记录 2026-12-04

设备：OPPO PKJ110（Android 16 / API 36，1080x2376），adb 序列号 3B165U00R2C00000
方式：Gradle 构建 + adb 安装启动 + 截图 + logcat + `am instrument` 仪器测试

## 1. 构建与测试

| 项目 | 命令 | 结果 |
| --- | --- | --- |
| Debug 构建 | `./gradlew assembleDebug` | BUILD SUCCESSFUL，APK 16 MB |
| JVM 单测 | `./gradlew testDebugUnitTest` | 133 项全过（failures=0, errors=0） |
| 仪器测试（Gradle） | `./gradlew connectedDebugAndroidTest` | 失败：UTP 安装 androidTest APK 时 `ShellCommandUnresponsiveException`（ColorOS 安装校验阻塞） |
| 仪器测试（手动） | `adb install -r -t app-debug-androidTest.apk` + `am instrument` | 通过。`ComposeInteractionTest` 2 项在类级运行时全过；冷启动首次整包运行曾出现 1 次 `Cannot run onActivity since Activity has been destroyed already`（重跑不复现，疑为启动竞态） |

构建告警：`QuickJsSourceEngine.kt:142` 可空接收者安全调用告警（不阻断）。

## 2. 功能验证（截图见本目录）

| 项目 | 结果 |
| --- | --- |
| 冷启动 / 发现页 | 通过。五平台推荐歌单均 HTTP 200 并解析出内容（酷狗 20、酷我 36、QQ 36、网易云 36、咪咕 124） |
| 底部导航 | 通过。发现/搜索/我的/设置 切换正常，选中态正确 |
| 搜索 | 通过。热门词「海阔天空」返回 30 条，含 KW/SQ 标签与播放按钮 |
| 歌单详情 | 通过。标题、封面、22 首曲目、时长、播放全部/下载全部均正常 |
| 播放 | 通过。点击行内播放后 `PlaybackState=PLAYING`，ExoPlayer ready `duration=254040ms`，AudioTrack 正常出流，元数据 `兰亭序/周杰伦/魔杰座` |
| 全屏播放器 | 通过。黑胶唱片视图、进度 00:19 / 04:14、进度条与五个控制键正常 |
| 通知 | 应用侧已发布 `aurora_playback` 前台通知（3 个动作：上一首/暂停/下一首），但系统 appop 为 `ignore`，用户侧不可见 |
| 崩溃 / ANR | 无 |

## 3. 发现的问题

1. **搜索结果歌手名未解码**：出现 `黄子弘凡\u0026江皓南\u00b0…`、`DJ铁柱\u0026DJ世纪` 等字面量。`SourceRepository.decodeEntities` 只处理 HTML 实体，未处理 `\uXXXX` 转义，建议补一次 unicode 反转义（搜索结果与播放器副标题都会受益）。
2. **通知权限被拒**：`POST_NOTIFICATIONS granted=false`（appop `ignore`），后台播放时通知栏控制不可见；ColorOS 禁止 `pm grant` 代授，只能由用户在弹窗/设置里允许。
3. **歌词只有 2 行**：`兰亭序` 播放日志为「歌词加载完成，song=兰亭序，2 行」，全屏播放器歌词区为空。需确认是音源返回数据问题还是解析被截断。
4. **在线曲目无封面**：搜索结果行与全屏唱片中心均为渐变占位（该曲 `picUrl` 为空），列表页与歌单详情页封面正常。

## 4. 环境副作用（重要）

`connectedDebugAndroidTest` 走 UTP 时会先卸载再安装，**应用私有数据被清空**：收藏（原 192 首）、下载记录、已导入音源脚本以及设置全部丢失，重新打开「我的」为 0 首收藏空状态。

音源脚本原文件仍在设备上：
`/sdcard/Download/WeiXin/裤佬SVIP音源(二改整合版) v3.0.0.js`

恢复方式：设置 → 本地 JS → 选择上述文件重新导入即可（搜索与歌单发现走原生解析，不受影响；在线播放取链依赖该脚本）。
