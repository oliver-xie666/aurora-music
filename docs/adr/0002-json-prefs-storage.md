# ADR-0002：状态持久化用 SharedPreferences + JSON 字符串

- **状态**：已采纳（存在已知上限，见"触发重议"）
- **日期**：2026-11-30（初始提交即引入，本 ADR 为事后补记）
- **决策者**：项目作者

## 背景

需要持久化的东西：主题、强调色、音质偏好、下载目录与并发数、收藏列表、下载任务队列、已安装音源与当前激活音源、URL 缓存。数据量都很小（收藏 200 条量级），没有跨表查询需求，也不涉及多进程并发写（`:crash` 进程只读崩溃文件）。

## 决策

统一用 `SharedPreferences` 存 key-value，复杂结构序列化成 JSON 字符串：

- `aurora_settings_prefs`：`favorite_songs`（JSON 数组）、`favorite_playlists`（JSON 数组，收藏歌单，与 `favorite_songs` 相互独立）、`theme_mode`、`pref_quality`、`download_folder`、`installed_sources`、`active_source_id`
- `aurora_download_prefs`：下载任务队列
- 大文件走文件系统：`filesDir/sources/<uuid>.js`（脚本）、`filesDir/latest_crash.txt`（崩溃现场）

## 替代方案与否决理由

| 方案 | 为什么没选 |
| --- | --- |
| Room / SQLite | 为几张"小表"引入 schema、迁移、DAO 与协程封装，成本远超收益；查询需求几乎为零 |
| DataStore（Proto / Preferences） | 迁移成本高（现有 prefs 要写转换），且项目尚未引入 Flow-first 的全局状态层 |
| 直接写文件 JSON | 要自己处理并发写与原子替换；prefs 的 `apply()` 已够用 |

## 后果

- **正面**：零依赖、调试直观（`run-as` 直接看 xml）、实现快。
- **负面**：
  - **全量序列化**：每次收藏变化都重写整个 `favorite_songs` 数组，200 条量级没问题，上千条会明显卡顿。
  - **无事务**：多字段更新靠一次 `edit()` 批量提交，跨 prefs 文件的操作不具备原子性。
  - **无迁移框架**：字段改名/结构变更必须手写兼容读取（先读新 key，回退旧 key）。
  - `apply()` 是异步落盘，进程被杀有极小概率丢最后一次写入。
- **触发重议的条件**：收藏超过 ~1000 条、需要按条件查询（如按平台筛选历史）、或需要跨设备同步时，改用 Room 并写 ADR 取代本篇。

## 相关代码

- `app/src/main/java/cn/toside/music/nativeapp/data/repository/SettingsRepository.kt`
- `app/src/main/java/cn/toside/music/nativeapp/data/download/DownloadRepository.kt`
- `app/src/main/java/cn/toside/music/nativeapp/data/repository/SourceRepository.kt`（`installed_sources` 的读写与迁移）
