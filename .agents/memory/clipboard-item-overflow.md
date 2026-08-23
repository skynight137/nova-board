---
name: Clipboard item overflow menu
description: Clipboard rows show a pin indicator only when pinned and a three-dot menu with a scrollable preview and paste/pin/unpin/search-web/delete actions.
---

The clipboard item row no longer shows a faded pin button for unpinned items (that dual-state pin was confusing). Instead the pin indicator is visible only when the item is pinned, and a three-dot (`ic_more`) button opens a per-item overflow popup.

**Why:** The always-on pin icon with alpha 0.45 for unpinned items read as actionable but was ambiguous about state. The reference design separates state (pinned indicator) from actions (overflow menu).

**How to apply:**
- `clipboard_item.xml` — `btnPin` is `gone` unless `item.pinned`; `btnMore` opens the menu.
- `ClipboardAdapter` builds the popup from `clipboard_item_menu.xml`: a 160dp scrollable preview (`menuPreview`) plus actions Paste / Pin·Unpin / Search web / Delete. Search web is hidden for image clips.
- `ClipboardPanel` exposes `refresh()` and forwards `onTogglePin`, `onDelete`, and `onSearchWeb` to the service; `NovaBoardService.searchWeb` launches an `ACTION_VIEW` Google query with `FLAG_ACTIVITY_NEW_TASK`.
- The overflow popup is a `PopupWindow` anchored to `btnMore`, so it stays inside the IME panel surface (see IME overlay host).
