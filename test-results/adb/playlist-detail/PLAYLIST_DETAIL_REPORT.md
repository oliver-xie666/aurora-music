# 歌单详情页真机测试报告

## 目标

新增统一的全屏歌单详情页，发现页点击歌单卡片与「打开歌单」链接共用同一页面，UI 对齐 LX Music。

## 改动摘要

- 新增 `ui/screens/playlist/PlaylistDetailScreen.kt`：封面（含播放量浮层）+ 标题/简介 +「收藏歌单 / 播放全部 / 返回」+ 歌曲列表（序号、歌名、音质标签、歌手、时长、收藏）+ 底部迷你播放器；支持系统返回键与页面返回按钮。
- `SourceRepository.openPlaylist` 升级返回 `OpenedPlaylist`，携带封面、简介、播放量；发现页点击时用推荐卡片信息兜底。
- 修复网易 eapi 加密：`AES/ECB/PKCS5Padding` 直接加密原始明文，解决部分歌单 ID 因 base64 长度非 16 倍数导致 `DATA_NOT_MULTIPLE_OF_BLOCK_LENGTH` 的问题。
- 首页打开的歌单弹窗在详情页成功打开后自动关闭。

## 验证环境

- 设备：Xiaomi 23116PN5BC / Android 14，ADB `63207748`
- 构建：`./gradlew testDebugUnitTest assembleDebug` 成功，74 项 JVM 单测通过
- 安装：`adb install -r app-debug.apk` 成功

## 真机验证结果

| 场景 | 结果 | 证据 |
| --- | --- | --- |
| 发现页点击网易歌单卡片 | 进入详情页，显示封面、1067万播放量、10 首歌曲 | `detail_wy2.png` |
| 点击「播放全部」 | 迷你播放器出现并播放第一首，按钮变为暂停 | `play_all.png` |
| 点击歌曲行 | 从该行开始播放（验证到「不要停止我的音乐」） | `row_play2.png` |
| 点击「收藏歌单」 | 10 首歌曲爱心变绿，Toast「已收藏 10 首歌曲到我喜欢」 | `collect2.png` |
| 页面「返回」按钮 | 回到发现页，迷你播放器持续播放 | `after_back2.png` |
| 系统返回键 | 回到发现页 | `back_system.png` |
| 「打开歌单」输入用户链接 | 进入「摇滚是生命的特效药」详情页，10 首歌曲，弹窗自动关闭 | `detail_from_link_final.png` |
| 崩溃日志 | 无 FATAL / AndroidRuntime 异常 | - |

## 结论

歌单详情页两个入口均已打通，交互与布局符合预期，可提交。
