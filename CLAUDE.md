# NovaBoard

A privacy-first Android keyboard (IME): clipboard history with pin/search, GIF sharing, emoji picker, gesture typing, and incognito mode — built as native Kotlin Views inside `NovaBoardService`.

## Run & Operate

Verification commands:

```bash
./gradlew --no-daemon :android:testDebugUnitTest   # JVM unit tests
./gradlew --no-daemon :android:assembleDebug       # debug build
# Always pass --no-daemon (8 GB RAM, no swap): the build JVM exits at end of
# run, releasing memory instead of leaving a ~2 GB daemon resident.
adb devices -l                     # required before any instrumentation test
```

**No emulator and no attached device in this environment.** `adb devices -l` lists nothing, so
instrumentation tests, `connectedAndroidTest`, and any `adb install`/`adb shell` step cannot run
here. There is no way to verify runtime/on-screen behaviour locally: the author-side terminal is
the only way to reach those. Verify by static means instead — JVM unit tests, `assembleDebug`, and
inspecting the packaged APK (`aapt2 dump badging|resources|xmltree`) to prove a resource, layout
node, or label actually shipped. Do not claim UI works from a build succeeding.

### Pre-commit gates (always, in order)

1. **Compile** — scope-matched Gradle check (`compileDebugKotlin` / `testDebugUnitTest` / `assembleDebug`) when Kotlin/resources/build inputs changed.
2. **Diff check** — `git diff --check`.
3. **Code review** — run a review pass over the full diff before committing.

### Commits

Conventional Commits only (`feat:`, `fix:`, `chore:`, scoped like `fix(clipboard):`) — consumed by semantic-release (`.releaserc.cjs`). Development happens on `dev`; releases cut from `main` (see `CONTRIBUTING.md`).

### Sandbox build facts (this host)

- `export JAVA_HOME=/home/runner/workspace/.local/share/java` and `ANDROID_HOME=/home/runner/workspace/.local/share/android-sdk` (platform `android-37.0`, build-tools `36.0.0`/`37.0.0`; `ANDROID_SDK_ROOT` unset, `local.properties` pins `sdk.dir`). Cold build (wrapper + deps re-downloaded) ~2m30s.
- Debug artifact: `android/build/outputs/apk/debug/NovaBoard-debug.apk` (app id `com.novaboard.ime.debug`, debug-signed). Verify before handover: `$ANDROID_HOME/build-tools/36.0.0/aapt2 dump badging <apk> | head -3` + `apksigner verify --print-certs <apk>`.
- `~/.gradle` (`wrapper/dists/` and `caches/modules-2/`) can be **wiped between tool calls in one session** — jars that resolved a moment ago go MISSING. Re-check before trusting a path; stage needed jars into `/tmp`.
- **Fast JUnit without Gradle** (when classes are pre-compiled; pure-JVM targets only, no android.jar on classpath):
  ```bash
  C=android/build/intermediates/built_in_kotlinc
  CP="$C/debugUnitTest/compileDebugUnitTestKotlin/classes:$C/debug/compileDebugKotlin/classes:/tmp/jars/junit-4.13.2.jar:/tmp/jars/hamcrest-core-1.3.jar"
  java -cp "$CP" org.junit.runner.JUnitCore com.novaboard.ime.editing.DeletionControllerTest
  ```
- **User applies patches themselves** (review-before-apply preference): for multi-site edits emit a real `git apply`-able patch instead of editing in place — build with `difflib.unified_diff` (`fromfile="a/<rel>"`, `tofile="b/<rel>"`, prepend `diff --git`), assert each `old` string matches exactly once, verify with `patch -p1 --dry-run --forward -i <patch>` against pristine copies. A passing dry-run proves hunks apply, NOT that it compiles — still build.

## Stack

- Kotlin + native Android Views IME (`InputMethodService`) — no Compose, no React Native.
- Gradle KTS builds; Spotless formatting; JDK 24; Android SDK 37 build tools.
- Node toolchain at repo root only for semantic-release (`package.json`, `.releaserc.cjs`).

## Where things live

| Path | Purpose |
|---|---|
| `android/src/main/java/com/novaboard/ime/` | App source: `NovaBoardService.kt` (IME core), `view/` (KeyboardView), `clipboard/`, `emoji/`, `gesture/`, `settings/` |
| `android/src/main/java/com/novaboard/ime/AppConfig.kt` | Single source of truth for app-level config constants (`object AppConfig`) — add new constants here, not local companion objects |
| `docs/releasing.md` | Release pipeline reference |
| `.releaserc.cjs`, `package.json` | Semantic-release config and deps |
| `.github/workflows/` | CI: PR build, release, CodeQL, Crowdin |

## Agents Vault

Agent-owned knowledge base at `.agents/` (mostly git-local):

- `.agents/memory/` — consolidated **codebase** knowledge by domain (`keyboard-input`, `ime-overlay-tools`, `clipboard-and-gif`, `theme-settings-ui`, `release-ci-security`, `data-contracts`); index in `MEMORY.md`.
- Policy: memory holds codebase facts only; workflow/tooling rules live here in `AGENTS.md`.

## Architecture decisions

- **React Native track fully retired** (2026-08-23): no JS UI layer, no JS-facing bridge seam, no preview workspace. UI work stays in Kotlin Views; do not reintroduce without a new recorded decision.
- **`NovaBoardService` owns platform operations**: InputConnection mutations, clipboard/GIF/voice/emoji dispatch, session state. `KeyboardView` owns touch paths, thresholds, repeat timing, pressed visuals.
- **Panels are in-view overlays**, never `PopupWindow` from IME anchors (focus theft / rebind loops).
- **Image clipboard retention is opt-in and off by default**; bytes stored app-private behind an app-owned content provider.
- **PR workflows never see release secrets**: signed artifacts only in the protected release workflow.

## Product

Clipboard history (pin, per-item overflow menu, web search, embedded search keyboard), optional durable image clips, GIF panel with link fallback in unreliable editors, minimal system-emoji picker, gesture typing with explicit mode choice, incognito mode, light/dark theming across keyboard + panels + settings dialogs.

## User preferences

- Agents Vault layout and policies above are deliberate — keep memory and workflow knowledge separated (no duplicates).
- Always run the pre-commit gates; never skip straight to commit.
- Semantic-release style commits; conventional scopes per subsystem (`ime`, `clipboard`, `gif`, `toolbar`, `settings`).

## Gotchas

- **Kotlin templates: `$Object.CONST` is a silent bug** — `"$AppConfig.X"` interpolates the object's `toString()` and appends literal `.X`; property access needs braces (`${AppConfig.X}`). Compiles clean. Grep `\$AppConfig\.` before shipping template edits; full postmortem in `.agents/memory/clipboard-and-gif.md`.
- **Server rejected the request? Log what you actually sent first** — capture the exact URL/bytes before probing network, edge, TLS, or MITM theories. The Klipy 422 hunt burned hours on environment probes; one logged (redacted) URL line exposed the bug instantly.
- **New text files need a terminal newline** — patch-added files can fail Spotless on the final byte alone. Check with `git diff --check`; run `./gradlew spotlessApply` after Kotlin edits before the final build.
- **Spotless has pre-existing repo-wide violations** — don't broad-format unrelated files in a focused change; treat out-of-scope failures as documented limitation.
- **Gradle daemon loss ≠ source failure** — this environment is memory-constrained. Rely on `gradle.properties`; if a daemon dies, inspect daemon logs first, retry boundedly, and report both results. Never hide the failure with ad hoc `--max-workers`/jvmargs overrides.
- **Scope-matched verification** — Bash/config-only changes need Bash syntax checks + focused smoke tests, not unrelated Gradle builds. Add Gradle checks only when Java/Kotlin/resource/build inputs changed.
- **SDK package IDs differ from labels** — e.g. platform installs as `platforms;android-37.0`, not `37`. Query `sdkmanager --list` before adding packages; keep install failures observable (no output-filtering pipelines that mask exit status).
- **Release notes preset** — use the default `@semantic-release/release-notes-generator`; forcing the `conventionalcommits` preset silently drops Features/Bug Fixes groups with current dep versions. Verify grouped notes with a representative `feat:` commit when touching release tooling.
- **History rewrites** — `git filter-branch HEAD` covers the root commit (`--root` is invalid); dry-run mapping first, clean worktree required, then `push --force-with-lease`. Scoped subjects (`type(scope):`) must match both preview and rewrite patterns.
- **Workflow renames** — update documented commands and live callers in the same change as any bootstrap/workflow rename.

## Pointers

- Vault usage & conventions: `.agents/README.md`
- Memory index: `.agents/memory/MEMORY.md`
- Releasing: `docs/releasing.md`
- Contributing / branch model: `CONTRIBUTING.md`
