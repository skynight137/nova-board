# Rules

Coding rules for NovaBoard agents, installed from the ECC vendor checkout (`ECC/rules/`). Rule files are upstream content — do not edit them here; record a decision first if a rule must diverge.

## Applicability in this repo

NovaBoard is Kotlin-only today:

- **`common/`** — always applies.
- **`kotlin/`** — apply for any `*.kt` / `*.kts` change (app source and Gradle build scripts).

All other language packs are a reference library kept on disk so future work in other languages can activate them without reinstalling. Do not apply them to current Kotlin work; `react-native/` in particular is retained as reference only — the React Native track is retired (see root `AGENTS.md`, Architecture decisions).

## Structure

```
rules/
├── common/          # Language-agnostic principles (always apply)
│   ├── agents.md
│   ├── code-review.md
│   ├── coding-style.md
│   ├── development-workflow.md
│   ├── git-workflow.md
│   ├── hooks.md
│   ├── patterns.md
│   ├── performance.md
│   ├── security.md
│   └── testing.md
├── kotlin/          # Kotlin/KTS — active for this repo
├── typescript/      # TypeScript/JavaScript specific
├── angular/         # Angular specific
├── vue/             # Vue 3 specific
├── nuxt/            # Nuxt 4 specific
├── python/          # Python specific
├── golang/          # Go specific
├── java/            # Java specific
├── csharp/          # C#/.NET specific
├── cpp/             # C/C++ specific
├── fsharp/          # F# specific
├── dart/            # Dart/Flutter specific
├── swift/           # Swift/iOS specific
├── ruby/            # Ruby/Rails specific
├── php/             # PHP specific
├── perl/            # Perl specific
├── rust/            # Rust specific
├── arkts/           # HarmonyOS/ArkTS specific
├── react/           # React specific
├── react-native/    # React Native/Expo specific (reference only — RN retired)
└── web/             # Web/frontend domain specific
```

- **`common/`** contains universal principles — no language-specific code examples.
- **Language directories** extend the common rules with language-specific patterns, tools, and code examples. Each file references its common counterpart via relative link.

## Rules vs Skills

- **Rules** define standards, conventions, and checklists that apply broadly (e.g., "80% test coverage", "no hardcoded secrets").
- **Skills** (`.agents/skills/`) provide deep, actionable reference material for specific tasks.

Rules tell you _what_ to do; skills tell you _how_ to do it.

## Adding or refreshing a pack

Packs come from the ECC vendor checkout. To refresh after an upstream update, copy the changed directory again without flattening (common and language directories contain same-named files; flattening overwrites common rules). To activate a currently inactive language, start applying its directory once work in that language begins — no install step needed since all packs are already on disk.

## Rule Priority

When language-specific rules and common rules conflict, **language-specific rules take precedence** (specific overrides general).

- `common/` defines universal defaults applicable to all projects.
- `kotlin/` (or whichever language pack is active) overrides those defaults where language idioms differ.

### Example

`common/coding-style.md` recommends immutability as a default principle. A language-specific `golang/coding-style.md` can override this:

> Idiomatic Go uses pointer receivers for struct mutation — see [common/coding-style.md](../common/coding-style.md) for the general principle, but Go-idiomatic mutation is preferred here.

### Common rules with override notes

Rules in `common/` that may be overridden by language-specific files are marked with:

> **Language note**: This rule may be overridden by language-specific rules for languages where this pattern is not idiomatic.
