# Docs Knowledge Base

How project knowledge is stored, so that anyone (person or agent) can pick up work without repeating research. It is built for **progressive disclosure**: read an index, then open only the one document you need.

## Read order (load the least context that answers your question)

1. `AGENTS.md`: guardrails and the "When to read what" table. Always loaded.
2. **One index**: a README table lists every document of a kind with a one-line summary. Indexes are generated, so they are never stale.
3. **One document**: open only the row you need. Every document starts with header bullets (`- **Status:**`, `- **Summary:**`, …), so the first ~10 lines tell you whether to read on.

For a known app, start at its dossier (`docs/apps/<app>/README.md`). It links to that app's specs, decisions, journal entries and catalog.

## Kinds of documents

| Kind | Where | Index | Answers | Lifecycle |
|---|---|---|---|---|
| **App dossier** | `docs/apps/<app>/README.md` | [apps/README.md](apps/README.md) | What is true about this app now: architecture, data and protocol facts, UI conventions, pitfalls | Living. Edit in place, bump `Updated` |
| **Feature catalog** | `docs/apps/<app>/feature-catalog.md` | the dossier | Which reference features are worth building, ranked by impact, and which are excluded (covered by the app or Morphe, web-only) and why | Living. One row per feature |
| **Feature briefs** | `docs/apps/<app>/feature-briefs.md` | the catalog | Per ranked feature: what the user gets, the first slice, existing coverage, reference facts, open questions. The input to a spec | Living. One `## <ID> <name>` section per row. Once a spec exists, the brief just links it |
| **Spec** | `docs/specs/<app>-<feature>-spec.md` | [specs/README.md](specs/README.md) | What one feature does (Part A, product) and how the patch does it and was verified (Part B, implementation) | Living. `proposed` → `planned` → `in-progress` → `shipped` (or `retired`) |
| **Decision (ADR)** | `docs/decisions/NNNN-<slug>.md` | [decisions/README.md](decisions/README.md) | Why we chose X over Y, and when to revisit it | Write once. To change a decision, add a new ADR that supersedes it |
| **Journal entry** | `docs/journal/YYYY-MM-DD-<slug>.md` | [journal/README.md](journal/README.md) | What a work session found, tried and ruled out, with evidence | Append-only. Correct it in a new entry |
| **Plan** | `docs/plans/{master,active,archive}/` | [plans/README.md](plans/README.md) | What is being done, in what order and how far along | Tiered (below). Archived when done |
| **TODO** | `docs/TODO.md` | itself | Small follow-ups (`T-NNN`) that do not need a plan | Rolling, under ~100 lines |
| **Feature map** | `docs/FEATURE-MAP.md` | itself | Which files, specs and pins belong to each patch | Living. Checked against the tree |
| **Guides** | `docs/guides/*.md` | `AGENTS.md` table | How to do things: verify loop, conventions, reverse engineering, toolchain, releases | Living |

**Where does a fact go?** If it is about the app and outlives a feature, it goes in the **dossier**. If it is about one feature's behaviour or hooks, it goes in the **spec**. If it records a choice between options, it is a **decision**. If it records what happened in a session (including dead ends), it is a **journal entry**. If it is work still to do, it goes in a **plan** or **TODO**. Write each fact once and link to it.

## Plan tiers

| Tier | Where | Use when | Items are |
|---|---|---|---|
| **Master** | `docs/plans/master/<slug>.md` | A programme spanning several features, patches or extension areas (for example parity with Reddit Tweaks) | Workstreams. Each links to a feature plan, spec or TODO, ordered by dependency |
| **Feature** | `docs/plans/active/<slug>.md` | One feature or patch needing 3+ coordinated tasks | Tasks `A01`… with *Files* and *Verify*. Optional `- **Parent:**` link to a master plan |
| **TODO** | `docs/TODO.md` | A single follow-up under about a day | One `T-NNN` line |

A master plan checks off a workstream when its feature plan moves to `archive/` (`npm run check` enforces this both ways). Promote a TODO to a feature plan when it grows to three or more coordinated steps. Promote feature plans to a master plan when two or more of them share an order, a goal or a dependency.

## Git versus `analysis/`

Committed knowledge must be **useful without the decompile** and **free of vendor code**. It may contain: behaviour, architecture in prose, method roles, anchor strings and literals, resource names, library and protocol facts, unobfuscated class names that the app keeps (for example Kotlin source names), version numbers and evidence summaries. It must not contain decompiled or smali code, obfuscated identifiers, or paths into `jadx/` output (`npm run check` → `vendor-code`). See [ADR 0002](decisions/0002-sanitized-research-in-git.md).

Raw excerpts, obfuscated names and scratch stay in `analysis/<package>/` (local only). At the end of a research session, distil what you learned into a journal entry and update the dossier, so the knowledge survives your machine.

## Keeping it cheap and correct

- **Generated indexes:** run `npm run docs:index` after adding a document or changing its header bullets. `npm run check` fails on a stale index.
- **Summaries are the API:** each `- **Summary:**` is one sentence of at most 220 characters, and it is copied into the index. Write it so a reader can decide from the index alone whether to open the document.
- **Budgets** (warnings): spec 12 KB, plan 12 KB, dossier 16 KB, journal entry 8 KB, ADR 6 KB. Over budget means move history to the journal, split the topic, or link instead of repeating.
- **Checks** (`npm run check`): header bullets and enums, index freshness, relative links, vendor code, spec coverage (every patched app has a spec, active specs are mapped), pinned versions named in specs, spec freshness against source commits, and plan-tier consistency.

## Templates

`docs/templates/`: [spec.md](templates/spec.md), [plan.md](templates/plan.md) (feature), [master-plan.md](templates/master-plan.md), [decision.md](templates/decision.md), [journal.md](templates/journal.md), [app-dossier.md](templates/app-dossier.md).
