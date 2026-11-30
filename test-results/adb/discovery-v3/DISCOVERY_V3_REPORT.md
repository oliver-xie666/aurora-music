# 发现页 / 搜索页 / 网易歌单解析验证报告（v3）

日期：2026-11-30  
分支：`develop/v1`  
设备：小米 23116PN5BC（Android 16，ADB `63207748`）  
APK：`app/build/outputs/apk/debug/app-debug.apk`（已通过 `adb install -r` 安装）

## 本轮改动

1. 发现页歌单改为 **双列网格**：方形封面 + 两行标题 + 播放量，平台切换和「打开歌单」入口保留。
2. 搜索页平台标签复用发现页的 `SourceTabBar`，与发现页一致展示酷我、酷狗、QQ 音乐、网易云、咪咕五个平台，并补齐酷狗 / QQ 音乐 / 咪咕的搜索请求与解析。
3. 网易云歌单详情按 LX Music Mobile 的实现接入 eapi 签名请求，并兼容旧公开接口的 `result` 字段；失败时自动回退，避免单一接口失效导致「歌单不存在或平台未返回数据」。

## 单元测试

```text
./gradlew testDebugUnitTest
BUILD SUCCESSFUL
tests=73, failures=0
```

新增/更新覆盖：五个平台搜索 URL、KG/TX/MG 搜索请求构造与解析、网易旧接口 `result` 字段解析、LX eapi/zzcSign 加密形状校验。

## 真机验证

| 验证项 | 操作 | 结果 | 证据 |
|---|---|---|---|
| 发现页双列歌单 | 启动 App，进入发现页 | 每行 2 个歌单卡片，封面正常加载，播放量格式正常 | `discover2.png` |
| 搜索页平台一致性 | 点击底部「搜索」 | 顶部显示 5 个平台标签，引导文案同步更新 | `search.png` |
| 酷我搜索 | 点击热词「晴天」 | 30 首结果，KW 标签 | `search_kw.png` |
| 酷狗搜索 | 切换到酷狗音乐 | 30 首结果，KG 标签 | `search_kg.png` |
| QQ 音乐搜索 | 切换到 QQ 音乐 | 30 首结果，TX 标签；zzc 签名在真机有效 | `search_tx.png` |
| 咪咕搜索 | 切换到咪咕音乐 | 39 首结果，MG 标签 | `search_mg.png` |
| 网易歌单链接解析 | 网易云标签 → 打开歌单 → 输入用户提供的链接 → 确认 | 成功打开「摇滚是生命的特效药」，显示 10 首歌曲 | `open_dialog.png`、`open_input.png`、`playlist_result.png` |
| 歌单播放队列 | 在歌单弹窗点击「播放全部」 | 迷你播放器显示第一首「没有理想的人不伤心」，队列加载成功 | `playlist_play_all.png` |

测试期间 `adb logcat` 未出现应用崩溃或 `AndroidRuntime` 错误。

## 备注

- 用户提供的链接：`https://music.163.com/m/playlist?id=17811079424&creatorId=14113836900&uiPlaylistType=UGC`
- App 内实际输入框因 ADB 输入限制保留了 `?id=17811079424`，歌单 ID 解析正确。
- 桌面网络直接请求网易 eapi 返回空 body，因此真机链路由「eapi 优先 + 公开 API 回退」共同保障；真机验证已通过。
- 本轮修改**尚未提交**，按约定等待用户确认后再执行 commit。
