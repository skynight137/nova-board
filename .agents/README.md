# Agents Vault

The Agents Vault (`.agents/`) is the project's local, agent-owned knowledge base. It is **git-ignored** except where noted, so it lives only in this workspace. Treat it as the durable memory of the agent, not version-controlled source.

Division of responsibility — no duplicates:

- `.agents/memory/` → **codebase knowledge** (how NovaBoard's code behaves and why).
- Root `AGENTS.md` → **project workflow**: run commands, toolchain, commit gates, gotchas.
- `.agents/plans/` → transient work plans; deleted once executed.

## Layout

```
.agents/
├── README.md            # this file
├── memory/
│   ├── MEMORY.md        # index of domain memory files
│   └── *.md             # consolidated domain knowledge files
├── plans/               # transient plans; empty when idle
├── rules/               # full ECC coding-rules pack (all languages, reference library;
│   │                    #   currently applicable: common/ always, kotlin/ for *.kt/*.kts)
│   └── ...
└── skills/
    ├── README.md            # auto-generated skill catalog (do not hand-edit)
    ├── generate-catalog.mjs # catalog generator (do not hand-edit output)
    └── <author>/<skill>/SKILL.md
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

### Catalog

`skills/README.md` is an auto-generated index of every skill (grouped by author, with name + description + link). It is regenerated, not hand-edited:

```bash
node .agents/skills/generate-catalog.mjs > .agents/skills/README.md
```

Regenerate after adding, removing, or renaming skills.

### Adding a skill

1. Create `.agents/skills/<author>/<skill>/SKILL.md` with the frontmatter above.
2. Keep `description` trigger-focused (it decides when the skill is offered).
3. Re-run the generator to refresh `skills/README.md`.

### Installing skill repositories

```bash
bash scripts/setup.sh --skills <owner>/<repo> [more...]
```

Shorthands are mapped to canonical `owner/repository` names in `scripts/setup.sh` before invoking the skills CLI (e.g. `mattpocock-skills` → `mattpocock/skills`). Verify a new shorthand against the real GitHub repository before adding its alias.

## Memory

`.agents/memory/` holds consolidated codebase knowledge: one file per domain (`keyboard-input`, `ime-overlay-tools`, `clipboard-and-gif`, `theme-settings-ui`, `release-ci-security`, `data-contracts`), indexed by `MEMORY.md`.

Rules:

- Codebase facts only — workflow/setup/tooling guidance goes to root `AGENTS.md`.
- Merge related facts into an existing domain file instead of creating near-duplicates.
- Drop entries that no longer match the codebase.

## Plans

`.agents/plans/` holds active work plans only. Checklist convention inside a plan:

- `[✓]` complete and verified
- `[~]` partially complete or intentionally deferred
- `[ ]` not complete

Plans are deleted once executed or abandoned — completed work lives in git history and code, not in stale plan files.
