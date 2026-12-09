# <What this session was about>

- **Date:** `YYYY-MM-DD` (must match the file name)
- **Scope:** `<app>` | `<app>/<feature>` | `repo`
- **Summary:** One sentence (at most 220 characters) on the main outcome. It is copied into `docs/journal/README.md`.
- **App version:** `<version>` (`<version code>`) | n/a
- **Related:** [spec](../specs/<app>-<feature>-spec.md), [plan](../plans/active/<slug>.md), [ADR](../decisions/NNNN-slug.md), `T-NNN`, branch `<name>`
- **Corrects:** [older entry](YYYY-MM-DD-older-slug.md) *(optional; also add `- **Corrected by:**` to that older entry's header)*

Append-only. Write it at the end of a work session. Record only session deltas, evidence methods and dead ends—move durable app truth into the app dossier (or a dossier child part) and link to its `#section` instead of repeating whole paragraphs here. Never include decompiled code, smali or obfuscated names (keep those in `analysis/<pkg>/<ver>/notes/<topic>.md` and point to `[note:<topic>]`). Stay under the 8 KB hard budget.

## Goal

What the session set out to learn or build.

## Findings

Session deltas and evidence (static read, `--validate`, logcat, device test), linking to the dossier or spec sections updated.

## Dead ends

What was tried and did not work, and why. This is what stops the next person from repeating it.

## Decisions

Choices made or proposed, each linked to its ADR.

## Next

Open questions and the next concrete step, each linked to a plan item or `T-NNN`.
