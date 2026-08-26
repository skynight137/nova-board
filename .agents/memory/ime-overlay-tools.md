# IME overlay and tools panels

## Overlay host rule

Interactive panels that replace or cover the keyboard (clipboard, GIF, emoji, tools) must be attached to a dedicated overlay container inside the IME input view — never positioned with `PopupWindow.showAtLocation` from an IME anchor. IME window anchors have different tokens and bounds across editors and Android versions, so popups can silently fail to appear or steal focus and force the input method into a reattach loop. Panel lifecycle is owned by `NovaBoardService`; clear the overlay on input-session reset; size panels to the keyboard-band height (NOT the full IME window) via `NovaBoardService.computePanelHeight()` (`keyboardRootView?.height ?: keyboardView?.height ?: screen*⅔`), passed as `panelHeight` into `ClipboardPanel`/`GifPanel`. Full-window sizing made the IME window exceed the screen when a long clip list / gif grid was measured `UNSPECIFIED` (the `RecyclerView`/`GridLayout` laid out every row to compute total height), which OOM- or bound-killed the IME process; the `ClipboardPanel` `RecyclerView` additionally clamps `UNSPECIFIED` height to `AT_MOST(panelHeight)` so the list always scrolls within a bounded area.

## Touch boundary rule

A modal panel is a replacement for the keyboard, not a decoration above it. Its full-size overlay container must be clickable/focusable so taps cannot reach the hidden key renderer behind it, even where child views do not cover every pixel. When anchoring replacement controls (e.g. close button) use the live source view's window coordinates rather than fixed overlay coordinates — the expandable tools row changes toolbar Y positions.

Concrete case: the tools screen's three-dot/close controls drifted apart when fixed coordinates were used, and a missing touch boundary routed taps through to the hidden keyboard.

## Panel chrome & search consistency contract

All replacement panels (clipboard, GIF, emoji) MUST share one look and one search flow, implemented once in `panel/PanelChrome.kt` (`PanelChrome.create(ctx, closeContentDesc, searchHint)` → `Header(view, closeButton, searchField)`). The contract:

- **Height**: bound to the keyboard band (`panelHeight` from `NovaBoardService.computePanelHeight()`); never full-window.
- **Navigation**: the close/back control is a left-aligned `ImageButton` (back arrow, `R.color.kb_toolbar_icon`) at the TOP-LEFT of the single-row header.
- **Header**: one row only — left close button + an always-visible top search `EditText`. No separate per-panel title row or search-icon trigger.
- **Two-step search takeover** (identical across panels):
  1. Tap the search field → content (grid/list/tabs) is hidden, only the embedded search keyboard + search field remain (panel looks clean).
  2. Type the keyword (live filter may update a hidden list, but content stays hidden).
  3. Press Enter (`IME_ACTION_SEARCH` / embedded keyboard `onEnter`) → content reappears showing results, keyboard hides; panel looks like first open.
  4. Close/back while searching or in results → reset all search state (clear query, clear focus, show normal content) and only fully dismiss when already in the normal browse state.
- Clipboard already drove this via `PanelState` (NORMAL/SEARCH/RESULTS) with a focus listener; GIF and emoji were refactored to the same pattern (`searchActive` / `EmojiSearchState`). When adding a new panel, reuse `PanelChrome` and this takeover — do not invent a second search model.
