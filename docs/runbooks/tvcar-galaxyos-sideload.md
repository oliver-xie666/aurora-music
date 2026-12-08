# Runbook：银河OS 车机侧载与 tvcar 验证

> 状态：草案（2026-12-06 整理；**未在星越L 银河OS 实车验证**，所有 ADB 入口均为社区信息，需逐条实测后改为「已确认」）
> 用途：把 `tvcar` 32 位包装进吉利星越L 银河OS 车机，并完成最小可用性验证（安装 → 启动 → 播放）。
> 关联：[features/07-tvcar-product-flavor.md](../features/07-tvcar-product-flavor.md)

## 0. 前提与产物

| 项 | 值 |
| --- | --- |
| 目标设备 | 吉利星越L（银河OS 定制 Android，非 Android Automotive OS） |
| 安装包 | `app/build/outputs/apk/tvcar/debug/app-tvcar-debug.apk` |
| 包名 | `cn.toside.music.nativeapp.tvcar`（与手机版 `cn.toside.music.nativeapp` 可共存） |
| ABI | 仅 `armeabi-v7a`（32 位） |

**第 1 步先确认车机是否支持 32 位 ABI。** 若 `abilist` 只含 `arm64-v8a` 且系统开 `64-bit only`，本包会安装失败（`INSTALL_FAILED_NO_MATCHING_ABIS`），此时应改出 64 位变体，而不是继续试。

## 1. 连上 adb 后立刻采集基线信息

```bash
adb devices -l
adb shell getprop ro.product.cpu.abilist          # 期望含 armeabi-v7a
adb shell getprop ro.build.version.release         # Android 大版本
adb shell getprop ro.build.display.id              # 银河OS 版本串（记录实际值）
adb shell getprop ro.product.model
```

把上面四个值记进第 8 节表格。这是后续任何兼容性结论的唯一依据，不接受"车友说可以"。

## 2. 开启 ADB 调试（入口因年款 / 系统版本而异，以下均为社区信息，**未验证**）

> 来源：汽车之家论坛、什么值得买 2025 年帖子。不同年款入口不一致，**逐条试，以实际能开出 `adb devices` 为准**。

| 入口 | 社区描述 | 判断成功的方式 |
| --- | --- | --- |
| 拨号键输入 `#*32279` | 进入工程模式，打开 adb 开关 | `adb devices` 出现设备 |
| 拨号键输入 `#*32280` → 显示 → 安全 | 允许「安装未知软件」 | 设置项可点选 |
| 连续点击「版本号」7 次 | 激活开发者选项 → USB 调试 | 出现开发者选项 |
| 拨号键输入 `景星89757` | 部分帖子提到的调试入口（未证实） | 同上 |

补充确认项：
- 若车机要求「允许安装未知来源」，务必打开，否则 `adb install` 会被系统拦截。
- 24–25 款部分帖子称不支持特定调试方式，实测以设备反馈为准。

## 3. 连接方式

**USB（双公头数据线）**

```bash
adb devices -l     # 若显示 unauthorized，在车机弹窗点允许
```

**无线（车机与电脑同一网络）**

```bash
adb connect <车机IP>:5555
adb devices -l
```

> Git Bash 传 `/sdcard/...` 会被 MSYS 改写路径，涉及时加 `MSYS_NO_PATHCONV=1`。

## 4. 安装

```bash
adb -s <serial> install -r app/build/outputs/apk/tvcar/debug/app-tvcar-debug.apk
```

- 期望输出 `Success`。
- `INSTALL_FAILED_NO_MATCHING_ABIS` → 车机 ABI 不匹配，见第 0 节。
- `INSTALL_FAILED_UPDATE_INCOMPATIBLE` → 曾装过同包名不同签名版本，先 `adb uninstall cn.toside.music.nativeapp.tvcar` 再装（会清该变体数据，不影响手机版）。
- `INSTALL_PARSE_FAILED_*` → 安装包损坏或系统版本过低，改用 `-d` 允许降级，或核对 `minSdk=24` 是否满足。

## 5. 启动与最小验收

```bash
# 用 LAUNCHER 拉起（车机桌面不一定有图标，见第 6 节）
adb -s <serial> shell monkey -p cn.toside.music.nativeapp.tvcar -c android.intent.category.LAUNCHER 1

# 确认前台是它
adb -s <serial> shell dumpsys activity activities | grep -E "topResumedActivity|mResumedActivity"

# 崩溃先看这行
adb -s <serial> logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime"
```

逐条对照 `features/07` 的验收条件：
- [ ] 应用能启动到首页，不闪退
- [ ] 打开歌单 → 播放一首在线歌曲 → `dumpsys media_session` 出现 `state=PLAYING(3)`
- [ ] 通知栏出现播放控制（若车机支持通知，部分车机不显示）
- [ ] 下载一首歌 → 完成后可在应用内播放

**播放取链依赖 JS 音源**，车机首次安装没有用户脚本，需要先从 U 盘或内置存储导入（设置 → 本地 JS）。歌单发现与搜索走原生解析，不依赖脚本。

## 6. 已知限制（社区信息，未验证）

| 现象 | 说明 | 影响 |
| --- | --- | --- |
| 车机桌面不显示第三方图标 | 部分帖子称需先装 `e-link` 桌面才能显示侧载应用 | 可改用 `monkey` / `am start` 启动，不阻塞验收 |
| 方向盘媒体键无效 | 部分音乐类应用在银河OS上的普遍反馈 | 属系统映射限制，不在本次范围 |
| 音频被其他车机音源抢占 | 车机存在导航/提示音优先级策略 | 需实测，可能是系统行为而非 App bug |
| 后台被系统杀 | 车机对后台进程管理较严 | 观察 `PlaybackService` 是否存活，必要时记录厂商省电策略 |

## 7. 排障速查

| 现象 | 先查 | 处理 |
| --- | --- | --- |
| `install` 报 ABI 不匹配 | `getprop ro.product.cpu.abilist` | 出 64 位变体，勿强装 |
| 装上了但桌面找不到 | 是否装了 e-link 桌面 | `am start -n cn.toside.music.nativeapp.tvcar/.MainActivity` 直接拉起 |
| 启动即闪退 | `logcat` FATAL EXCEPTION | 记录堆栈，回项目修，不要带病通过 |
| 能播手机不能播车机 | `dumpsys media_session` + `AURORA_PLAYER` 日志 | 按 `runbooks/playback-troubleshoot.md` 判定取链 / 播放器 / 系统层 |
| 没声音但状态是 PLAYING | 车机音频焦点 / 输出通道 | 先放一次系统音乐确认车机扬声器链路正常 |

## 8. 实测记录（每验一台追加一行）

| 日期 | 车型 / 年款 | 银河OS 版本 | Android 版本 | abilist | 安装 | 启动 | 播放 | 结论 / 备注 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 待填 | 星越L / 待定 | 待填 | 待填 | 待填 | 待填 | 待填 | 待填 | — |

## 9. 记录要求

- 实测通过后，把本文状态改为「已确认」，并在 `features/07-tvcar-product-flavor.md` 的「最后验证」行写日期 + 车型 + 银河OS 版本 + 结论。
- 若某入口无效，在对应行标注「XX 年款无效（YYYY-MM-DD）」，不要删行，保留排除记录。
- 截图与 logcat 归档到 `test-results/adb/YYYY-MM-DD-tvcar-galaxyos/`。
