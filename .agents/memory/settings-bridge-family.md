# Settings bridge family

Settings actions cross the bridge through a dedicated `SettingsOperation`
family, not by reusing editor or preference requests. `MainActivity` owns the
session-gated adapter for it; `InputMethodStatusValue` enforces that a
selected input method is also enabled so the UI can never render a
contradictory activation state.

The browser preview settings surface was removed with `preview/`; its loading,
retryable error, empty-group, light/dark, and narrow-phone state expectations
now live only in the JVM contract tests under `app/src/test/java`. Do not
reintroduce UI states that bypass the bridge contract if a future preview host
returns.
