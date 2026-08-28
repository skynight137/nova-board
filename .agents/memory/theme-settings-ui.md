# Theme and settings UI

## IME theming constraints

- `InputMethodService` views do not follow `AppCompatDelegate` night-mode changes. Inflate the keyboard from a configuration-bound context for the selected mode (`ThemeManager.keyboardContext`) and rebuild the input view when the stored mode changes — the settings activity and the IME window resolve different resource configurations.
- Native keyboard button styles must avoid unresolved theme-dependent attributes: some Android 12 device IME windows (e.g. Redmi Note 9 Pro) fail to resolve `?attr/selectableItemBackgroundBorderless` during inflation and crash on the first toolbar button. Use concrete drawable/color resources; keep IME styles self-contained.
- Icon tint in IME-inflated layouts must use `android:tint`, not `app:tint`. Keyboard views inflate from the non-AppCompat `ThemeManager.keyboardContext`, so `app:tint` (AppCompat-only) is silently ignored and a black-fill drawable (e.g. `ic_more`, `ic_pin`) vanishes on dark rows. Toolbar icons set in code use `setColorFilter(kb_toolbar_icon)` and are unaffected. Likewise, a `GONE` child's `layout_weight` does not absorb space in a `LinearLayout`; keep a weighted always-visible spacer so trailing row buttons stay pinned to the right edge on image rows (see `clipboard_item.xml`).

## Cursor controls dispatch

Arrow buttons send the initial movement on touch-down only; repeats come from the repeat scheduler. Do not re-dispatch a click on touch-up for the same physical touch — that moves the cursor twice per press. Reserve click dispatch for non-touch activation such as accessibility actions.

## Settings dialogs and switches

- Keyboard colors do not propagate to Material settings dialogs automatically: define dialog surface, on-surface, control, status-bar, and navigation-bar roles explicitly in both `values` and `values-night`. Verify resolved `colorSurface`/`colorOnSurface`/activated-control colors in light and dark rather than trusting DayNight defaults.
- Preference toggles use the compact custom switch (`SettingsSwitch.kt`): circular knob, outlined rounded track, animated transitions, 52×30dp visual with a 44dp-high touch target hosted by the row. Keep the settings UI native Android Views.

## Emoji picker

Keep it a minimal system-emoji-only surface: no custom font selector, duplicate symbol section, category chrome, or third-party renderer. Deduplicate emoji data and render with platform fallback.

## Symbol layout switchers

Primary and secondary symbol pages place their layout switcher and backspace on the same row for the active number-row preference; build secondary symbols with the same number-row preference as primary so touch targets do not jump when toggling `{&=` ↔ `123`. Keep the four-row shape; order punctuation around the switcher row instead of adding/removing rows.

## In-IME panel layout

Panels (clipboard / gif / emoji) are in-view overlays rendered inside `keyboardSurface` (a FrameLayout that wraps hotkeys + `keyboardView` + `cursorRow`), so they cover only the keyboard region — never the prediction/suggestion strip above. The prediction strip (`suggestionBar`) stays visible and hosts the single shared search field + close button via `PanelSearchController`; the toolbar row only holds tool icons. `computePanelHeight()` returns `keyboardSurface.height`, which already includes the number row (in `keyboardView`) and the arrow/cursor row (when `SHOW_ARROW_KEYS` is on), so the overlay matches the keyboard exactly with no empty gap above the keyboard. Each panel attaches a `PanelSearchController.Sink` on show and detaches on dismiss; the active panel is the only sink driving the shared field.

The keyboard shown inside a panel while its search field is focused is the shared `PanelSearchKeyboard` (in `panel/`), not a bare `KeyboardView`. It mirrors the main IME keyboard: it honours `SHOW_NUMBER_ROW` and, when `SHOW_ARROW_KEYS` is enabled, renders the same cursor/arrow row above the keys (the caret moves within the shared search `EditText`). All three panels (clipboard/gif/emoji) must size the list bottom margin and the keyboard host height to include `PanelSearchKeyboard.arrowRowExtraHeight()` so the list never sits under the arrow row. The panel's `onClose` callback in `NovaBoardService` MUST call `panel?.dismiss()` before nulling the reference (emoji once omitted this and the panel never closed).

The emoji trigger was moved out of the keyboard bottom row into the toolbar (`btnEmoji`, gated by the repurposed `DEDICATED_EMOJI_KEY` preference, now labelled "Emoji button"). It opens the panel the same way as clipboard/gif (`onEmoji()`), so the three panels share one trigger style. The keyboard `lettersBottomRow` no longer carries an `EMOJI` key; `SPACE` flexWeight was expanded 4f→5f to fill the freed slot, yielding `[123][,][space][.][enter]`. `KeyType.EMOJI` is still defined and `KeyboardView.rebuildHitRects` still filters `EMOJI` keys via the now-inert `showEmojiKey` flag, but no layout emits an `EMOJI` key anymore so the filter is a no-op (left as-is to keep the change focused).

The panel search keyboard mirrors the main keyboard's hotkeys row. `HotkeyRow.kt`'s `HotkeyController.build` now takes an injectable `onAction: (HotkeyAction) -> Unit` (a `HotkeyAction` enum: ESC/TAB/DEL/HOME/END/F5/PGUP/PGDN); CTRL/ALT stay internal armed toggles. The main keyboard calls `build(...) { hotkeyController.dispatch(it) }`; `PanelSearchKeyboard` builds its own `HotkeyController` (no-op input-connection sends) and dispatches actions to the local search `EditText` (ESC=clear, TAB=space, DEL=delete-around-caret, HOME/END/PGUP/PGDN=caret move, F5=no-op). `PanelSearchKeyboard.handleModifiedChar(ch)` applies an armed CTRL/ALT to the typed char as a search-field shortcut (Ctrl+A select-all, Ctrl+C/X/V clipboard) so modifier chording mirrors the main keyboard. Hotkeys visibility is synced from the main `hotkeysScroller` when a panel opens and live via `NovaBoardService.toggleHotkeys()`, which now broadcasts to `clipboardPanel/gifPanel/emojiPanel.setHotkeysVisible(...)`. Each panel's search-keyboard host is `WRAP_CONTENT` and list/recycler bottom margins add `hotkeysRowExtraHeight()` so the row never clips.

The search keyboard height is computed as `rows * 58 * heightScale * density` (matching `KeyboardView`, which reads `KeyboardPreferences.getKeyboardHeightScale`), so the panel keyboard lines up with the main keyboard at any keyboard-height setting — a plain `rows*58` (scale-1) value left a visible gap above the keys when the user had enlarged the keyboard. Switching tools calls `NovaBoardService.dismissAllPanels()` + `resetPanelSearchField()` (clears `panelSearchController`'s single shared `EditText`) so a newly opened panel never inherits the previous panel's query text or focus state. Toolbar tool icons are no-ops when their own panel is already open (guards in `wireToolsBar`), so re-tapping the active tool neither refreshes nor closes it. The toolbar overflow (`btnMore` / `showToolsMenu`) was removed because clipboard/gif/emoji are now direct toolbar icons.
