---
name: AppLog diagnostic helper + Toast pairing (no-device environments)
description: The AppLog ring-buffer helper recipe and the on-screen diag() pattern used when no device/emulator exists here; import traps it caused.
tags: [logging, diagnostics, applog, toast, imports]
---

# AppLog diagnostics + import traps

## AppLog helper (paste-ready)

`util/AppLog.kt` exists in the repo; per-class usage:

```kotlin
private val log = AppLog("TAG")           // ring buffer, in-memory
log.d("decision", detail)                  // d/i/w/e levels
```

- `AppLog` is NOT auto-imported — `NovaBoardService.kt` etc. need the explicit import line (see app-config.md same-package rule).
- On-device visibility: logcat tag filter, or pair with Toast (below).

## On-screen diagnostics when there is no device or emulator

This host has no `/dev/kvm`, no emulator binary, no system images and no adb device, so runtime
behavior CANNOT be verified here — only the user's phone can. When the user needs to see which
branch ran, pair `AppLog.i` with a Toast so the evidence is visible without exporting the log:

```kotlin
private var diagToast: Toast? = null

private fun diag(message: String) {
    AppLog.i("NovaBoardDel", message)
    val toast = diagToast ?: Toast.makeText(this, message, Toast.LENGTH_SHORT).also { diagToast = it }
    toast.setText(message)
    toast.show()
}
```

One reused Toast instance means a burst of N events shows one updating counter instead of N stacked
popups. Mark such helpers TEMPORARY and list the call sites so they can be removed together.

## Import traps (each one cost a failed build)

- `KeyboardView.kt` does NOT import `AppLog` — add `import com.novaboard.ime.util.AppLog` after
  `settings.KeyboardPreferences`. Also check whether the file already imports `Toast` before adding it.
- `NovaBoardService.kt` **already imports `android.widget.Toast`**. Adding it again in a
  non-alphabetical spot gives `Conflicting import: imported name 'Toast' is ambiguous` at BOTH lines.
  Check with `git show HEAD:<file> | grep -n Toast` before adding an import.
- `NovaBoardService.kt` imports individual `editing.*` symbols (`DeletingEditor`, `DeletionController`,
  `RepeatController`, `RepeatToken`, `quickDeleteUnits`, `shouldResetTrackedTyping`) — `QuickDeleteResult`
  is NOT among them. Referencing it needs its own import or compile fails with `Unresolved reference`.
- **Lesson:** a `patch -p1 --dry-run` passing only proves the hunks *apply*; it proves nothing about
  compilation. Build to validate imports/symbols before handing the APK over.
