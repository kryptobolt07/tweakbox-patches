# <What this session was about>

- **Date:** `YYYY-MM-DD` (must match the file name)
- **Scope:** `<app>` | `<app>/<feature>` | `repo`
- **Summary:** One sentence (at most 220 characters) on the main outcome. It is copied into `docs/journal/README.md`.
- **App version:** `<version>` (`<version code>`) | n/a
- **Related:** [spec](../specs/<app>-<feature>-spec.md), [plan](../plans/active/<slug>.md), [ADR](../decisions/NNNN-slug.md), `T-NNN`, branch `<name>`

Append-only. Write it at the end of a work session. Record conclusions and evidence, never decompiled code, smali or obfuscated names (those stay in `analysis/`). Correct mistakes in a later entry that links back here. Keep it under ~8 KB.

## Goal

What the session set out to learn or build.

## Findings

Durable facts, each with how it was established (static read, `--validate`, logcat, device test). Copy facts that outlive this session into the app dossier or the spec, and link back here as evidence.

## Dead ends

What was tried and did not work, and why. This is what stops the next person from repeating it.

## Decisions

Choices made or proposed, each linked to its ADR.

## Next

Open questions and the next concrete step, each linked to a plan item or `T-NNN`.
