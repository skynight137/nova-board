# Data import and diagnostic contracts

## Strict JSON import fields

Optional JSON fields may take defaults only when absent. A present field must be type/value validated before any default-like sentinel applies; validate numeric bounds before narrowing into smaller in-memory types. Convenience helpers (`optInt`, `optLong`, `optBoolean`) turn malformed present values into valid-looking defaults, letting damaged or hostile imports bypass later semantic validation. At import boundaries use strict typed readers for present strings/arrays/booleans/whole numbers, then run the shared semantic validator before narrowing or merging.

Android JVM tests exercising `org.json` need the real test-runtime implementation wired from the version catalog as `testImplementation` — compileSdk framework stubs can resolve signatures but return placeholder parse behavior, failing valid persistence tests misleadingly. Production stays on Android's `org.json`.

## Diagnostic metadata boundary

JVM unit-test Android stubs return null for platform fields that are non-null on devices (ABI arrays, build strings); metadata collection must tolerate nulls without breaking ordinary ViewModel construction.

Exported metadata must be single-line and bounded for free-form device fields. Release-page URLs are reduced to scheme, host, port, and path so credentials, query parameters, and fragments cannot leak into shareable support logs. The diagnostic report offers two paths from Settings: copy the full report to the system clipboard, or SAF file export suggesting `NovaBoard-diagnostic-report.txt` (`.txt`, not `.log`). Keep production metadata collection behind an injectable value object with deterministic fixtures in ViewModel tests and a null-safe production default; assert labeled fields plus redaction when changing the export format.
