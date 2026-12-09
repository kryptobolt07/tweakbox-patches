# Rolling TODO & Follow-Up Backlog

Keep this file short (under ~100 lines). Follow the "Fix Now or Log It" rule in `AGENTS.md`: fix small, directly caused items in the same commit; log larger or out-of-scope follow-ups here; give multi-step work (3+ coordinated tasks) a plan in `docs/plans/active/`.

Format: `- [ ] **T-NNN** \`[area]\` What to do — *Files:* … — *Why/Origin:* … — *Done when:* …`. Ids are never reused (`npm run check` rejects duplicates). Flip to `- [x]` in the commit that finishes an item; prune done items once more than ~15 pile up.

---

## Now / High Priority

- [ ] **T-001** `[patches]` Replace the template's example patch with the first real Tweakbox patch, then delete `ExamplePatch.kt`, `InternalPatch.kt`, the example `Fingerprints.kt`, the example extension class and the `COMPATIBILITY_EXAMPLE*` constants — *Files:* `patches/src/main/kotlin/app/tweakbox/patches/example/`, `patches/src/main/kotlin/app/tweakbox/patches/shared/Constants.kt`, `extensions/extension/`, `docs/FEATURE-MAP.md` — *Why/Origin:* Template scaffolding — *Done when:* the first app has a spec, a pinned `Compatibility` and passes the verify loop through L2, and no example code remains.
- [x] **T-002** `[repo]` Allow GitHub Actions to create and approve pull requests — retired 2026-12-09: solo workflow without PRs; `open_pull_request.yml` (its only user) was removed and the release back-merge pushes directly — *Files:* `.github/workflows/open_pull_request.yml` — *Why/Origin:* Template setup step 3 — *Done when:* not needed.

- [x] **T-007** `[reddit]` (done 2026-12-09: spec and plan rewritten on the branch after merging `main`, `npm run check` passes) Bring branch `poc/reddit-chat-search` onto the docs system before merging it: rewrite its spec in the two-part template (via the `reddit-feature-spec` skill), convert its plan (`Tier: feature`, `Updated`, `Summary`, `Parent: reddit-tweaks-parity`), keep its `T-006` id, add `- **Compatibility:**` to the spec, run `npm run docs:index` — *Files:* `docs/specs/reddit-chat-search-spec.md`, `docs/plans/active/reddit-chat-search.md`, `docs/TODO.md` (branch) — *Why/Origin:* ADR 0001 changed templates after the proof of concept was written — *Done when:* `npm run check` passes on the branch after merging `main` into it.

- [ ] **T-008** `[reddit]` Write Part A specs, in rank order, for the top non-chat features: K1 New-comment tracking, F1 Muting rules, P5 Search your saved and lists, and P4 Reverse image search. Use the `reddit-feature-spec` skill, starting from each feature's brief — *Files:* `docs/specs/reddit-*-spec.md`, `docs/apps/reddit/feature-catalog.md` — *Why/Origin:* Ranked catalog of 2026-12-09 (master plan W03) — *Done when:* each has a `proposed` spec linked from its catalog row and from the master plan.
- [ ] **T-009** `[reddit]` ADR: settings home for Tweakbox Reddit options. Morphe adds a "Morphe" row to Reddit's Settings (2026.30.0+) and keeps its options in categories. Options: our own row next to it, joining its screen, or a sidebar entry — *Files:* `docs/decisions/NNNN-reddit-settings-home.md` — *Why/Origin:* Master plan W02; Morphe settings findings in journal 2026-12-09 — *Done when:* an ADR is accepted and W02 can start.
- [ ] **T-010** `[reddit]` Confirm on a device the native-status questions that change scope, then update the catalog:
  - Is "Highlight new comments" Premium-gated (K1)?
  - What does the "Comment jump button" setting do (K2)?
  - Does turning off auto-translate also stop translated titles in feeds and search (F4)?
  - How many posts does History keep (P3)?
  - Does the app remember the video volume (V1)?

  *Files:* `docs/apps/reddit/feature-catalog.md`, `docs/apps/reddit/feature-briefs.md` — *Why/Origin:* String-resource evidence only (journal 2026-12-09) — *Done when:* each question is answered in its brief, and rows covered by the app move to "Not in the backlog".

## Follow-Ups & Hygiene

- [ ] **T-003** `[release]` Decide on release signing: run `./gradlew generateSigningKey`, commit `morphe-signing.pub`, and add `MORPHE_SIGNING_KEY` as a repository secret — *Files:* `morphe-signing.pub` — *Why/Origin:* Template optional step 9 — *Done when:* releases are signed, or the decision not to sign is recorded here.
- [ ] **T-004** `[repo]` Add a `patches-bundle.png` icon for Morphe Manager, and decide on AI issue triage (add the `OPENROUTER_API_KEY` secret or disable the workflow) — *Files:* `patches-bundle.png`, `.github/workflows/issue_triage.yml` — *Why/Origin:* Template optional steps 7 and 10 — *Done when:* the icon is committed and triage is either configured or disabled.
- [x] **T-005** `[dev-env]` Install the Android SDK and add GitHub Packages credentials on the main dev machine so L1 runs locally (done 2026-12-09: toolchain on `/opt/dev`, `./gradlew buildAndroid` passes locally) — *Files:* `$GRADLE_USER_HOME/gradle.properties`, `local.properties` (both outside git) — *Why/Origin:* First local `./gradlew` run had no SDK or `read:packages` token — *Done when:* `./gradlew buildAndroid` succeeds locally.
- [ ] **T-006** `[reddit]` Extend chat search beyond the loaded conversation timeline — *Files:* `docs/specs/reddit-chat-search-spec.md`, `extensions/reddit/` — *Why/Origin:* Reddit Tweaks supports history backfill, coverage tracking and cross-room queries — *Done when:* account-scoped search finds older messages, reports incomplete coverage and validates the supported query syntax and attachment filters on device.
