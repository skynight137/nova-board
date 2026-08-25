# Keyboard input and session state

## Touch hit-testing

- When a key press starts inside a key, transient pointer movement outside it must not clear the active hit unless the interaction is explicitly cancelled. Finger jitter is common on touch keyboards; clearing on every out-of-bounds move turns valid taps into missed keystrokes. Keep deliberate gesture, drag, long-press, and cancellation paths responsible for changing or cancelling the interaction.
- Key popups (tap previews) must clamp their window position to the IME window instead of relying on a fixed negative Y offset. The top row can sit near the window origin, so a fixed upward offset renders popups off-screen. Measure content where possible and clamp the top coordinate to the keyboard window's top edge. The long-press character popup picker (and its `PopupPolicy`) was removed, so long-press menu positioning no longer applies.

## Unicode backspace

Backspace must determine the UTF-16 length of the previous Unicode code point before calling `deleteSurroundingText`. Android counts surrounding text in UTF-16 units while many emoji occupy two, so deleting one unit leaves half a surrogate pair and renders a replacement glyph. Use a code-point-aware count for ordinary backspace and keep regression tests for supplementary characters such as `😀`.

## Delete fallback

Editors hide or ignore InputConnection text mutation for text they inserted themselves via key events — shell history recall in terminals is the canonical example (`DeletionController` in `editing/`). Deletion therefore verifies: read the buffer, attempt the `deleteSurroundingText`, re-read, and fall back to raw `KEYCODE_DEL` key events whenever the buffer did not shrink. An extraction that reads empty is indistinguishable from an empty field, so plain backspace falls back too (a no-op DEL on truly empty fields). Quick delete uses the same verify-then-bounded-burst pattern (`KEY_EVENT_QUICK_DELETE_BURST`); Type-Null editors always take the key-event path directly.

## Session boundaries

Treat editor transitions and selection changes as session boundaries: clear tracked typing state, dismiss overlays, disarm hotkeys, stop voice recognition, and reject callbacks from older sessions. Android input-method callbacks and speech results can arrive after the focused editor changed; stale state can modify the wrong field or delete unrelated text. When adding asynchronous editing, overlay, or recognition behavior, capture the active session identity and invalidate it on `onFinishInput`, editor change, or external selection movement.
