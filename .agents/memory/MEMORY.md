# Memory index

Long-term memory of NovaBoard codebase knowledge, consolidated into domain files. Workflow/setup rules live in the root `AGENTS.md` instead.

- [Keyboard input and session state](keyboard-input.md) — hit-testing jitter tolerance, popup clamping, UTF-16-aware backspace, session boundaries, deletion path map (typeNull/Ctrl+W, session-guarded DEL bursts, repeat timing).
- [Chrome/web-edit-text stale surrounding buffer](chrome-webview-stale-buffer.md) — Chromium serves stale empty `getTextBeforeCursor` after one delete → quick-delete freeze; probe-DEL fix policy, test expectations, probe-path trap.
- [AppLog diagnostics + import traps](applog-diagnostics-and-import-traps.md) — ring-buffer logger recipe, reused-Toast diag() for no-device debugging, duplicate `editing.*`/Toast imports that cost failed builds.
- [IME overlay and tools panels](ime-overlay-tools.md) — in-view overlay host rule (no PopupWindow), full-surface touch boundary for modal panels.
- [Clipboard and GIF sharing](clipboard-and-gif.md) — opt-in image retention, durable app-owned storage, share target (save from other apps), item menu UI, embedded search keyboard, GIF link fallback in unreliable editors, handoff-safe cache pruning, Klipy 422 `$Object.CONST` template postmortem.
- [App config constants](app-config.md) — single `AppConfig` object centralizes all app-level config constants; add new ones there, not local companions.
- [Emoji panel](emoji.md) — generated Unicode 15.1 dataset (EmojiData.kt), skin-tone popup, recents, keyboard-band sizing, embedded search keyboard.
- [Theme and settings UI](theme-settings-ui.md) — configuration-bound IME theming, style-attribute crashes on some Android 12 IMEs, touch-down-only cursor dispatch, dialog/switch/emoji/symbol-layout conventions.
- [Release pipeline and CI security](release-ci-security.md) — PR secret boundary, signing fingerprint verification, fingerprint formatting normalization, fixture parsing contract.
- [Data import and diagnostic contracts](data-contracts.md) — strict JSON import validation, org.json test runtime wiring, bounded/redacted diagnostic metadata.

## Conventions

- One topic per file; merge related facts instead of creating near-duplicates.
- Codebase facts only here — tooling/workflow rules belong in `AGENTS.md`.
