# NovaBoard

A privacy-first Android keyboard (IME): clipboard history with pin/search, GIF sharing, emoji picker, gesture typing, and incognito mode — built as native Kotlin Views inside `NovaBoardService`.

## Run & Operate

The toolchain is installed into the persistent workspace (`$WORKSPACE/.local/bin`
for binaries, `$WORKSPACE/.local/share` for payload) and wired into the
workspace `.bashrc`, which is loaded automatically via `REPLIT_BASHRC`. Open a new
shell — `java`, `python`, `node`, `adb`, and `opencode` are then on PATH directly,
no `source` step required. (`$HOME` is wiped on restart, so nothing lives there.)

```bash
bash scripts/setup.sh --android-tools          # Java 24 + Android SDK
bash scripts/setup.sh --python                 # Python 3.14 (uv) managed venv
bash scripts/setup.sh --node                   # managed Node.js
bash scripts/setup.sh --oc                     # OpenCode via ECC (.config/opencode)
bash scripts/setup.sh --skills <owner>/<repo>  # skills into .agents/skills/
bash scripts/setup.sh                          # full provisioning (all of the above)
```

Verification commands:

```bash
./gradlew :android:testDebugUnitTest   # JVM unit tests
./gradlew :android:assembleDebug       # debug build
adb devices -l                     # required before any instrumentation test
```

### Pre-commit gates (always, in order)

1. **Compile** — scope-matched Gradle check (`compileDebugKotlin` / `testDebugUnitTest` / `assembleDebug`) when Kotlin/resources/build inputs changed.
2. **Diff check** — `git diff --check`.
3. **Code review** — run a review pass over the full diff before committing.

### Commits

Conventional Commits only (`feat:`, `fix:`, `chore:`, scoped like `fix(clipboard):`) — consumed by semantic-release (`.releaserc.cjs`). Development happens on `dev`; releases cut from `main` (see `CONTRIBUTING.md`).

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
| `scripts/setup.sh` | Toolchain/skills/OpenCode provisioning |
| `scripts/rewrite-commit-messages.sh` | History message normalization |
| `.replit` | Run-button entrypoints |

## Agents Vault

Agent-owned knowledge base at `.agents/` (mostly git-local):

- `.agents/memory/` — consolidated **codebase** knowledge by domain (`keyboard-input`, `ime-overlay-tools`, `clipboard-and-gif`, `theme-settings-ui`, `release-ci-security`, `data-contracts`); index in `MEMORY.md`.
- `.agents/skills/<author>/<skill>/SKILL.md` — installed skills; catalog auto-generated via `node .agents/skills/generate-catalog.mjs > .agents/skills/README.md`.
- `.agents/rules/` — full coding-rules pack (all languages kept as reference); apply `common/` always and `kotlin/` for `*.kt`/`*.kts` changes today, other language packs when the stack grows.
- `.agents/plans/` — transient plans, deleted once executed.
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
- **Workflow renames** — update `.replit` run-button targets, documented commands, and live callers in the same change as any bootstrap/workflow rename.

## Pointers

- Vault usage & conventions: `.agents/README.md`
- Memory index: `.agents/memory/MEMORY.md`
- Releasing: `docs/releasing.md`
- Contributing / branch model: `CONTRIBUTING.md`
