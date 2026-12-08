# 08 响应式 UI：适配手机 / 平板 / 车机 / 电视

> **状态**：草案
> **负责人**：项目作者
> **关联**：[runbooks/tvcar-galaxyos-sideload.md](../runbooks/tvcar-galaxyos-sideload.md)、[features/07-tvcar-product-flavor.md](07-tvcar-product-flavor.md)、[design/ui.md](../design/ui.md)
> **最后验证**：2026-12-06，闸门①②通过（单测 161 项全绿，其中 `DisplayProfileTest` 28 项；两变体构建成功，tvcar 仍仅 `armeabi-v7a`）；闸门③未执行（无手机/车机/电视设备），真机布局待验证

## 1. 一句话说明

UI 不再按"手机版 / 车机版"二选一，而是按**窗口宽度档位 × 屏幕形状**两轴判定，自动选择导航形态、内容宽度与分栏方式，同一套代码在手机、折叠屏、平板、车机和电视上都使用各自的合理布局。

## 2. 为什么改成响应式

首版实现只按**宽高比**分两档（手机 / 超宽屏），存在两类必然漏判：

| 缺陷 | 具体后果 |
| --- | --- |
| 只认形状、不看尺寸 | 电视 1920×1080（16:9 ≈ 1.78）被判为"横屏手机"，走底部导航——电视无触摸，底部栏体验差且浪费横向空间 |
| 无中间档位 | 平板、折叠屏展开、1024×600 小尺寸车机全部落进手机档，无法进入大屏布局 |
| 阈值单一 | 1920×720 车机在低密度下可能只算出 640dp 宽，纯宽度断点又会把手机误判成大屏 |

因此改为**两轴同时参与**：宽度档位回答"能容纳几栏"，宽高比回答"横向是否充裕"，任一轴充分即可升级到更宽的布局。

## 3. 断点定义（硬参数）

### 3.1 宽度档位（对齐 Material 3 WindowSizeClass 惯例值）

| 档位 | 宽度范围（dp） | 典型设备 |
| --- | --- | --- |
| `COMPACT` | < 600 | 手机竖屏、小屏手机横屏 |
| `MEDIUM` | 600 ~ 839 | 折叠屏展开、小平板、窄车机 |
| `EXPANDED` | 840 ~ 1439 | 平板横放、1080p/4K 电视、主流车机中控 |
| `LARGE` | >= 1440 | 超大屏电视、横放的高分辨率平板 |

### 3.2 屏幕形状（宽高比，与 density 无关）

| 形状 | 宽高比 | 说明 |
| --- | --- | --- |
| `PORTRAIT` | < 1.15 | 竖屏 |
| `LANDSCAPE` | 1.15 ~ 2.29 | 16:9 电视、平板横放、手机横屏 |
| `ULTRA_WIDE` | >= 2.30 | 星越L 中控 1920×720 ≈ 2.67 |

选 1.15 / 2.30 的理由：手机横屏最大约 2.25（20:9），车机 2.67，2.30 落在两者之间两侧均有安全余量；竖屏手机约 0.45，远小于 1.15。

### 3.3 判定结果组合

| 导航形态 | 触发条件 | 内容最大宽度 |
| --- | --- | --- |
| `BOTTOM_BAR` | `COMPACT` 且非超宽屏 | 不限 |
| `RAIL`（88dp，图标+小字） | `MEDIUM` / `EXPANDED`，或任意宽度但超宽屏 | MEDIUM 定 720dp，其余 1120dp |
| `RAIL_EXPANDED`（200dp，图标+文字横排） | `LARGE` 且非超宽屏 | 1440dp |

| 子布局 | `STACKED` / `SINGLE_COLUMN` | `SPLIT` / `TWO_PANE` |
| --- | --- | --- |
| 全屏播放器 | 竖屏，或 `COMPACT` 横屏 | 超宽屏，或横向且宽度 ≥ `MEDIUM` |
| 歌单详情 | `COMPACT`；`MEDIUM` 竖屏 | 超宽屏；`MEDIUM` 横屏；`EXPANDED` 及以上 |

## 4. 典型设备映射（判定结果）

| 设备 / 可用窗口 | 宽 × 高（dp） | 档位 | 形状 | 导航 | 播放器 | 歌单详情 |
| --- | --- | --- | --- | --- | --- | --- |
| 手机竖屏 | 393 × 851 | COMPACT | PORTRAIT | 底部栏 | 堆叠 | 单列 |
| 手机横屏 | 891 × 411 | EXPANDED | LANDSCAPE | 侧栏 | 分栏 | 双栏 |
| 折叠屏展开 | 673 × 841 | MEDIUM | PORTRAIT | 侧栏 | 堆叠 | 单列 |
| 平板横放 | 1280 × 800 | EXPANDED | LANDSCAPE | 侧栏 | 分栏 | 双栏 |
| 1080p 电视（1.5 倍密度） | 1280 × 720 | EXPANDED | LANDSCAPE | 侧栏 | 分栏 | 双栏 |
| 1080p 电视（2 倍密度） | 960 × 540 | EXPANDED | LANDSCAPE | 侧栏 | 分栏 | 双栏 |
| 4K 电视（3 倍密度） | 1280 × 720 | EXPANDED | LANDSCAPE | 侧栏 | 分栏 | 双栏 |
| 大屏电视 | 2560 × 1440 | LARGE | LANDSCAPE | 展开式侧栏 | 分栏 | 双栏 |
| 星越L 中控 1920×720（240dpi） | 1280 × 480 | EXPANDED | ULTRA_WIDE | 侧栏 | 分栏 | 双栏 |
| 星越L 中控（低密度） | 960 × 360 | EXPANDED | ULTRA_WIDE | 侧栏 | 分栏 | 双栏 |
| 小尺寸车机 | 1024 × 600 | EXPANDED | LANDSCAPE | 侧栏 | 分栏 | 双栏 |
| 窄车机（超宽） | 640 × 240 | MEDIUM | ULTRA_WIDE | 侧栏 | 分栏 | 双栏 |

### 目标屏幕硬参数（吉利星越L 2024 款长风版）

| 项 | 值 |
| --- | --- |
| 中控屏尺寸 / 分辨率 / PPI | 12.3 英寸 / 1920 × 720 / 167 PPI |
| **宽高比** | **1920:720 = 8:3 ≈ 2.67:1** |
| 副驾屏 / 仪表屏 | 同为 12.3 英寸 1920×720 |
| 芯片 / 系统 | 高通骁龙 8155 / 银河OS 2.0 |

> 数据来源：汽车之家参数配置页、ZOL、车讯网。**运行时实际 `wm size` / `wm density` 必须在车机上用 `adb shell` 采集**，本表以 1920×720 为设计基准。

## 5. 非目标（这次不做）

- 不改手机版（`mobile` 变体）在竖屏下的任何布局与交互。
- **不做系统化的遥控器 / 方向盘按键焦点导航**：侧栏导航已加焦点高亮（`onFocusChanged` + accent 描边），但列表项、按钮的 D-pad 焦点顺序**未验证**，不作为本次交付项。
- 不为副驾屏、仪表屏、AR-HUD 做独立布局。
- 不引入 `material3-window-size-class` 等新依赖（属 AGENTS.md 第 6 节"必须先问人"），断点由自有纯函数实现。
- 不做多窗口 / freeform 分屏适配。
- 不做列表多列排版（超宽屏已通过限宽控制行宽，多列留待后续）。

## 6. 用户可见行为

| 步骤 | 用户操作 | 期望结果 |
| --- | --- | --- |
| 1 | 手机竖屏启动 | 与改造前完全一致：底部导航、单列歌单、堆叠播放器 |
| 2 | 平板 / 电视启动 | 左侧竖排导航，内容区居中限宽；LARGE 档侧栏显示文字标签 |
| 3 | 车机启动 tvcar 版 | 左侧窄侧栏，内容不横贯整屏 |
| 4 | 电视用遥控器移动焦点 | 侧栏当前焦点项有 accent 描边与底色 |
| 5 | 车机进入歌单详情 | 左信息右列表，歌曲行保持可读宽度 |
| 6 | 车机打开全屏播放器 | 左封面右控制，唱片按高度收缩为 190dp 不溢出 |
| 7 | 播放中返回列表 | 迷你播放器限宽居中（RAIL 720dp / RAIL_EXPANDED 840dp） |

## 7. 数据与接口

- 无网络接口、无音源脚本变化、无持久化变更。
- 判定层：`app/src/main/java/cn/toside/music/nativeapp/domain/ui/DisplayProfile.kt`
  - `ResponsiveLayoutResolver.resolve(widthDp, heightDp): LayoutSpec` —— 纯函数，非法输入（0 / 负数 / NaN / Infinity）统一返回 `FALLBACK`（等同手机竖屏）。
  - `LayoutSpec` 字段：`widthClass`、`aspect`、`navigation`、`playerLayout`、`detailLayout`、`contentMaxWidthDp`、`miniPlayerMaxWidthDp`、`isCompactHeight`。
  - 宽度值用 `Float`（dp 数值）而非 Compose 的 `Dp`，保持 domain 层零 UI 依赖，可在 JVM 单测直接断言。

## 8. 实现要点

- `AppNavigation`：`BoxWithConstraints` 取实际宽高 → `resolve` → 三形态分流。`BOTTOM_BAR` 仍为原 `Scaffold` + `BottomNavBar`（手机路径零改动）；其余形态为 `Row` + `WideNavigationRail` + 居中限宽内容。
- 内容限宽：`min(规格上限, 实际可用宽)`。窄屏不会被强行截窄，超宽屏两侧自然留白；不再使用硬编码常量。
- `WideNavigationRail`：`expanded` 参数控制 88dp / 200dp 两种形态；新增遥控器焦点高亮（电视必需，否则用户不知道焦点在哪）。
- `FullPlayerSheet`：抽出 `PlayerTopBar` / `HeroArea` / `PlayerSeekBlock` / `PlayerControlsBlock` 四个子块，`STACKED` 与 `SPLIT` 复用同一套控件；唱片直径按高度取 190 / 280 / 310dp。
- `VinylHeroView`：新增 `discSize` 参数，内部按 310dp 基准等比缩放（唱片、中心标、唱臂、纹路半径），避免定尺溢出。
- `PlaylistDetailScreen`：`TWO_PANE` 时左信息（可独立滚动，防矮屏溢出）+ 右列表；歌曲条目抽成 `LazyListScope.songListItems` 扩展，两种布局共用。
- 判定是纯函数，UI 只消费结果，阈值不散落在 Composable 里。

## 9. 验收条件

**已通过**

- [x] `./gradlew testDebugUnitTest` 全绿：单测 133 → 161（`DisplayProfileTest` 13 → 28 项）。
- [x] 宽度断点边界：599→COMPACT、600→MEDIUM、839→MEDIUM、840→EXPANDED、1439→EXPANDED、1440→LARGE。
- [x] 宽高比边界：1.14→PORTRAIT、1.15→LANDSCAPE、2.29→LANDSCAPE、2.30→ULTRA_WIDE。
- [x] 电视 1280×720 / 960×540 均判 `RAIL`（修复首版"电视走底部栏"的缺陷）。
- [x] 超宽屏在 `COMPACT`（560×210）与 `MEDIUM`（640×240）宽度下仍强制 `RAIL`。
- [x] 1024×600 判 `EXPANDED` + 双栏（修复首版漏判）。
- [x] 非法输入（0 / 负数 / NaN / Infinity）兜底 `FALLBACK`，不抛异常。
- [x] `./gradlew assembleDebug` 构建成功，两变体均产出；tvcar `lib/` 仅 `armeabi-v7a`，mobile ABI 集合未变。

**未验证（无设备）**

- [ ] 手机竖屏布局与改造前一致（代码层面保留原路径，未经截图对照）。
- [ ] 车机 / 电视侧栏、限宽内容、播放器分栏、双栏歌单的实际观感。
- [ ] 电视遥控器焦点在列表项与按钮上的可达性与顺序。

## 10. 怎么测

**单元测试**

```bash
./gradlew testMobileDebugUnitTest --tests "*DisplayProfileTest*"
```

覆盖：四档宽度边界、三种形状边界、12 类真实设备映射、非法输入、子布局决策。

**构建**

```bash
./gradlew testDebugUnitTest assembleDebug
```

**真机**

```bash
adb -s <serial> install -r app/build/outputs/apk/tvcar/debug/app-tvcar-debug.apk
adb -s <serial> shell wm size        # 记录实际分辨率
adb -s <serial> shell wm density     # 记录实际密度
```

按第 6 节逐条核对，截图归档 `test-results/adb/YYYY-MM-DD-tvcar-ui/`。车机侧流程见 [runbooks/tvcar-galaxyos-sideload.md](../runbooks/tvcar-galaxyos-sideload.md)。

## 11. 风险与回滚

- 风险：车机 `densityDpi` 与 167 PPI 换算差异会改变 dp 尺寸，但**宽高比不变**，形状判定稳定；宽度档位可能跨档（如 960 vs 1280 同为 EXPANDED，不影响结果）。主要风险在字体与控件绝对尺寸是否偏小，需真机目测。
- 风险：`TWO_PANE` 左栏在 640dp 宽的超宽屏车机上仅约 269dp，封面 168dp 仍可容纳，但描述区文字会较早换行。
- 风险：侧栏与迷你播放器同时占左侧空间，需真机确认不遮挡内容。
- 回滚：`git revert` 本分支提交即可；或仅将 `ResponsiveLayoutResolver.resolve` 改为恒返回 `FALLBACK`，UI 自动回到手机竖屏布局，`BottomNavBar` 原实现未改动。
