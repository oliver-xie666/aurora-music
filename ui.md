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

## Song actions
- Long-pressing a song row in a playlist, the search results, or the liked list opens a bottom action sheet: cover, title, artist, album and source badge on top, then the available actions. A single tap always plays; long-press never replaces it.
- Actions are grouped as: download (with an inline quality picker), play next, and favourite/unfavourite. Actions that the current build cannot honour must be absent rather than shown disabled.
- Download is hidden entirely until the download capability is enabled; the sheet still offers play-next and favourite.
- The sheet dismisses on backdrop tap, system back, "取消", or after an action completes.

## Downloads
Entry and structure
- Entry sits on the "我的" page as a card that shows the completed count; it appears only when the download capability is enabled.
- The manager is a full-screen view with a fixed back bar and the title "下载管理", using the same glass cards, accent colour and typography as the rest of the app.

Overview and filters
- The overview card leads with "<n> 首已下载" and "共占用 <size>", followed by compact counters for 下载中 / 等待 / 失败 — plus a 暂停 counter that only appears when paused tasks exist, so the card never disagrees with the 下载中 filter chip. One line below names the storage location (`Music/Aurora`).
- Filter chips: 全部 / 下载中 / 已完成 / 失败, each showing its count. The selected chip uses the accent tint at 16% alpha with a 60% accent border.

Rows
- Each row shows a 50dp rounded cover (a completed task overlays a check mark), the song title, the artist, and a status line: running tasks show percentage, transferred/total and speed with a 2dp progress bar; completed tasks show quality and file size; failed tasks show the failure reason in the error colour.
- The row's trailing control is state-dependent: pause while running, play to resume when paused or queued, refresh to retry on failure, check when completed. A vertical-dots menu offers pause/resume/retry plus a destructive 删除.
- Deleting a completed task also removes the saved file; every delete goes through a confirmation dialog that names the file and states it cannot be undone.

Behaviour
- At most two downloads run concurrently; the rest stay queued and report 等待下载.
- Pausing keeps the partial file so resuming continues from the written byte; the same applies after the process is restarted.
- A foreground notification reports the overall progress and opens the manager when tapped. It disappears once the queue is idle.
- When a resolved address keeps failing mid-transfer, the task silently retries once against the same song on another platform before it reports a failure, so a single dead CDN does not force the user to change quality and start over.
- Empty states are explicit per filter ("还没有下载的歌曲", "没有进行中的下载" …) and never show placeholder rows.

## Settings — capability code
- A "口令码" section sits directly below source management. While disabled it shows a numeric input plus a 确认 button; the button stays disabled until a source has been imported.
- Submitting an incorrect or unusable code reports the reason inline and does not change state.
- Once accepted, the section switches to a static "已启用" state and the app reloads so that download entries appear across the interface.

## Honest data and verification
All visible songs, playlists, covers, and play counts are parsed from actual provider responses. Never insert fixtures to hide empty states. Unofficial platform endpoints can break independently. Compilation/unit tests are not live service or device verification; emulator/device testing is still needed for QuickJS and audio behavior. Keep a bounded in-memory diagnostic buffer and expose copy actions in Settings and the full-player error state.
