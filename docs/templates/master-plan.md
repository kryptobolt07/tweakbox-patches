# <Programme Title>

- **Status:** `draft` | `in-progress` | `blocked` | `completed`
- **Tier:** `master`
- **Progress:** `0 / 3` workstreams complete
- **Updated:** `YYYY-MM-DD`
- **Summary:** One sentence (at most 220 characters) on the outcome of the whole programme. It is copied into `docs/plans/README.md`.
- **Scope:** `<app>` | several apps

A master plan coordinates several features or patches. It holds **workstreams, order and dependencies**, never task-level detail. That detail lives in each workstream's feature plan (`docs/plans/active/`), spec or TODO.

---

## Outcome

Three to five lines: what is true when the programme is done, and how we will know.

## Principles

Programme-wide rules every workstream follows, linked to their ADRs.

## Sequencing

Why the workstreams are in this order: dependencies, shared infrastructure, risk and value.

---

## Workstreams

One checkbox per workstream, each linking to its feature plan, spec or TODO. Check one off only when its feature plan is in `../archive/` (`npm run check` enforces this) or its spec is `shipped`.

### Phase 1 — <Name>

- [ ] **W01** <Workstream> — [feature plan](../active/<slug>.md) · [spec](../../specs/<app>-<feature>-spec.md)
  - *Depends on:* none · *Exit:* `<observable result>`
- [ ] **W02** <Workstream> — not planned yet (catalog: [row](../../apps/<app>/feature-catalog.md))
  - *Depends on:* W01 · *Exit:* `<observable result>`

### Phase 2 — <Name>

- [ ] **W03** <Workstream>
  - *Depends on:* W02 · *Exit:* `<observable result>`

---

## Shared infrastructure

Pieces several workstreams need (settings screen, extension utilities, shared fingerprints), each with an owner workstream.

## Risks & open decisions

- Programme-level risks. Settled decisions go to `docs/decisions/`.
