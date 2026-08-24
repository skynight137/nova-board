# Keyboard input and session state

## Touch hit-testing

- When a key press starts inside a key, transient pointer movement outside it must not clear the active hit unless the interaction is explicitly cancelled. Finger jitter is common on touch keyboards; clearing on every out-of-bounds move turns valid taps into missed keystrokes. Keep deliberate gesture, drag, long-press, and cancellation paths responsible for changing or cancelling the interaction.
- Key popups and long-press menus must clamp their window position to the IME window instead of relying on a fixed negative Y offset. The top row can sit near the window origin, so a fixed upward offset renders popups off-screen. Measure content where possible and clamp the top coordinate to the keyboard window's top edge.

## Unicode backspace

Backspace must determine the UTF-16 length of the previous Unicode code point before calling `deleteSurroundingText`. Android counts surrounding text in UTF-16 units while many emoji occupy two, so deleting one unit leaves half a surrogate pair and renders a replacement glyph. Use a code-point-aware count for ordinary backspace and keep regression tests for supplementary characters such as `😀`.

## Session boundaries

Treat editor transitions and selection changes as session boundaries: clear tracked typing/autocorrect state, dismiss overlays, disarm hotkeys, stop voice recognition, and reject callbacks from older sessions. Android input-method callbacks and speech results can arrive after the focused editor changed; stale state can modify the wrong field or delete unrelated text. When adding asynchronous editing, overlay, or recognition behavior, capture the active session identity and invalidate it on `onFinishInput`, editor change, or external selection movement.
