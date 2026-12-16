# Active Backlog & Next Steps (`TODO.md`)

The single active backlog and "what's next" list (review at 120 lines). Ids (`T-NNN`) are never reused (`npm run check` rejects duplicates). Flip `- [ ]` → `- [x]` in the commit that finishes an item; prune completed items once ~15 accumulate.

---

## Active — Reddit Foundation & First Patches

- [ ] **T-001** `[patches]` Replace template example patch with the first real Tweakbox patch, then delete `patches/src/main/kotlin/app/tweakbox/patches/example/`, `extensions/extension/`, `docs/apps/example/`, and `COMPATIBILITY_EXAMPLE*` — *Done when:* first real patch passes L0–L2 and no example code remains.
- [ ] **T-007** `[reddit]` Phone test [Chat Search](specs/reddit-chat-search/README.md) on `20261215-232056-VBibhh`, starting with the [interaction contract](specs/reddit-chat-search/contract.md) (scroll reset, default and Reddit-style room transitions, underline, loading bar, media aspect ratios, settings switch), with the [scoped filter, preview, section and return checks](specs/reddit-chat-search/verification.md#scoped-filters-previews-sections-and-the-way-back) and the [on-demand fetching checks](specs/reddit-chat-search/verification.md#on-demand-fetching-limits-deleted-accounts-and-transitions). Also check warm open, native avatars, sticky dates, skeletons, transparent stickers, Back handling, refresh-rate-adaptive transitions, room jumps and Back restoration.
- [x] **T-015** `[reddit]` Expanded Chat Details removed at the user's request after trying it ([spec](specs/reddit-chat-details.md), retired).
- [ ] **T-018** `[reddit]` Phone check the [complete chat directory](specs/reddit-chat-search/directory.md#phone-check) on `20261215-043613-dnljG9`. Compare its counts with the 1,895 reported at the same time, explain every difference, confirm no list requests on reopen, and open Hidden, Request, Modmail and Status unknown chats.
- [ ] **T-012** `[reddit]` Compare joined room and pinned conversation counts with native Chats. Test room and global [history](specs/reddit-chat-search/history.md) resume, thread coverage, session swap, throttling and request reuse. Check [native paging](specs/reddit-chat-search/native-paging.md#next-integration-checks) for late SDK writes, scoped thread IDs, eviction and preview changes. Verify live cursor semantics and account pins endpoint. Test [ADR 0014](decisions/0014-reddit-chat-history-saved-by-default.md) and [ADR 0015](decisions/0015-reddit-chat-history-on-demand-and-limits.md) on-demand fetching, storage/age limits, [ADR 0016](decisions/0016-reddit-chat-save-cached-messages.md) copying of cached messages (file size and first copy on a large account), restart, offline, clearing and each mode. Watch battery, data use and file size on a large account.
- [ ] **T-019** `[reddit]` Finish [Search and recovery](specs/reddit-restore-deleted.md#open-handoff-items-2026-12-16): check profile and community Search, More beyond 300 comments, flair chips, read-only actions and visual parity on both Android builds. Keep Home outside archive recovery.
- [ ] **T-020** `[reddit]` On the root-mounted phone, with the next dev build: confirm [Hide update prompts](specs/reddit-update-prompt.md) keeps Play's update page closed at launch (I01, I02), that u/chuggingdeemer (blocked by this account) shows the [blocked profile checkbox](specs/reddit-blocked-profiles.md) and opens directly once ticked and continued (X2), that the [navigation bar](specs/reddit-navigation-bar.md) Chat tab opens Chats on the phone, and that profile search on a profile this account blocked keeps paging ([I19](specs/reddit-restore-deleted.md#interaction-contract)).
- [ ] **T-017** `[reddit]` Device pass for the [Signed-Out View](specs/reddit-signed-out-view.md) reply swap (`20261214-033515-6GnRYL`, X3–X8): disabled reply bar, other screens still signed in, read-only guard, settings toggle, option off. Check whether the pager lets a swipe show another post under the pill. Then accept [ADR 0013](decisions/0013-reddit-signed-out-api-path.md).
- [x] **T-009** `[reddit]` Settings home decided: an **Extra features** row in Reddit's own settings list ([ADR 0018](decisions/0018-reddit-settings-home.md)).
- [ ] **T-011** `[reddit]` Ship Reverse Image Search (P4, quick win: S effort) — prove media-menu hook with 4-engine chooser (Lens, Bing, Yandex, TinEye) — *Spec:* [reddit-reverse-image-search](specs/reddit-reverse-image-search.md) (its switch goes in Extra features, [ADR 0018](decisions/0018-reddit-settings-home.md)).
- [ ] **T-008** `[reddit]` Grow top non-chat briefs into `proposed` Part A specs (via `reddit-feature-spec`), in rank order: K1 [new-comment-tracking](specs/reddit-new-comment-tracking.md), F1 [muting-rules](specs/reddit-muting-rules.md), P5 [saved-search](specs/reddit-saved-search.md), then P1/P2 with their privacy/background ADRs.
- [ ] **T-010** `[reddit]` Confirm native-status questions on a device and update specs/backlog:
  - Is "Highlight new comments" Premium-gated (K1)?
  - What does the native "Comment jump button" do (K2)?
  - Does disabling auto-translate stop translated feed/search titles (F4)?
  - How many posts does History keep (P3)? Does the app remember video volume (V1)?

## Next Up (After First 2–3 Patches)

- [ ] **T-013** `[reddit]` Shared per-account local store (S2) + ship K1 New-comment tracking, F1 Muting rules, and P5 Saved search — *Specs:* `docs/specs/reddit-*.md`.
- [ ] **T-014** `[reddit]` P2 Removal detection (signed-out path S4 + background budget ADR).

## Repo Hygiene & Release Setup

- [x] **T-016** `[repo]` Share agent skills, route Claude to the common source and extend responsibility review across the repository ([ADR 0012](decisions/0012-shared-agent-workflows-and-review-scope.md)).

- [ ] **T-003** `[release]` Decide on release signing: `./gradlew generateSigningKey`, commit `morphe-signing.pub`, store `MORPHE_SIGNING_KEY` secret (or close as unsigned).
- [ ] **T-004** `[repo]` Add `patches-bundle.png` icon for Morphe Manager; add `OPENROUTER_API_KEY` secret or disable `.github/workflows/issue_triage.yml`.
- [x] **T-002** `[repo]` PR workflow permissions — retired `2026-12-09` (solo repo, direct pushes).
- [x] **T-005** `[dev-env]` Local Android SDK & GitHub Packages creds (`2026-12-09`, `./gradlew buildAndroid` passes locally).
