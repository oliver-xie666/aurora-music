# ADR-0001：用 QuickJS 执行 音源脚本 音源脚本

- **状态**：已采纳（2026-12-04 真机验证：脚本加载、`lx inited`、切源、取链均通）
- **日期**：2026-11-30（初始提交即引入，本 ADR 为事后补记）
- **决策者**：项目作者

## 背景

Aurora Music 生态的音源能力以 **JavaScript 脚本**分发：脚本声明 provider、实现搜索/歌单/取链，通过 `lx.request` 发网络请求，初始化时 emit `lx.EVENT_NAMES.inited`。若只为五个平台各写一套原生解析，一旦平台改接口就要发版；而社区脚本可以单独更新。

## 决策

内置 QuickJS（`io.github.dokar3:quickjs-kt:1.0.0-alpha13`）作为脚本宿主。`SourceEngine` 是接口，`QuickJsSourceEngine` 负责：加载脚本、注入 `lx` 对象、把 `lx.request` 桥接到 OkHttp（含 headers/method/form/body）、把 Promise 结果回传给 Kotlin 协程。

## 替代方案与否决理由

| 方案 | 为什么没选 |
| --- | --- |
| 纯原生解析（每个平台一套） | 平台接口变化频繁，改一次发一次版；且社区已有成熟脚本生态 |
| WebView 里跑 JS + JS Bridge | 需要 Activity/WebView 生命周期，后台取链时不可用；内存开销大 |
| J2V8 / V8 绑定 | 包体与构建复杂度更高，QuickJS 更轻且足够跑脚本 |
| 服务端代跑脚本 | 引入服务器成本与隐私问题，离线场景直接失效 |

## 后果

- **正面**：音源可热更新，社区脚本即插即用；原生只维护桥接层。
- **负面**：
  - `quickjs-kt` 仍是 `alpha` 版本，升级需回归。
  - 脚本运行环境**不是浏览器**：没有 `fetch` / `XMLHttpRequest` / Node API，脚本用到就报错。
  - 脚本质量不可控（社区二改版常见返回值未解码，例如歌手名里 `\u0026` 字面量），App 侧需要做防御性清洗。
  - 用户导入的脚本无沙箱审计，需在 UI 上提示"仅使用可信来源"。
- **触发重议的条件**：`quickjs-kt` 停止维护，或需要多脚本并发隔离时。

## 相关代码

- `app/src/main/java/cn/toside/music/nativeapp/data/engine/QuickJsSourceEngine.kt`
- `app/src/main/java/cn/toside/music/nativeapp/data/engine/SourceEngine.kt`
- `app/src/main/java/cn/toside/music/nativeapp/data/repository/SourceRepository.kt`
