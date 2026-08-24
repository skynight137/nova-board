---
name: Clipboard item overflow menu
description: Clipboard rows show a pin indicator only when pinned and a three-dot menu with a scrollable preview and paste/pin/unpin/search-web/delete actions.
---

The clipboard item row no longer shows a faded pin button for unpinned items (that dual-state pin was confusing). Instead the pin indicator is visible only when the item is pinned, and a three-dot (`ic_more`) button opens a per-item overflow popup.

**Why:** The always-on pin icon with alpha 0.45 for unpinned items read as actionable but was ambiguous about state. The reference design separates state (pinned indicator) from actions (overflow menu).

**How to apply:**
- `clipboard_item.xml` — `btnPin` is `gone` unless `item.pinned`; `btnMore` opens the menu.
- `ClipboardAdapter` reports the overflow click via `onOpenMenu(item)`; `ClipboardPanel.showItemDetail` inflates `clipboard_item_menu.xml` into an in-panel scrim overlay with a 160dp scrollable preview (`menuPreview`) plus actions Paste / Pin·Unpin / Search web / Delete. Search web is hidden for image clips.
- `ClipboardPanel` exposes `refresh()` and forwards `onTogglePin`, `onDelete`, and `onSearchWeb` to the service; `NovaBoardService.searchWeb` launches an `ACTION_VIEW` Google query with `FLAG_ACTIVITY_NEW_TASK`.
- `ClipboardPanel` must be constructed with `ThemeManager.keyboardContext(service)`, not the raw service context, or its `getColor` calls resolve the light palette and the panel ignores dark mode (InputMethodService is not AppCompat, so night mode is applied only through a configuration-bound context).

## GIF insertion in unreliable editors
- Some editors (terminals, fullscreen/extract-mode fields) report `image/*` support but destabilize the IME when `commitContent` runs, which makes Android kill and rebind the service (the "close then reattach" loop). They do not behave like conversation/chat editors that accept rich content.
- `NovaBoardService.insertGif` treats `isFullscreenMode()` (plus conversation editors and unsupported mime types) as a trigger to `sendGifLinkFallback` (commit the GIF URL as text) instead of attempting `commitContent`.
- Every GIF commit/download callback is wrapped in `runCatching` so no exception can escape to the main thread and crash the IME; `commitGifFile` also falls back to the link on any failure.
- `openGif` must NOT block opening for unsupported editors (that made the user unable to send a GIF at all). The panel opens for every editor; when the target lacks `image/gif` support (or is fullscreen) `insertGif` already falls back to sending the GIF URL as text via `sendGifLinkFallback`. `openGif` shows the `gif_link_only` hint toast in that case so the user knows it will be shared as a link.
- The "close/reattach" loop was caused by a crash during `commitContent` (now wrapped in `runCatching` across the download and commit callbacks), not by the panel opening. Keep the GIF panel's search field unfocused so the IME's input connection stays with the target editor; the embedded search keyboard types into it via direct `append`.
- The overflow menu is rendered inside the clipboard panel (a scrim `FrameLayout` below the header, card anchored to bottom), NOT a `PopupWindow`. A `PopupWindow` from an IME anchor steals focus and makes the input method reattach in a loop, so the IME overlay host rule is enforced here.
