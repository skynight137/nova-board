# Agents Vault

The Agents Vault (`.agents/`) is the project's local, agent-owned knowledge base. It is **git-ignored** except where noted, so it lives only in this workspace. Treat it as the durable memory of the agent, not version-controlled source.

Division of responsibility — no duplicates:

- `.agents/memory/` → **codebase knowledge** (how NovaBoard's code behaves and why).
- Root `AGENTS.md` → **project workflow**: run commands, toolchain, commit gates, gotchas.

## Layout

```
.agents/
├── README.md            # this file
├── memory/
│   ├── MEMORY.md        # index of domain memory files
│   └── *.md             # consolidated domain knowledge files
```


## Memory

`.agents/memory/` holds consolidated codebase knowledge: one file per domain (`keyboard-input`, `ime-overlay-tools`, `clipboard-and-gif`, `theme-settings-ui`, `release-ci-security`, `data-contracts`), indexed by `MEMORY.md`.

Rules:

- Codebase facts only — workflow/setup/tooling guidance goes to root `AGENTS.md`.
- Merge related facts into an existing domain file instead of creating near-duplicates.
- Drop entries that no longer match the codebase.
