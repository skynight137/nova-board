# React Native track fully retired

**Date:** 2026-08-23

**Decision:** NovaBoard develops UI in Kotlin directly. The React Native
migration direction is abandoned: maintaining two UI stacks (RN preview plus
Kotlin/Views production) caused divergent results and double work, and the
browser preview could not guarantee APK parity.

**What was removed, in order:**
1. `preview/`, `design-system/`, `lib/`, `artifacts/` with their npm/Vite
   scripts, dependencies, `vite.config.js`, the Replit React Native Preview
   workflow, and ports 5173/5174/5175.
2. The RN-facing native bridge seam: `app/src/main/java/com/novaboard/ime/
   bridge/` (contracts + AndroidNativeBridge), its JVM tests, and the unused
   bridge wiring/handlers in `NovaBoardService` and `MainActivity`. No
   production call site ever dispatched through it — native surfaces call
   clipboard/GIF/voice/emoji/settings logic directly.
3. All RN migration docs and plans
   (`docs/react-native-migration-baseline.md`,
   `docs/react-native-bridge-contract.md`,
   `.agents/plans/react-native-modernization-migration.md`) and the
   bridge-family memory notes.

**How to apply:** Do not reintroduce a JavaScript UI layer or a JS-facing
bridge seam without an explicit new decision recorded here. Keep UI work in
Kotlin Views; keep platform operations owned by `NovaBoardService` and
`MainActivity` directly.
