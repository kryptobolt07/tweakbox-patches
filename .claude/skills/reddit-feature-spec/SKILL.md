---
name: reddit-feature-spec
description: Turn a Reddit Tweaks browser-extension feature (../redditchat) into a native product spec for the Reddit Android app (com.reddit.frontpage). Use when asked to extract, spec, scope, assess or port a feature from the extension, to pick the next Reddit feature, or to refresh the Reddit feature catalog.
---

# Reddit Feature Spec

Produces **Part A (Product)** of a living spec in `docs/specs/reddit-<feature>-spec.md`: what the feature is, why it is good, how it behaves and how it lives natively inside the Reddit app. It does not describe how the extension implements it. Part B (implementation) is filled later by the `verify-loop` skill.

The extension, Reddit Tweaks (`/home/bolt/Documents/Programs/redditchat`), is a **behaviour and protocol reference, never code or UI to port** ([ADR 0003](../../../docs/decisions/0003-reddit-tweaks-is-a-behaviour-reference.md)). Its UI was built for a web page, but ours must look and feel like the Android app's own.

## Context budget: read narrowly

The extension's docs are large (its `docs/FEATURE-MAP.md` is over 20 KB, and its specs run to 100–160 dense lines). Never read them whole by default.

1. **Our side first (small):** `docs/apps/reddit/README.md` (dossier), the catalog row in `docs/apps/reddit/feature-catalog.md`, that feature's section in `docs/apps/reddit/feature-briefs.md` (`grep -n "^## "`, then read only that range; it already lists the first slice, existing coverage and open questions), and the ADRs whose `Scope` starts with `reddit` (`grep -l "Scope:.*reddit" docs/decisions/*.md`). If a spec already exists, update it instead of starting a new one.
2. **Their feature-map row only:** `grep -n "<Area>" ../redditchat/docs/FEATURE-MAP.md | cut -c1-600`. This names their spec files.
3. **User-facing description:** the matching section of `../redditchat/README.md` (`grep -n "^## " ../redditchat/README.md`, then read that range). This is the best summary of *what* and *why*.
4. **Their spec(s):** read the sections on behaviour, rules, edge cases, limits and defaults. Skim past storage layouts, migrations, DOM, worker and message-passing details, since those are web mechanics.
5. **Source code: only** to settle a behaviour question the docs leave open, such as a default, a limit or an ordering rule. Read the one function, note the rule in your own words and never copy code.
6. **App side:** confirm entry points and native components in the local decompile (`analysis/com.reddit.frontpage/<version>/`) by searching for resource names and user-visible strings. If no decompile is present, mark the integration rows *to confirm* instead of guessing.

## Distil: separate product from mechanism

For every extension behaviour, ask: **is this what the user experiences, or how a browser forced it to be built?**

| Keep (product) | Drop or translate (web mechanism) |
|---|---|
| What the user can do, see and rely on | DOM injection, shadow roots, MutationObservers, CSS selectors |
| Defaults, ordering, limits, empty and error states | IndexedDB layout, migrations, worker and broker messaging |
| Edge cases: edits, deletions, accounts, offline, huge histories | `chrome.*` storage, cookies, tabs, popup UI |
| Privacy promises: local-only data, per-account separation, deletion | Tab-lifecycle workarounds, page-script bridges |
| Protocol facts: endpoints, parameters, server limits | Request interception and page-fetch hooks |
| The philosophy behind the choices | Web layout decisions (floating panels, hover states) |

Protocol facts that more than one feature relies on go in the dossier's *Data & protocol* section, not the spec.

## Design the native integration

Answer each row of the spec's *Native integration* table from the app's point of view:

- **Entry point:** where an Android Reddit user would expect it, such as a top app bar action, an overflow menu, a long-press menu, a settings row or a tab. Prefer extending an existing surface over adding a new one.
- **Native components:** name the app's own components to reuse (the search field, list rows, bottom sheets, chips, empty-state layouts, found by resource name in the decompile). No custom-drawn web lookalikes.
- **Navigation and state:** Back behaviour, and what survives rotation, process death and account switches.
- **Theme and accessibility:** light and dark, font scale, TalkBack labels and 48 dp touch targets.
- **Settings:** off until turned on, unless the reference feature is on by default and harmless. Note whether it is a patch-time option or a runtime setting (runtime settings depend on master plan W02).
- **Coexistence:** check Morphe's overlapping Reddit patches (the catalog's "What's left" column and "Not in the backlog" table, and the brief). Spec only the gap, and state how the two interact.

## Write the spec

1. Copy `docs/templates/spec.md` to `docs/specs/reddit-<feature>-spec.md`. Set the header to `Status: proposed`, today's `Updated`, `App: com.reddit.frontpage`, a one-sentence `Summary` (at most 220 characters, since it becomes the index row), `Reference` (their area and spec paths), and `Patch(es): not started`.
2. Fill every Part A section:
   - **Summary.**
   - **Philosophy:** three to six principles, phrased for this app.
   - **Behaviour:** rules marked Must, Should and Could, with defaults, limits and all states.
   - **Native integration:** the table, with *to confirm* where needed.
   - **Data, protocol & privacy.**
   - **Adaptation from the reference:** one row per notable extension behaviour, marked kept, adapted or dropped, with the reason.
   - **Acceptance:** user-level checks.
   - **Out of scope / later.**

   Under Part B, write "Not started."
3. Stay within the hard 12 KB budget. Never delete a useful section (such as the adaptation table) just to fit—if the spec legitimately exceeds 12 KB, promote it to a split folder (`docs/specs/reddit-<feature>/README.md` + child parts using `docs/templates/doc-part.md` with `- **Parent:** [README](README.md)`). Link shared app/protocol facts in `docs/apps/reddit/` via `#heading` instead of repeating them, and tag version-sensitive claims with `@v<version>` and `[note:<topic>]`.
4. **Decisions:** when there are real options, such as data source, storage, placement or scope cut, write a `proposed` ADR from `docs/templates/decision.md` with options and a recommendation, and link it from the spec's `Decisions` field. Do not bury options in the spec's prose.
5. **Catalog:** set the row's State to `spec proposed`. Replace the brief's body with a one-line link to the spec, keeping anything the spec left as an open question. For a new feature, add a ranked row (impact × effort, using the catalog's scale) and a brief. For one that is covered or won't be done, move it to "Not in the backlog" with the reason.
6. **Plans:** link the spec from its workstream in `docs/plans/master/reddit-tweaks-parity.md`. If the user wants to build it now, create a feature plan from `docs/templates/plan.md` with `Parent` set to the master plan.
7. **Journal:** if the research produced findings or dead ends (especially app-side ones), add `docs/journal/YYYY-MM-DD-<slug>.md` (delta & evidence only—link to the dossier instead of duplicating it).
8. Run `npm run docs:index && npm run check` and fix every error. `vendor-code` errors mean decompiled code or obfuscated names leaked into the docs.

## Quality bar (check before you finish)

- A reader who has never seen the extension understands the feature and why it is good from Part A alone.
- Every behaviour is something the user can observe. No DOM, IndexedDB, `chrome.*`, worker or selector vocabulary remains.
- Every UI choice names an existing app surface or component, or is marked *to confirm*.
- Privacy and data rules are explicit: what is stored, where, per account, how to delete it, and network use.
- The adaptation table explains each drop. Overlap with Morphe is stated.
- Open choices are ADRs, not prose. The acceptance checks are testable at L3.

## Report

Tell the user: the spec path and status, the native integration in two lines, what was dropped from the reference and why, the open ADRs needing their decision, and the catalog and plan rows updated.
