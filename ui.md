# Aurora Music — UI and Interaction Specification

## Discovery page
- Show a compact title and recommendation sections for five LX Music Mobile platforms (`kw` 酷我音乐, `kg` 酷狗音乐, `tx` QQ音乐, `wy` 网易云音乐, `mg` 咪咕音乐), all independent from installed playback source scripts. The `local` source is not an online recommendation platform.
- Do not show song-search results or fabricate recommendation cards on this page. Loading, “暂无数据”, unsupported endpoint, and network failure are distinct states.
- Pull down to refresh recommendations across all platform sections. A provider request failure leaves that provider section's explicit unavailable message and does not hide other providers' returned playlists.
- “打开歌单” opens a simple flow: choose source platform → paste platform playlist URL or type its ID → parse → show returned playlist title and songs → play one/all. Like LX Music Mobile, do not assume cross-source playlist links can be parsed. When a provider's detail API is not implemented, tell the user rather than presenting fake results.

## Source configuration and playback
- Online source URLs and local JS imports remain separate. Every successful import is appended as a separate installed-source row; importing another script must not overwrite the previous entry. Each row shows origin, version, supported providers and whether it is active. Users can activate or delete any stored source; deletion is confirmed and removing the active source closes its runtime. Settings has separate copy buttons for source and playback diagnostic logs; redact URL paths/query parameters and credentials before copying.
- Source import requires a valid LX Mobile script: initialization must emit `lx.EVENT_NAMES.inited`, and request handlers return Promises. Surface script/runtime errors to users. QuickJS does not provide all browser/Node APIs.
- Only play when an imported source or native adapter returns an audio URL. Surface resolver and native player failures with useful details.

## Honest data and verification
All visible songs, playlists, covers, and play counts are parsed from actual provider responses. Never insert fixtures to hide empty states. Unofficial platform endpoints can break independently. Compilation/unit tests are not live service or device verification; emulator/device testing is still needed for QuickJS and audio behavior. Keep a bounded in-memory diagnostic buffer and expose copy actions in Settings and the full-player error state.
