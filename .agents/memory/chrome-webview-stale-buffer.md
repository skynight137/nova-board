---
name: Chrome/web-edit-text stale surrounding buffer (quick-delete)
description: Chromium web editors serve stale empty getTextBeforeCursor after one successful deleteSurroundingText; the probe-DEL fix policy in DeletionController and the device-log evidence.
tags: [ime, editing, webview, quick-delete, deletion, chrome, input-connection]
---

# Chrome/web-edit-text stale surrounding buffer (NovaBoard quick-delete)

## Device-log facts (2026-09-22, Redmi Note 9 Pro, `com.chrome.dev` web-edit-text)

- QD ON + hold: first tick `quickDelete -> Deleted units=1` (atomic word delete works), then EVERY repeat tick `quickDelete -> Idle units=0` forever. **Freeze, not slow delete.**
- QD OFF + hold: `repeat tick` + `sendKeyDeletes count=1` pairs at ~95 ms — Chrome honors DEL key events unconditionally. QD ON rapid taps: bare `count=1` lines = normal tap backspaces (`onBackspace`->DEL), also work.
- inputType seen: 131233 and 704673 (both non-type-null web editors; 655505 = `com.rhmsoft.code`).

## Root cause

After one successful `deleteSurroundingText`, Chrome serves a **STALE EMPTY** `getTextBeforeCursor` (answers `""` instead of null) and `getSurroundingText` goes silent (null). The old guard `direct == null && observed == null` couldn't fire when `direct == ""` → returned Idle → hold spins on no-ops. **Idle is unrecoverable** because the controller never touches the editor again to wake the cache; a DEL key event does.

## Fix policy (applied in `DeletionController.quickDelete` tail)

- `observed == null && direct?.isEmpty() != false` → probe ONE DEL key event (`KeyBurst(1)`).
- Empty-string direct reads are treated as **stale**, never as "affirmed empty" — unless the surrounding channel ALSO answers `""` (affirmative emptiness) → then true Idle no-op.
- Rationale: DEL is the only channel every host honors; **Ctrl+W forbidden** (browsers close tab); DEL on a genuinely empty field is harmless, so the probe is safe.
- Diagnostic in `NovaBoardService.surroundingTextBeforeCursor()`: logs `surroundingProbe direct=<len|null> content=<24ch>` to confirm/refute the stale-"" theory on device.

## Test policy (`DeletionControllerTest` / `QuickDeleteWebViewSurroundingTest`)

- Any buffer state yielding no measurable word (`null,null` / `"",null` / `"",""`) expects `KeyBurst(1)`.
- Idle expectation removed from the webview test (device log proved no-op-forever is the bug, not a valid state).

## Probe-path trap (2026-09 Termux/WebIme hunt)

A probe reading `currentInputConnection` directly bypasses the production call path and proves
nothing about it — when "type → key-tap → read" disagreed with the real path, the bug was in the
probe's timing assumptions (Chrome's ImeExecutor settles the buffer asynchronously; the old
probe re-read at 60/300/1500 ms). Instrument the exact path a real key press runs; treat
disagreement as a probe bug until disproven.

**How to apply:** if quick-delete freezes in a Chromium-based editor, suspect the stale-empty
buffer class before timing/heuristic theories; verify through the production deletion path and
device logs (`AppLog` tag on the deletion decision sites).
