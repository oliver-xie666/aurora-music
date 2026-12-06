# 07 tvcar 构建变体：32 位电视与车机安装包

> **状态**：草案
> **负责人**：项目作者
> **关联**：无（新增构建变体，不引入新库、不改存储格式，故无 ADR）；侧载步骤见 [runbooks/tvcar-galaxyos-sideload.md](../runbooks/tvcar-galaxyos-sideload.md)
> **最后验证**：2026-12-06，闸门①②通过（单测 133 项全绿、两个变体构建成功）；闸门③未执行（无连接设备），电视/车机真机行为待验证

## 1. 一句话说明

同一个代码库额外产出一个 32 位安卓安装包，可装到电视和吉利星越L 银河OS车机上，功能与手机版一致，且能与手机版同时安装、互不干扰。

## 2. 目标

- 新增 `tvcar` 构建变体：独立 `applicationId`（`cn.toside.music.nativeapp.tvcar`），与手机版共存安装、数据隔离。
- `tvcar` 仅打包 `armeabi-v7a`（32 位）原生库；`mobile` 变体 ABI 与行为保持现状。
- `tvcar` 在 Android TV 桌面和银河OS车机桌面可见、可启动、可正常操作。
- 业务功能、UI、存储、网络、音源引擎全部复用现有代码，不在本变体内重写。

## 3. 非目标（这次不做）

- 不引入 `androidx.car-app` / Leanback 等第三方库；银河OS 是普通 Android 大屏系统，非 Android Automotive OS，无需 CarAppLibrary。
- 不做遥控器 / 方向盘按键的电视专用焦点导航重构，也不改 Compose 页面布局；本次只保证"能装、能启动、能操作"。
- 不新增或修改 domain/data/ui 任何业务逻辑与数据模型，不改 prefs key、JSON 结构、下载目录。
- 不为 `mobile` 变体增加 32 位限制，手机版产物保持现状。

## 4. 用户可见行为

| 步骤 | 用户操作 | 期望结果 |
| --- | --- | --- |
| 1 | 在手机上安装 `mobile` 变体 | 应用名、功能、图标与改造前一致 |
| 2 | 在电视 / 银河OS车机上安装 `tvcar` 变体 | 安装成功，桌面出现应用图标，可启动 |
| 3 | 在电视 / 车机上播放一首在线歌曲 | 播放、切歌、后台播放与手机版行为一致 |
| 4 | 手机同时装两个变体 | 两个图标共存，各自数据独立，互不覆盖 |
| 5 | 在电视 / 车机上使用下载与歌单发现 | 与手机版一致（受各自设备网络与系统能力约束） |

**边界**：银河OS 车机需通过 ADB 侧载安装（工程模式开启 ADB + 允许安装未知来源）；电视需允许未知来源安装。车机方向盘媒体键是否可用取决于银河OS 系统映射，本次不保证（真机验证项）。

## 5. 数据与接口

- 无新增网络接口、无音源脚本 API 变化。
- 无持久化变更：`tvcar` 因 `applicationId` 不同而拥有独立的 SharedPreferences 与 `filesDir`，与手机版隔离，无需迁移旧数据。
- 构建配置新增：`flavorDimensions = "device"`，`mobile` / `tvcar` 两个 flavor；`tvcar.applicationId = "cn.toside.music.nativeapp.tvcar"`，`tvcar` 的 `ndk.abiFilters` 仅含 `armeabi-v7a`。
- Manifest 新增（`app/src/tvcar/AndroidManifest.xml`）：`touchscreen` 非必需、`leanback` 非必需、`LEANBACK_LAUNCHER` 入口；均为合并追加，不影响 `mobile`。

## 6. 实现要点

- 分层落位：本次无 domain/data/ui 改动，仅 `app/build.gradle.kts` 与 `app/src/tvcar/AndroidManifest.xml` 两处构建 / 清单配置。
- 依赖前提：已验证 `quickjs-kt-android:1.0.0-alpha13` 的 AAR 内含 `jni/armeabi-v7a/libquickjs.so`（592 KB），32 位音源引擎不会缺库崩溃。
- `applicationId` 分离而非 `applicationIdSuffix`，避免两个变体共用数据目录导致互相覆盖。
- 电视桌面入口通过 `LEANBACK_LAUNCHER` category 提供，同时保留 `LAUNCHER` category 以兼容车机 / 普通桌面。

## 7. 验收条件

- [x] `./gradlew assembleDebug` 构建成功，`mobile` 与 `tvcar` 两个变体均产出 APK。
- [x] `tvcar` APK 解压后 `lib/` 下**仅**有 `armeabi-v7a` 目录，无 `arm64-v8a` / `x86`。
- [x] `mobile` APK 的 ABI 集合与改造前一致（含 `arm64-v8a` / `armeabi-v7a` / `x86`）。
- [x] `tvcar` 合并 Manifest 含 `tvcar` 包名、`LEANBACK_LAUNCHER`、`touchscreen`、`leanback` 声明；原 `LAUNCHER` 入口保留。
- [x] `tvcar` APK 的 `applicationId` 为 `cn.toside.music.nativeapp.tvcar`，与 `mobile` 不同。
- [x] 单元测试 `./gradlew testDebugUnitTest` 全绿（当前 `develop/v1` 基线 133 项，两个 flavor 各跑一遍均通过；AGENTS.md 记录的 141 含尚未合入的歌单多选分支 8 项，本分支不含）。
- [x] AGENTS.md 闸门①命令 `testDebugUnitTest` 在引入 flavor 后仍可用（已注册聚合任务保持兼容）。
- [ ] `tvcar` 在吉利星越L 银河OS车机安装成功并可启动播放（真机验证，如无设备需如实标注未验证）。
- [ ] `tvcar` 在 Android TV / 电视盒子安装成功、桌面可见图标并可启动（真机验证，如无设备需如实标注未验证）。

## 8. 怎么测

**单元测试**

- 本次无纯逻辑改动，不新增 JVM 单测；以既有 `testDebugUnitTest` 全绿作为回归基线。

**构建与产物核对**

```bash
./gradlew testDebugUnitTest assembleDebug
unzip -l app/build/outputs/apk/tvcar/debug/app-tvcar-debug.apk | grep 'lib/'
unzip -l app/build/outputs/apk/mobile/debug/app-mobile-debug.apk | grep 'lib/'
```

**真机步骤（需设备）**

```bash
adb -s <serial> install -r app/build/outputs/apk/tvcar/debug/app-tvcar-debug.apk
adb -s <serial> shell monkey -p cn.toside.music.nativeapp.tvcar -c android.intent.category.LAUNCHER 1
```

1. 车机侧载安装 → 桌面出现图标 → 启动 → 打开歌单播放一首歌。
2. 电视安装 → 桌面（Leanback）出现图标 → 启动 → 播放。
3. 手机同时装两个变体 → 确认共存与数据隔离。

**取证**：截图与 logcat 归档至 `test-results/adb/YYYY-MM-DD-tvcar/`。

## 9. 风险与回滚

- 已知风险：银河OS 车机与电视的系统 WebView / 媒体栈差异可能影响播放；本次仅做构建变体适配，不保证所有设备能力一致，需真机逐台验证。
- 已知风险：32 位包在仅支持 64 位的设备上可能安装失败；目标设备（银河OS 车机）需实测确认支持 32 位 ABI。
- 回滚：删除 `tvcar` flavor 与 `app/src/tvcar/` 目录，恢复 `build.gradle.kts` 改动即可；`mobile` 产物不受影响。
