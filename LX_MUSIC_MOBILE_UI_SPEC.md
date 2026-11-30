# Aurora Music Android UI Specification (V1)

## Product scope
Aurora Music is an Android-native player shell and host for user-provided LX Music Mobile source scripts. It does not bundle music catalogs or invent demo data. Network data shown must come from provider responses; absent or failed data is shown as an empty/error state.

## Discovery
- Compact brand header; no song search results or chart rows on this screen.
- Platform sections use the LX Music Mobile source names: 酷我、酷狗、QQ、网易云、咪咕. `local` is a local source and is not an online recommendation provider.
- Show recommendations for every public provider independently of custom source imports. Pull-to-refresh reloads all provider sections; one provider failing does not hide playlists returned by others.
- A playlist card opens its playlist. “打开歌单” opens a dialog that asks for the playlist platform, link or ID, and then parses the matching provider. Cross-provider playlist parsing is unsupported, as in LX Music Mobile. The current adapters support recommendation/detail for Kuwo and NetEase, and recommendations for KuGou and QQ Music; Migu and other not-yet-implemented detail APIs show an explicit unavailable/empty message, never fabricated cards.
- Distinguish loading, no data, unsupported provider, and request error. Provide retry where meaningful.

## Source and playback
- Settings keeps a persistent multi-source manager: each local/online import is saved as a distinct package, the user can enable one active package or delete any package (with confirmation), and active package/origin/provider details are shown. Removing the active package clears its runtime and returns to no active source; it does not delete favorites or settings. Script imports never overwrite other package files.
- LX source script initialization requires `lx.send(lx.EVENT_NAMES.inited, { sources: ... })`; `lx.on(lx.EVENT_NAMES.request, ...)` must return a Promise. QuickJS is not Node/browser; source scripts requiring unsupported host globals may fail. Provide `console` forwarding for scripts that log during init.
- Playback is only available when a source returns a valid audio URL or an explicitly implemented native fallback does so. Report the actual resolver/player error; never report a failed source as successful playback.
- External provider endpoints are unofficial and can change. Platform adapters are best-effort and must not silently substitute unrelated song search results.

## UI design
- Compose + Material 3, system-bar-aware compact header, four theme modes and five accent swatches.
- Active source card clearly differentiates online/local origin.
- Playlist opening flow: platform selection → URL or ID entry → parse/loading/error → real playlist title and songs → play one or all.

## Verification
JVM tests/build compilation do not verify live source scripts, provider endpoints, audio streams, or runtime UI. Those require an Android device/emulator and live network; state those limitations explicitly.
