# App config constants

## Single source of truth

`android/src/main/java/com/novaboard/ime/AppConfig.kt` defines `object AppConfig` (package `com.novaboard.ime`) holding **all** app-level config constants as `const val`. It was consolidated from duplicated local `companion object` constants that lived in `NovaBoardService`, `GifClient`, `GifPanel`, `GifShareContentProvider`, `DeletionController`, `KeyboardPreferences`, and `ThemeManager`.

## Rules

- New app-wide constants go in `AppConfig`, **not** in a local companion object. Reference them as `AppConfig.NAME`.
- Keep the naming convention that prefixes the subsystem: `GIF_PER_PAGE`, `GIF_PREVIEW_MAX_BYTES`, `GIF_CACHE_DIRECTORY`, `GIF_CACHE_MAX_ENTRIES`, `GIF_LOAD_MORE_DEBOUNCE_MS`, `MAX_GIF_BYTES`, `DOWNLOAD_BUFFER_SIZE`, `QUICK_DELETE_REPEAT_MS`, `QUICK_DELETE_INITIAL_DELAY_MS`, `KEYBOARD_HEIGHT_SCALE`, `DEFAULT_KEYBOARD_HEIGHT_SCALE`, theme keys (`KEY_THEME`, …).
- Same-package files still need an explicit `import com.novaboard.ime.AppConfig` — Kotlin does not auto-import `object` members even within the same package. This bit us during consolidation (`NovaBoardService.kt` needed the explicit import added).
- Spotless has pre-existing repo-wide violations; when editing `AppConfig.kt` run `./gradlew spotlessApply` then revert whitespace-only churn on unrelated files so the diff stays focused.
