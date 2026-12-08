# ADR-0003：播放内核采用 Media3 ExoPlayer

- **状态**：已采纳（代码在跑，2026-12-04 真机验证 PASSING）
- **日期**：2026-12-02（提交 `598b704` 用 Media3 替换 MediaPlayer，本 ADR 为事后补记）
- **决策者**：项目作者

## 背景

需求覆盖：切歌不中断、seek、下载完成后播放本地 `content://` 文件、音频请求需要自定义 `Referer`/`User-Agent`（多数平台直链缺头就 403）、后台播放配合通知栏与 MediaSession、以及"切歌不重建实例"以避免起播延迟。

## 决策

播放内核使用 `androidx.media3:media3-exoplayer:1.4.1`，数据源用 `media3-datasource-okhttp`；封装在 `NativeAudioPlayer`，对外只暴露项目自己的 `PlaybackEngine` 接口，UI 不接触 media3 类型。

## 替代方案与否决理由

| 方案 | 为什么没选 |
| --- | --- |
| `android.media.MediaPlayer` | 自定义请求头困难（需要反射或代理）；实例状态脆弱，历史上出现过非法调用导致的崩溃；与 MediaSession 集成要自己补一大截 |
| 自研解码管线（AudioTrack + 解码库） | 工期与维护成本远超收益，格式兼容性还不如 ExoPlayer |
| 直接依赖 音源脚本的 track-player（RN 侧） | 本项目是原生 Compose，跨端封装反而增加一层不稳定性 |

## 后果

- **正面**：切歌复用实例、`content://` 与 http 统一走 `DefaultDataSource`、请求头随 datasource 下发、MediaSession/通知集成成本低。
- **负面**：包体增加约数 MB；`DefaultDataSource.Factory` 必须传入 OkHttp 工厂，否则本地文件报 `Malformed URL`（踩过）；media3 大版本升级需回归播放与后台。
- **触发重议的条件**：需要 HLS/DASH/DRM，或 media3 与 Compose/TargetSDK 升级发生冲突时。

## 相关代码

- `app/src/main/java/cn/toside/music/nativeapp/data/player/NativeAudioPlayer.kt`
- `app/src/main/java/cn/toside/music/nativeapp/data/player/PlaybackEngine.kt`
- `app/src/main/java/cn/toside/music/nativeapp/data/network/AudioRequestHeaders.kt`
