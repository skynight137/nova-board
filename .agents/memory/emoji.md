# Emoji panel

## Dataset is generated, not hand-maintained
- `emoji/EmojiData.kt` is **generated** from the official Unicode `emoji-test.txt` (currently 16.0) by a Python script (same approach as the session that built it: download `emoji-test.txt`, parse `fully-qualified`/`minimally-qualified` lines, map Unicode groups to the 9 `EmojiCategory` values, skip `component`/`unqualified`/explicit skin-tone-variant lines). Regenerate by re-running the generator against a newer `emoji-test.txt` — do not hand-edit the 2303-entry list.
- Each `EmojiItem(emoji, name, category, supportsTone)`. `name` is the English CLDR name (used for substring search); there is no richer keyword taxonomy.
- `supportsTone` is true when the source data contained a skin-tone variant of that base (accurate, derived from the data, not a hardcoded group heuristic).

## Skin tones
- `withSkinTone(base, index)` composes base + one of `SKIN_TONES` (Fitzpatrick U+1F3FB..U+1F3FF) by inserting the modifier after the first code point. Correct for single-base emojis; for ZWJ multi-person sequences it tones only the first person (acceptable v1 limitation).
- Tone selection is a **long-press popup** rendered as an in-panel `FrameLayout` scrim overlay (NOT a `PopupWindow` — same overlay-host rule as clipboard/GIF). Neutral + 5 tones.

## Recents
- `EmojiRecents` persists the last 28 picked emojis in `SharedPreferences` (`emoji_recents`, null-separated). Shown as the first section when non-empty; recorded on every pick (including tone picks).

## Panel architecture
- `EmojiPanel` is bound to `NovaBoardService.computePanelHeight()` (keyboard-band) so the IME window never exceeds the screen — same regression guard used by the clipboard/GIF panels.
- Layout: `RecyclerView` (`GridLayoutManager` span 8, header rows full-span via `SpanSizeLookup`) + bottom category tab bar + top search field. Search uses the **embedded NovaBoard `KeyboardView`** (focus-gated, `setShowSoftInputOnFocus(false)`), mirroring the GIF panel's pattern.
- `NovaBoardService.onEmoji()` constructs `EmojiPanel(this, computePanelHeight()) { commitText(emoji, 1) … }`.
