# <App name>

- **App:** `com.example.app`
- **Updated:** `YYYY-MM-DD`
- **Summary:** One sentence (at most 220 characters): what we patch in this app and where the work stands. It is copied into `docs/apps/README.md`.
- **Compatibility:** `COMPATIBILITY_<APP>` in `patches/src/main/kotlin/app/tweakbox/patches/shared/Constants.kt`
- **Reference:** `<reference project>` | none

The current, sanitized truth about this app: what anyone needs before touching it. Living. Edit in place, bump `Updated`, and keep it under ~16 KB. Evidence lives in journal entries, and each fact links to its source. Never include decompiled code, smali or obfuscated names.

## Start here

- Specs, decisions and journal entries for this app: filter the indexes by `Scope` or `App`.
- Feature catalog: [feature-catalog.md](feature-catalog.md) (if the app has a reference project).

## Targets & packaging

Version pins, APK type, ABIs and signature notes, and how the test APKs were checked.

## Architecture

How the app is built where it matters to us: UI toolkit, navigation, DI, networking, storage and notable libraries. Write it as prose with method roles and stable anchors.

## Data & protocol

Endpoints, storage, sync model and identifiers that more than one feature relies on.

## UI conventions

Design system, reusable native components, theming and where settings can live.

## Pitfalls

Things that cost time: obfuscation quirks, decompiler gaps and runtime traps.

## Open questions

What we do not know yet, linked to the plan item or TODO that will answer it.
