# 发现页优化与真机验证报告（v1 开发分支）

日期：2026-11-30
分支：`develop/v1`
设备：小米 23116PN5BC / Android 16 / 1080×2400

## 一、参考对照

真机打开 LX Music（cn.toside.music.mobile v1.9.4）截图，并结合其 GitHub 源码（克隆至 `C:/Users/a1736/Desktop/program/lx-music-mobile-ref`）确认：

- LX Music 歌单页为“顶部标签切换 + 下方内容变化”，标签来自各音源的 `sortList`，并按音源切换重置。
- 其“打开歌单”提示文案来自 `src/lang/zh-cn.json` 的 `songlist_open_input_tip`。
- 自定义音源名称从脚本首个块注释的 `@name` 字段解析（`src/utils/data.ts` 的 `matchInfo`），而非 JS 运行时 `inited.name`。
- 各平台歌单推荐由内置 JS 音源脚本直接请求平台公开接口（`src/utils/musicSdk/{kw,kg,tx,wy,mg}/songList.js`），与用户自定义播放音源无关。

## 二、改动与验证

### 1. 发现页 UI：顶部平台切换

- 文件：`LeaderboardScreen.kt`
- 改为顶部 5 个平台标签（酷我/酷狗/QQ音乐/网易云/咪咕音乐），点击后仅下方内容切换；歌单由横向堆叠改为纵向列表，展示封面、标题、简介与播放量。
- 真机截图：`initial.png`（酷我）、`kg.png`、`tx.png`、`wy.png`、`mg.png`
- 结果：四个平台切换后均展示对应真实歌单，无空白页。

### 2. 各平台推荐数据修复

- 文件：`SourceRepository.kt`
- 根因：
  - 酷我、咪咕被硬编码为直接失败；
  - 酷狗使用 HTTPS 域名触发证书校验失败；
  - 网易接口参数与 LX Music 不一致。
- 修复：改用 LX Music 内置音源同款公开接口（酷我 `wapi.kuwo.cn`、酷狗 `mobilecdnbj.kugou.com` HTTP、QQ `u.y.qq.com`、网易 `music.163.com`、咪咕 `app.c.nf.migu.cn`），并新增 `parseRecommendedPlaylists` 按各平台真实 JSON 结构解析（咪咕递归遍历 `contents` 中 `resType=2021` 节点）。
- 真机结果：5 个平台全部返回真实数据，每条列表含封面/标题/播放量；之前的 TLS 证书错误与“接口拒绝匿名请求”提示均消失。

### 3. “打开歌单”提示文案对齐

- 文件：`LeaderboardScreen.kt`
- 完整采用 LX Music 四条说明原文，placeholder 改为“输入歌单链接或歌单 ID”，按钮改为“确认/取消”，并展示当前歌单来源平台。
- 真机截图：`open_dialog.png`，界面层级 `open_dialog.xml` 已逐字确认文案一致。

### 4. 自定义音源名称解析修复

- 文件：`SourceRepository.kt`、`SourceRepositoryTest.kt`
- 新增 `parseScriptHeader`，按 LX Music 规则解析脚本首个块注释中的 `@name/@version/@author/@description`，导入时优先采用；仅当缺失时回退到 JS 运行时名。
- 单元测试：脚本头含 `@name 星海音源测试 / @version 5.2.0`，而 `inited.name` 故意设为“乱写的引擎名”。
- 真机：在线导入测试脚本后，设置页音源列表显示“星海音乐源 · v5.2.0”，确认名称不再取引擎乱写值。截图：`settings2.png`、`set3.png`。

## 三、测试汇总

- JVM 单元测试：69 项全部通过，失败 0、错误 0（新增 5 项：脚本头解析 2 项、推荐解析 3 项）。
- Gradle `assembleDebug` 成功，APK 已安装到真机。
- 真机 ADB 交互：平台切换、5 个平台数据加载、打开歌单弹窗、音源导入名称均验证通过。
- 无 FATAL/崩溃日志。

## 四、待确认

代码改动尚未提交，等待用户确认提交信息：

```text
feat: 对齐 LX Music 发现页交互与音源解析
```
