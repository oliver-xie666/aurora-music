# Runbook：发布签名配置与 R8 代码压缩

> 状态：已配置（2026-12-20，`refactor/v1.0.0-release-build-hardening` @ `1157a8d` 实测）
> 用途：说明 release 签名从哪里读、如何替换正式密钥，以及开启 R8 后必须做的真机回归。

## 1. 现状与产物基线

`app/build.gradle.kts` 的 `release` buildType 已开启 `isMinifyEnabled = true` 与 `isShrinkResources = true`，并接入签名。产物体积对比（同一台机器、同一提交构建）：

| 风味 | 压缩前（unsigned） | 压缩后（signed） | 降幅 |
| --- | ---: | ---: | ---: |
| mobile | 12.18 MiB | 5.14 MiB | -57.8% |
| tvcar | 9.73 MiB | 2.69 MiB | -72.3% |

产物路径：`app/build/outputs/apk/{mobile,tvcar}/release/app-{flavor}-release.apk`（已签名，文件名无 `-unsigned` 后缀）。

## 2. 签名配置原理（为什么密钥不入库）

`app/build.gradle.kts` 顶部读取根目录 `local.properties`（已被 `.gitignore` 排除），只要有 `signing.keystoreFile` 且文件存在，就创建名为 `release` 的 `signingConfig` 并挂到 release buildType；否则 release 仍产出 unsigned apk，**不阻断 CI 与其他开发者构建**。

`local.properties` 中的四个键：

```properties
signing.keystoreFile=<keystore 路径，相对项目根或绝对路径>
signing.storePassword=<store 密码>
signing.keyAlias=<别名>
signing.keyPassword=<key 密码>
```

`.gitignore` 已排除 `local.properties`、`*.jks`、`*.keystore`、`*.p12`、`.workbuddy/tmp/`，因此密钥文件与口令均不会入库。

### 2.1 当前为正式签名（v1.0.0）

当前 `local.properties` 指向 v1.0.0 正式 keystore：

| 项 | 值 |
| --- | --- |
| keystore | `C:/Users/a1736/Desktop/aurora-release.jks` |
| alias | `aurora-release` |
| 证书 DN | `CN=Aurora Music, OU=Mobile Team, O=Aurora, L=Shenzhen, ST=Guangdong, C=CN` |
| 有效期 | 25 年（9125 天） |
| SHA-256 | `13e7f093a6fb1065558b2fe81eef8d662434db77fb09e978e8c8012a91a1db73` |

`apksigner verify --print-certs` 已核对 mobile 与 tvcar 两个 release 产物均为该证书。

> **务必离线备份 keystore + 口令**。丢失后将无法为 v1.0.0 发布后续签名更新；`local.properties` 与 `.jks` 均被 gitignore，仓库里没有副本。

替换 / 轮换密钥的通用步骤（如未来换签名）：

1. 把 keystore 放到本地安全位置（不要放进仓库目录；若必须放，确认其扩展名被 `.gitignore` 覆盖）。
2. 修改根目录 `local.properties` 的四个键，指向 keystore 与口令。
3. 清理旧产物并重建：`./gradlew clean assembleRelease`。
4. 用 `apksigner verify --print-certs app/build/outputs/apk/mobile/release/app-mobile-release.apk` 核对证书 DN / 指纹。
5. 确认升级安装场景：签名必须与已发布版本一致，否则用户升级会报 `INSTALL_FAILED_UPDATE_INCOMPATIBLE`（需卸载重装，会清空数据）。tvcar 变体已有同名问题记录，见 `tvcar-galaxyos-sideload.md`。

## 3. R8 下的高风险点与保留规则

`app/proguard-rules.pro` 中最关键的一条是保留 QuickJS 桥接接口：

```proguard
-keep interface cn.toside.music.nativeapp.data.engine.NativeBridge { *; }
-keep class * implements cn.toside.music.nativeapp.data.engine.NativeBridge { *; }
```

原因：`QuickJsSourceEngine` 通过 `runtime.define("nativeBridge", NativeBridge::class.java, nativeBridge)` 把接口方法反射暴露给 JS 脚本，脚本调用 `nativeBridge.log/send/httpRequest/httpCancel/scheduleTimer/cancelTimer/onResolve`。R8 一旦改写这些方法名，五平台的取链、歌词、搜索全部静默失效（不崩溃、只返回空结果），且单测无法发现（单测跑在未混淆的 debug 变体上）。

其余规则：保留注解/泛型签名、枚举 `values()/valueOf()`、Parcelable CREATOR、JNI `native` 方法。项目持久化均为手写 `org.json.JSONObject`，无 Gson/Moshi 字段反射依赖；quickjs-kt 库自身 consumer rules 已保留 `QuickJs` 与 binding 注解类，无需重复。

### 3.1 验证保留是否生效（构建后必做）

```bash
# mapping 中接口段应原样保留、无方法重命名条目
grep -n "data.engine.NativeBridge ->" app/build/outputs/mapping/mobileRelease/mapping.txt

# 反编译 DEX 应能看到桥接方法原名
dexdump app/build/outputs/apk/mobile/release/classes.dex 2>/dev/null | grep "cancelTimer"
```

2026-12-20 实测：接口段为 `NativeBridge -> NativeBridge`，DEX 中 `httpRequest`/`httpCancel`/`cancelTimer` 方法名均原样存在。

## 4. 真机回归清单（发布前不可跳过）

按 AGENTS.md §5，R8 + 签名改动后必须在真机验证。开启压缩影响的是**全部分发代码**，因此需覆盖相邻主路径：

- [x] 安装签名后的 release 包（mobile）→ `adb install -r` 成功，versionName 1.0.0，启动进发现页无崩溃。
- [x] 音源初始化：导入 `裤佬SVIP音源(二改整合版) v3.0.0` → `QuickJS 开始加载脚本` → `inited 事件已收到` → `初始化成功 wy，平台=wy, tx, kw, kg, mg`；切换音源后重载也正常。
- [x] 酷我取链播放 + 歌词：`神话情话` → `car-er.kuwo.cn` 起播、歌词 9 行；下一首 `一生所爱` → `car-lv.kuwo.cn`、歌词 30 行。
- [x] 定时器桥接：导入 140 字符探针脚本（仅 `setTimeout(1500ms)` 后发 `inited`）→ `TIMER_PROBE_INITED` → `inited 事件已收到` → `初始化成功：TimerProbe`，验证 `scheduleTimer`。
- [x] 播放控制与后台：媒体键暂停 `PAUSED(2)` → 恢复 `PLAYING(3)` → 下一首正常切换；按 HOME 退后台仍 `PLAYING` 且进度推进，回前台状态保持。
- [x] 五平台原生接口：酷我/酷狗/QQ/网易云/咪咕 推荐歌单均 HTTP 200 并解析；换源搜索四平台返回 29~41 条匹配。
- [x] 下载批量：歌单「下载全部」39 首入队，日志 39 次 `下载完成`、0 失败，落盘 `Music/Aurora`。
- [ ] tvcar 变体真机启动：**未验证**（手机为 64 位，tvcar 为 `armeabi-v7a` 32 位产物，面向电视/车机，见 `tvcar-galaxyos-sideload.md`；`apksigner` 已核对签名与 mobile 一致）。
- [ ] QQ/网易/酷狗/咪咕 脚本取链：**未完整验证**（当日脚本依赖的第三方代理接口不可用：`yy.zddyr.top` DNS 失败、`zrcdy.dpdns.org` 429 每日上限、`ChKSz` 无 apikey、GD Studio 521、c.wwwweb.top 410；QQ 官方 vkey 返回 104003 版权受限）。应用按预期回滚到在播曲目，脚本错误经桥接正确回传，非 R8 回归。重启应用后酷我取链恢复正常。

> **本轮验证状态（2026-12-20，真机）**：设备 Xiaomi 14 Pro（23116PN5BC，Android 17 / API 37，1440x3200 覆盖为 1080x2400）。完成 mobile release 真机闭环：启动、音源初始化、酷我取链播放与歌词、定时器桥接、暂停/恢复/切歌、后台播放、批量下载 39 首。JVM 单测 mobile/tvcar 各 361 项 0 失败，`assembleRelease` 成功，`apksigner` mobile/tvcar 证书一致。取证截图存本地 `test-results/adb/2026-12-20/`（已 ignore，不入库）。**未验证项**：tvcar 真机启动、QQ/网易/酷狗/咪咕脚本取链（因外部代理接口当日不可用）。按 AGENTS.md §5，PR 描述需逐条列出未验证项，禁止默认视为通过。
