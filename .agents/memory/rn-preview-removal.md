# React Native preview and workspace artifacts removal

**Date:** 2026-08-23

**What happened:** The React Native Web preview track and its supporting
workspace directories were removed from the repository: `preview/`,
`design-system/`, `lib/` (generated api-client/api-zod/db dist outputs), and
`artifacts/` (api-server, mockup-sandbox, RN keyboard build junk). The npm
surface was reduced to semantic-release tooling only: the `preview:rn`,
`build:preview:rn`, and `measure:preview:rn` scripts, the react/react-dom/
react-native/react-native-web/vite dependencies, `vite.config.js`, the Replit
`React Native Preview` workflow, and ports 5173/5174/5175 are gone.

**Why it matters:** The Kotlin bridge contracts (settings, emoji, clipboard,
GIF, voice) and their JVM tests are unaffected — they never depended on the
preview. Any future RN/preview work must re-plan through
`.agents/plans/react-native-modernization-migration.md` instead of assuming
the old surface exists.

**How to apply:** Do not reference `preview/src/*`, `bridgeMock.js`,
`design-system/novaboard/design-tokens.json`, or the removed npm scripts in
docs or code. Treat `app/src/test/java` contract tests as the source of truth
for bridge shapes.
