# Active Plans Index

Plans in `docs/plans/active/` track multi-step work (3+ coordinated tasks or a new app). Completed or superseded plans move to `docs/plans/archive/`.

Create plans from `docs/templates/plan.md`. Every commit completing plan items flips `- [ ]` → `- [x]` and updates `Progress: X / Y`. `npm run check` validates the counts and that each active plan is listed here.

| Plan | Status | Progress | Summary |
|---|---|---|---|
| [Reddit chat search](active/reddit-chat-search.md) | `in-progress` | 3 / 6 | Opt-in search for loaded messages in the open conversation |
