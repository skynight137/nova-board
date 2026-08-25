# Clipboard and GIF sharing

## Product boundary: image retention

Image clipboard history is opt-in, defaults off for new installs, and must never capture image bytes while disabled. Clipboard images can contain sensitive content. Translation UI is not part of the product surface — do not reintroduce translation controls without a new product/privacy decision.

## Durable storage

Store copied image bytes in app-private storage and expose them through the app's own non-exported content provider; provider-owned clipboard URIs are legacy input only. Clipboard provider grants can expire across process restarts and reboots while `InputContentInfo` still needs a readable content URI. Copy new and legacy URIs during capture/load, rewrite migrated entries to the app-owned URI, and delete retained files when entries are deleted or trimmed.

## Item row UI

- Pin indicator is visible only when pinned (no faded dual-state pin); a three-dot (`ic_more`) button opens a per-item overflow menu.
- `ClipboardAdapter` reports overflow via `onOpenItemMenu(item)`; `ClipboardPanel` inflates the menu into an in-panel scrim overlay with a scrollable preview plus Paste / Pin·Unpin / Search web / Delete actions. Search web is hidden for image clips.
- The menu renders inside the clipboard panel as a scrim `FrameLayout` — NOT a `PopupWindow` (see overlay host rule).
- `ClipboardPanel` must be constructed with `ThemeManager.keyboardContext(service)`, not the raw service context: InputMethodService is not AppCompat, so night mode resolves only through a configuration-bound context; the raw context yields the light palette in dark mode.
- Clipboard search needs an embedded NovaBoard keyboard inside the panel with system soft-input disabled on focus — Android cannot launch the same active IME to type into an EditText hosted inside that IME. Route its character/backspace/symbol actions to the search field and reserve layout space for its configured row count.

## GIF insertion in unreliable editors

- Some editors (terminals, fullscreen/extract-mode fields) report `image/*` support but destabilize the IME when `commitContent` runs, crashing and rebinding the service ("close then reattach" loop). They do not behave like conversation editors.
- `NovaBoardService.insertGif` treats `isFullscreenMode()`, conversation-editor classification, and unsupported mime types as a trigger to send the GIF URL as text (`sendGifLinkFallback`) instead of attempting `commitContent`.
- Every GIF commit/download callback is wrapped in `runCatching` so no exception escapes to the main thread; `commitGifFile` also falls back to the link on any failure.
- `openGif` never blocks opening for unsupported editors — the panel opens everywhere; when the target lacks `image/gif` support (or is fullscreen), insertion falls back to the link and a `gif_link_only` hint toast explains it. Keep the panel's search field unfocused so the input connection stays with the target editor; the embedded keyboard types into it via direct `append`.

## GIF cache lifecycle

GIF share cache files stay valid for the full URI handoff window: target editors consume committed content-provider URIs asynchronously, so a later selection must not revoke an earlier handoff. Prune only expired files (younger than retention period survive); keep provider validation restricted to the generated GIF file namespace.
