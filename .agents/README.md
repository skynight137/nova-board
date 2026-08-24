# Agents Vault

The Agents Vault (`.agents/`) is the project's local, agent-owned knowledge base. It is the source of truth for cross-session intent, then realigned with the code. It is **git-ignored** (see `.gitignore:51` — `.agents/skills/`), so it lives only in this workspace and is never committed. Treat it as the durable memory of the agent, not version-controlled source.

## Layout

```
.agents/
├── README.md            # this file — Vault usage and conventions
├── memory/
│   └── MEMORY.md        # long-term agent memory (append over time)
├── plans/
│   ├── README.md        # plan checklist convention ([✓]/[~]/[ ])
│   └── *.md             # active plans (e.g. system-keyboard, voice-typing)
└── skills/
    ├── README.md        # auto-generated skill catalog (do not hand-edit)
    ├── <author>/        # skill namespace (addyosmani, affaan-m, mattpocock, nextlevelbuilder)
    │   └── <skill>/
    │       └── SKILL.md # skill definition with YAML frontmatter
```

## Skills

Skills are stored as `SKILL.md` files under `.agents/skills/<author>/<skill>/`. Each file starts with YAML frontmatter:

```yaml
---
name: <skill-name>
description: <when to use — must mention concrete triggers>
metadata:
  origin: ECC
---
```

### Registration
The setup script registers the Vault in the user-level OpenCode config:

```jsonc
// ~/.opencode/opencode.json
{
  "skills": { "paths": ["/absolute/path/to/project/.agents/skills"] }
}
```

### Catalog
`skills/README.md` is an auto-generated index of every skill (grouped by author, with name + description + link). It is **regenerated**, not hand-edited.

Regenerate after adding, removing, or renaming skills:

```bash
node .agents/skills/generate-catalog.mjs > .agents/skills/README.md
```

### Adding a skill
1. Create `.agents/skills/<author>/<skill>/SKILL.md` with the frontmatter above.
2. Keep `description` trigger-focused (it decides when the skill is offered).
3. Re-run the generator to refresh `skills/README.md`.

## Memory

`.agents/memory/MEMORY.md` is the long-term store. Append durable facts, decisions, and corrections as they surface. Empty by default; grows over sessions.

## Plans

`.agents/plans/` holds active work plans. Follow the checklist convention in `plans/README.md`:

- `[✓]` complete and verified
- `[~]` partially complete or intentionally deferred
- `[ ]` not complete

Do not mark `[✓]` until every gate in that checkpoint passes. Android-only or provider-dependent checks that cannot run in this environment stay `[~]` until the required test boundary exists (per `replit.md` / `AGENTS.md` guidance).

## Project setup

Dependency provisioning is handled by `scripts/setup.sh` (see `replit.md` / `AGENTS.md` → **Setup**). It installs the Android toolchain, syncs skill repos into this Vault, or installs OpenCode. It is idempotent.

## Working conventions

- Reconcile `.agents/` against real project state before editing, and update these references when state changes.
- The Vault is local-only; share knowledge via `replit.md` / `AGENTS.md` (symlinked) or commit-worthy files, not via `.agents/`.
- When a planned step cannot be verified here (e.g. native Android IME, device/emulator behavior), mark it `[~]` and record exactly what and why.