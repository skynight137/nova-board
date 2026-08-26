# Clipboard and GIF sharing

## Product boundary: image retention

Image clipboard history is opt-in, defaults off for new installs, and must never *passively* capture image bytes while disabled. Clipboard images can contain sensitive content. The one exception is the explicit share target: sharing content to NovaBoard from another app is direct user intent and stores the image regardless of the passive preference (incognito still blocks). Translation UI is not part of the product surface — do not reintroduce translation controls without a new product/privacy decision.

## Durable storage

Store copied image bytes in app-private storage and expose them through the app's own non-exported content provider; provider-owned clipboard URIs are legacy input only. Clipboard provider grants can expire across process restarts and reboots while `InputContentInfo` still needs a readable content URI. Copy new and legacy URIs during capture/load, rewrite migrated entries to the app-owned URI, and delete retained files when entries are deleted or trimmed.

## Share target (save from other apps)

NovaBoard is a system share target so users can share a photo (or text) from another app (e.g. gallery) straight into clipboard history. `ShareReceiverActivity` (`clipboard/ShareReceiverActivity.kt`) is a no-UI activity (`Theme.NoDisplay`, empty `taskAffinity`, `excludeFromRecents`) registered in the manifest for `ACTION_SEND` (`image/*`, `text/plain`) and `ACTION_SEND_MULTIPLE` (`image/*`). Because shared `content://` grants only live for the lifetime of the receiving activity, it copies bytes into app-private storage synchronously in `onCreate` before calling `finish()`.

- Storage goes through `ClipboardHistoryManager.addSharedImage` / `addSharedText` (companion). These express explicit user intent, so shared images are kept regardless of the passive `IMAGE_CLIPBOARD_HISTORY` preference; incognito mode still suppresses storage (checked in the activity for the toast and again in the manager).
- Persistence is delegated to the pure `ClipboardPersistence.addEntry(raw, candidate, maxUnpinned)`, which assigns the next id, skips a consecutive duplicate (returns null), prepends, trims unpinned entries, and reports evicted image URIs so the caller deletes their files. Unit-tested directly.
- Multi-image shares are capped at `AppConfig.SHARE_MAX_IMAGES = 10`.
- The running IME's in-memory history goes stale when the share target writes to the prefs file, so `NovaBoardService.openClipboard` calls `clipboardHistory.reloadFromStorage()` after the panel's change listener is registered; the panel refreshes when the worker reload completes.

## Item row UI

- Pin indicator is visible only when pinned (no faded dual-state pin); a three-dot (`ic_more`) button opens a per-item overflow menu.
- `ClipboardAdapter` reports overflow via `onOpenItemMenu(item)`; `ClipboardPanel` inflates the menu into an in-panel scrim overlay with a scrollable preview plus Paste / Pin·Unpin / Search web / Delete actions. Search web is hidden for image clips.
- The menu renders inside the clipboard panel as a scrim `FrameLayout` — NOT a `PopupWindow` (see overlay host rule).
- `ClipboardPanel` must be constructed with `ThemeManager.keyboardContext(service)`, not the raw service context: InputMethodService is not AppCompat, so night mode resolves only through a configuration-bound context; the raw context yields the light palette in dark mode.
- Clipboard search is a two-step in-panel takeover: tapping the search icon hides the result rows and shows an embedded NovaBoard keyboard (system soft-input disabled on focus, since Android cannot launch the same active IME to type into an EditText hosted inside that IME). Only the search bar + keyboard are visible until the user presses Enter, which commits to the RESULTS state — the keyboard is hidden and the filtered rows render full-panel (clean, like first open). Returning to NORMAL clears the search query so the full list shows. Route the embedded keyboard's character/backspace/symbol actions to the search field.
- Panel image previews decode off the UI thread and downsampled (inline `inSampleSize` against a target px, GIF bytes capped at 8 MB before decode). The IME process has a tight heap and full-resolution `setImageURI`/`decodeStream` OOM-kills the keyboard when many large image clips / gif previews scroll into view; `ClipboardAdapter.loadImage` and `GifPanel.decodeSampled`+`readCapped` are the OOM-safe paths.

## GIF insertion in unreliable editors

- Some editors (terminals, fullscreen/extract-mode fields) report `image/*` support but destabilize the IME when `commitContent` runs, crashing and rebinding the service ("close then reattach" loop). They do not behave like conversation editors.
- `NovaBoardService.insertGif` treats `isFullscreenMode()`, conversation-editor classification, and unsupported mime types as a trigger to send the GIF URL as text (`sendGifLinkFallback`) instead of attempting `commitContent`.
- Every GIF commit/download callback is wrapped in `runCatching` so no exception escapes to the main thread; `commitGifFile` also falls back to the link on any failure.
- `openGif` never blocks opening for unsupported editors — the panel opens everywhere; when the target lacks `image/gif` support (or is fullscreen), insertion falls back to the link and a `gif_link_only` hint toast explains it. Keep the panel's search field unfocused on open so the input connection stays with the target editor; the embedded keyboard types into it via direct `append`. The GIF search keyboard is focus-gated: it appears only while the search field is focused (grid shrinks above it while typing) and is dismissed (`clearFocus` + hide) when the user commits with Enter, so results render full-panel. The grid uses the full panel height when not searching.

## GIF cache lifecycle

GIF share cache files stay valid for the full URI handoff window: target editors consume committed content-provider URIs asynchronously, so a later selection must not revoke an earlier handoff. Prune only expired files (younger than retention period survive); keep provider validation restricted to the generated GIF file namespace.

## GIF list loading robustness

- `GifClient` (`android/.../gif/GifClient.kt`) caches results in an LRU keyed by `query#page` (`AppConfig.GIF_CACHE_MAX_ENTRIES = 64`). Repeating a page (re-search, scroll-back) returns cached data with no API hit — this conserves the Klipy ~100 req/window quota.
- Three distinct error states, surfaced by `GifPanel`:
  - `gif_not_configured` — `BuildConfig.KLIPY_API_KEY` empty → `GifClientException.NotConfigured`.
  - `gif_rate_limited` — HTTP 429 → `GifClientException.RateLimited` (new); shows "GIF limit reached — try again shortly." so users don't mistake it for a connection error.
  - `gif_error` — any other failure (HTTP non-2xx, unparseable JSON) → "Unable to load GIFs. Check your connection and try again."
- `GifPanel` debounces scroll load-more (`AppConfig.GIF_LOAD_MORE_DEBOUNCE_MS = 250`) via a main-looper `Handler`, so a single fling can't fire a burst of requests; the pending callback is cleared in `dismiss()`.
- Logging tag `NovaBoardGif` (`GifClient`) / `NovaBoardGifPanel` (`GifPanel`): logs request, `code=... ratelimit=<remaining>/<limit>`, cache hits, rate-limit/HTTP/JSON failures, and item counts. The API key is redacted in logs; HTTP-failure lines additionally record the request URL with the key replaced by `<redacted>`, `cf-ray`/`cf-cache-status`, and a bounded body slice — this URL line is what exposed the 422 template bug below.
- Klipy request shape: `GET api/v1/{key}/gifs/trending` and `.../gifs/search?q=...`, params `page` (default 1) and `per_page` (pinned to `AppConfig.GIF_PER_PAGE = 24`). Rate-limit headers: `x-ratelimit-limit`, `x-ratelimit-remaining`. `GifClient.endpoint()` is the single place that builds the Klipy URL.
- Klipy response shape: every `file.{hd,md,sm}` variant (`gif`/`webp`/`jpg`/`mp4`/`webm`) carries `url`, `width`, `height`, `size`. `GifItem` keeps the chosen preview variant's `width`/`height` (0 when absent).
- GIF grid is a 3-span `StaggeredGridLayoutManager` (`GifPanel` + `GifAdapter`): each tile's height is derived from the API aspect ratio (`spanWidth * h/w`, clamped 64–220dp, 116dp fallback) with `FIT_CENTER` — no center-cropping. Preview binds are tag-guarded (`image.tag == item.slug`) because RecyclerView recycles cells under async loads. Do not wrap the grid in a ScrollView (breaks recycling).

## Klipy 422 postmortem: `$Object.CONST` template trap

- 2026-08-26: GIF panel failed with HTTP 422 `{"errors":{"per_page":["The per page must be an integer."]}}`. Root cause: `"per_page=$AppConfig.GIF_PER_PAGE"` — Kotlin parses `$AppConfig` as an interpolation of the object reference (`toString()` → `com.novaboard.ime.AppConfig@<hash>`) and `.GIF_PER_PAGE` as literal trailing text, so the request sent `per_page=com.novaboard.ime.AppConfig@f6975fb.GIF_PER_PAGE`. This compiles without error; property access in templates always needs braces: `${AppConfig.GIF_PER_PAGE}`.
- The same bug silently broke GIF sharing: `content://$AppConfig.GIF_SHARE_AUTHORITY/...` in `NovaBoardService.commitGifFile` produced a bogus authority. Both fixed 2026-08-26.
- Guard: `GifClientTest.endpointEmbedsPerPageAsIntegerLiteral` pins the exact endpoint strings. When touching any string template that embeds `AppConfig` (or any `object`) members, grep for `\$AppConfig\.` — a match is a bug.
- Debugging lesson: when a server rejects a request, capture the exact bytes/URL the app actually sends FIRST. Curl/env/TLS/MITM probes consumed hours; one logged URL line exposed the bug instantly.
