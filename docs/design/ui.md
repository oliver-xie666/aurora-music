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
- Every song row also carries a vertical-dots control at its trailing edge that opens the same sheet, so the actions do not depend on the user discovering long-press. The dots and the long-press are the same entry point with the same contents.
- Actions are grouped as: download (with an inline quality picker), play next, and favourite/unfavourite. Actions that the current build cannot honour must be absent rather than shown disabled.
- Download is hidden entirely until the download capability is enabled; the sheet still offers play-next and favourite.
- The sheet dismisses on backdrop tap, system back, "取消", or after an action completes.

## Quality selection
- Quality options are derived from what the song's source actually reports, not from a fixed list: when the provider publishes per-song quality data, only those entries are offered. When the provider reports nothing, all four (标准 / 高品 / 无损 / Hi-Res) stay available, because the source script may still resolve them.
- A quality the platform cannot serve must not be offered as a dead option; if the choice is unavailable the row is omitted rather than disabled.
- The same picker is used by single-song download and by download-all, so the two never disagree.

## Playlist download
- The playlist detail action row gains a 下载全部 control beside 播放全部 and 收藏. It is only present when the download capability is enabled.
- Tapping it opens the quality chooser first; picking a quality enqueues every song in the playlist at that quality and dismisses the sheet. Songs already queued or completed at the same quality are skipped rather than duplicated.
- The result is reported honestly: an inline toast states how many songs were added, and says so plainly when nothing new was added because the whole playlist already existed at that quality.

## Downloads
Entry and structure
- Entry sits on the "我的" page as a card that shows the completed count; it appears only when the download capability is enabled.
- The manager is a full-screen view with a fixed back bar and the title "下载管理", using the same glass cards, accent colour and typography as the rest of the app.

Overview and filters
- The overview card leads with "<n> 首已下载" and "共占用 <size>", followed by compact counters for 下载中 / 等待 / 失败 — plus a 暂停 counter that only appears when paused tasks exist, so the card never disagrees with the 下载中 filter chip. One line below names the configured storage directory, so the user can always tell where files land.
- Filter chips: 全部 / 下载中 / 已完成 / 失败, each showing its count. The selected chip uses the accent tint at 16% alpha with a 60% accent border.
- 清空 appears at the far right of the filter row only while 已完成 is selected, so the bulk action can never be triggered from a filtered view where the user cannot see what would go. It always confirms with the exact number of files that will be deleted.

Rows
- Each row shows a 50dp rounded cover: completed tasks read the artwork embedded in the saved file first, then fall back to the album-image URL, so the list stays correct offline and matches the file on disk. A completed task overlays a check mark.
- Artwork is cached in memory by key, because a scrolling list re-composes the same row repeatedly and must not re-request the image each time.
- When the provider returned no album image at all, the cover is filled in afterwards by one metadata lookup, and by a one-off backfill pass for records saved before that lookup existed. Songs that no provider can illustrate keep the music-note placeholder rather than an empty box.
- The title and artist sit at the top; the status line below carries only transfer state — percentage, transferred/total and speed with a 2dp progress bar while running, file size when completed, the failure reason in the error colour when failed. Quality is deliberately absent from the row: it is a choice made at enqueue time, not a state the list needs to repeat.
- Tapping a completed row plays the saved file from local storage, with no network request and no source resolution. If the file has been removed outside the app, the tap reports it and returns the task to the failed state with "文件已被移除，请重新下载" instead of pretending to play. Tapping any other state does nothing; the trailing control is the only way to change it.
- The row's trailing control is state-dependent: pause while running, play to resume when paused or queued, refresh to retry on failure, check when completed.
- Both long-press and the vertical-dots menu open the same action list: pause/resume/retry according to state, 查看文件位置, and a destructive 删除. The two entry points must never offer different items.
- A failed row offers two ways out: 重试 keeps the chosen quality, 更换音质重试 opens a picker limited to the qualities this song actually declares and restarts from zero — a different quality is a different file, so the partial download is discarded. If another record already holds that song at the target quality, the two are merged instead of leaving two equivalent rows.
- 查看文件位置 hands off to the system file browser at the folder holding the downloaded file, so the user can rename, move or share it. The intent is only sent to a package that really is a file browser; when none accepts it, the path is copied to the clipboard and a file manager is opened, and only if that also fails does the app show the path with a copy action.

Behaviour
- Concurrency comes from Settings (1 to 5, default 1) and takes effect immediately: raising it starts queued tasks, lowering it lets running ones finish without starting new ones. The rest stay queued and report 等待下载.
- Pausing keeps the partial file so resuming continues from the written byte; the same applies after the process is restarted.
- A foreground notification reports the overall progress and opens the manager when tapped. It disappears once the queue is idle.
- When a resolved address keeps failing mid-transfer, the task silently retries once against the same song on another platform before it reports a failure, so a single dead CDN does not force the user to change quality and start over.
- Empty states are explicit per filter ("还没有下载的歌曲", "没有进行中的下载" …) and never show placeholder rows.

Local playback
- A downloaded song is playable without any online source: the saved file's own URI is handed to the player, and the song is labelled with a 本地 source badge wherever the source is shown.
- Playability is verified before the player is touched — the record must still open and be readable — because files can disappear from outside the app.
- Because the file is the only item in the queue, next/previous must not silently jump to an unrelated online track. The player reports the local item as the current song and keeps the rest of the queue untouched.
- Lyrics lookup for a local item is skipped rather than pointed at a platform that never served it; the player shows its normal no-lyrics state.

## Settings — download
- A "下载设置" section appears below the capability code, visible only once downloads are enabled.
- 同时下载数量: a 1 to 5 stepper with the current value spelled out, defaulting to 1. The number is a hard cap on parallel transfers, not a hint.
- 下载目录: the current directory is shown as a path row; tapping opens a chooser listing common locations (Music/Aurora by default, Music, Download/Aurora, Download) plus a free-text field for a custom relative path. Reject absolute paths, `..` segments and empty names with an inline message instead of silently rewriting them.
- Changing the directory only affects new downloads; files already saved keep their location and stay playable, and the manager keeps showing each task's own path.

## Settings — capability code
- A "口令码" section sits directly below source management. While disabled it shows a numeric input plus a 确认 button; the button stays disabled until a source has been imported.
- Submitting an incorrect or unusable code reports the reason inline and does not change state.
- Once accepted, the section switches to a static "已启用" state and the app reloads so that download entries appear across the interface.

## Honest data and verification
All visible songs, playlists, covers, and play counts are parsed from actual provider responses. Never insert fixtures to hide empty states. Unofficial platform endpoints can break independently. Compilation/unit tests are not live service or device verification; emulator/device testing is still needed for QuickJS and audio behavior. Keep a bounded in-memory diagnostic buffer and expose copy actions in Settings and the full-player error state.
