# Docs Knowledge Base

How project knowledge is stored, so that anyone (person or agent) can pick up work without repeating research. It is built for **progressive disclosure**: search with `npm run docs:find` or scan a lean index, then open only the one document or child part you need.

## Read order (load the least context that answers your question)

1. `AGENTS.md`: guardrails and the "When to read what" table. Always loaded.
2. **Search or one index**: run `npm run docs:find -- <query>` to jump straight to a section/anchor/fact, or read one generated README index (hub-level only, so indexes stay small).
3. **One document or child part**: open only the row you need. Every document starts with header bullets (`- **Status:**`, `- **Verified:**`, `- **Summary:**`, …), so the first ~10 lines tell you whether to read on.

For a known app, start at its dossier (`docs/apps/<app>/README.md`). It links to child topic parts, specs, decisions, journal entries and the feature catalog.

## Kinds of documents

| Kind | Where | Index | Answers | Lifecycle |
|---|---|---|---|---|
| **App dossier** | `docs/apps/<app>/README.md` | [apps/README.md](apps/README.md) | What is true about this app now: targets, architecture, protocol, UI conventions, pitfalls | Living hub. Split deep topics into child parts |
| **Dossier part** | `docs/apps/<app>/<topic>.md` | parent dossier (`<!-- parts:start -->`) | One deep topic split out of a dossier (`- **Parent:** [README](README.md)`) | Living. Edit in place, bump `Updated` |
| **Feature catalog** | `docs/apps/<app>/feature-catalog.md` | the dossier | Which reference features are worth building, ranked by impact, and which are excluded and why | Living. One row per feature |
| **Feature briefs** | `docs/apps/<app>/feature-briefs.md` | the catalog | Per ranked feature: user value, first slice, existing coverage, reference facts, open questions | Living. One `## <ID> <name>` section per row |
| **Spec (single or split)** | `docs/specs/<app>-<feature>-spec.md` or `docs/specs/<app>-<feature>/README.md` | [specs/README.md](specs/README.md) | What one feature does (Part A, product) and how the patch works and was verified (Part B, implementation) | Living. `proposed` → `planned` → `in-progress` → `shipped` (or `retired`). Split via child parts when > 12 KB |
| **Spec part** | `docs/specs/<app>-<feature>/<part>.md` | parent spec (`<!-- parts:start -->`) | One part of a split spec (`- **Parent:** [README](README.md)`) | Living. Checked together with its hub |
| **Decision (ADR)** | `docs/decisions/NNNN-<slug>.md` | [decisions/README.md](decisions/README.md) | Why we chose X over Y, and when to revisit it | Write once. To change, add a superseding ADR |
| **Journal entry** | `docs/journal/YYYY-MM-DD-<slug>.md` | [journal/README.md](journal/README.md) | Session delta: what was tested, dead ends and evidence | Append-only. Correct via `Corrects:` / `Corrected by:` |
| **Plan** | `docs/plans/{master,active,archive}/` | [plans/README.md](plans/README.md) | What is being done, in what order and how far along | Tiered (below). Archived when done |
| **TODO** | `docs/TODO.md` | itself | Small follow-ups (`T-NNN`) that do not need a plan | Rolling, hard cap 120 lines |
| **Feature map** | `docs/FEATURE-MAP.md` | itself | Which files, specs and pins belong to each patch | Living. Checked against the tree |
| **Guides** | `docs/guides/*.md` | `AGENTS.md` table | How to do things: verify loop, conventions, reverse engineering, toolchain, releases | Living |

**Write each fact once and link to its `#heading`:** durable app facts live in the **dossier** (or a dossier part); feature behaviour lives in the **spec**; choices live in **ADRs**; session deltas, evidence methods and dead ends live in the **journal** (never duplicating whole dossier paragraphs). `npm run check` (`doc-links`) validates both file paths and `#heading-slug` anchors.

## Plan tiers

| Tier | Where | Use when | Items are |
|---|---|---|---|
| **Master** | `docs/plans/master/<slug>.md` | A programme spanning several features, patches or extension areas | Workstreams linking to feature plans, specs or TODOs, ordered by dependency |
| **Feature** | `docs/plans/active/<slug>.md` | One feature or patch needing 3+ coordinated tasks | Tasks `A01`… with *Files* and *Verify*. Optional `- **Parent:**` link to a master plan |
| **TODO** | `docs/TODO.md` | A single follow-up under about a day | One `T-NNN` line |

A master plan checks off a workstream when its feature plan moves to `archive/` (`npm run check` enforces this both ways).

## Code sync, freshness & traceability

- **Code-first specs:** Kotlin files (`Fingerprints.kt`, `*Patch.kt`) own all fingerprint anchors and extension bridge calls. Specs carry `<!-- code-ref:start -->` / `<!-- code-ref:end -->` blocks populated by `npm run docs:index` and verified by `npm run check` (`spec-code-sync`). Export JSON on demand with `npm run anchors -- --json`.
- **Freshness markers:** Tag version-sensitive claims inline with `@v<version>` (for example `@v2026.49.0`) and set `- **Verified:** \`<version>\`` on dossiers/specs. When `Compatibility` pins bump, `npm run check` (`fact-freshness`) and `npm run docs:find -- --stale` list every claim needing re-check.
- **Sanitized evidence pointers:** Committed docs link back to local decompile notes via `[note:<topic>]` or `[note:<topic>#<anchor>]`, which resolve on the dev machine to `analysis/<package>/<version>/notes/<topic>.md` (`npm run docs:find -- --notes`).
- **Bidirectional journal corrections:** When a later session disproves an earlier journal entry, add `- **Corrects:** [old](...)` to the new entry and `- **Corrected by:** [new](...)` to the old entry's header. `npm run check` validates both links and the journal index flags corrected entries.

## Git versus `analysis/`

Committed knowledge must be **useful without the decompile** and **free of vendor code** ([ADR 0002](decisions/0002-sanitized-research-in-git.md)). Allowed: behaviour, architecture in prose, method roles, anchor strings and literals, resource names, library/protocol facts, kept class names, version numbers, `@v` tags, and `[note:<topic>]` pointers. Forbidden: decompiled/smali code, smali member refs, obfuscated identifiers, or `jadx/`/`apktool/` paths (`npm run check` → `vendor-code`).

Raw excerpts, obfuscated names and anchor tables stay in `analysis/<package>/<version>/notes/<topic>.md` (scaffold with `npm run analysis:note`, re-check across versions with `npm run anchors:check`).

## Keeping it cheap and correct

- **Generated blocks:** run `npm run docs:index` after adding/splitting docs, changing headers, or changing Kotlin fingerprints/hooks. It refreshes README indexes, hub `parts` tables, and spec `code-ref` blocks. `npm run check` fails on any drift.
- **Summaries are the API:** each `- **Summary:**` is one sentence of at most 220 characters.
- **Hard size budgets (`npm run check` → `doc-budget` error):** dossier hub 12 KB, dossier part 12 KB, spec or spec part 12 KB, plan 12 KB, journal entry 8 KB, ADR 6 KB, `TODO.md` 120 lines. **Never compress away detail or dump current truth into the journal**—split a cohesive topic into a child doc with `- **Parent:** [README](README.md)` (`docs/templates/doc-part.md`).
- **Discovery CLIs:** `npm run docs:find -- <query>` (add `--local`, `--stale`, or `--notes`), `npm run anchors -- --json`, `npm run anchors:check -- <package> <version> [--compare <old-version>]`. See [ADR 0006](decisions/0006-code-synced-specs-splittable-docs-and-traceability.md).

## Templates

`docs/templates/`: [spec.md](templates/spec.md), [doc-part.md](templates/doc-part.md), [plan.md](templates/plan.md) (feature), [master-plan.md](templates/master-plan.md), [decision.md](templates/decision.md), [journal.md](templates/journal.md), [app-dossier.md](templates/app-dossier.md).
