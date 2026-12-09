# Reverse Engineering Workflow

How to find stable code to patch in a target app, and where the material goes.

## Where things live

| What | Path | In git? |
|---|---|---|
| Original APKs / APKM bundles | `analysis/<app>/<version>/original.apk` | Never |
| jadx / apktool output | `analysis/<app>/<version>/jadx/`, `.../apktool/` | Never |
| Notes, smali excerpts, anchor lists, obfuscated names | `analysis/<app>/NOTES.md` | Never |
| Sanitized session findings, dead ends, evidence | `docs/journal/YYYY-MM-DD-<slug>.md` | Yes |
| Current app truth: architecture, protocol, UI conventions, pitfalls | `docs/apps/<app>/README.md` (dossier) | Yes |
| Patched APKs, `--validate` results, logcat captures | `artifacts/` (written by `scripts/patch-apk.sh`) | Never |
| Conclusions: anchors, versions tested, behaviour | `docs/specs/<app>-<feature>-spec.md` | Yes |

Decompiled code is the app vendor's copyright. Keep it local and commit only your own sanitized conclusions ([ADR 0002](../decisions/0002-sanitized-research-in-git.md)): method roles, anchor strings and literals, resource names, kept class names, protocol facts and version notes. Never commit code, smali or obfuscated names (`npm run check` → `vendor-code`). End every research session with a journal entry and dossier updates, so the findings survive without your machine. Check the dossier and journal first, so you do not repeat research.

## Tools

`scripts/decompile.sh <apk|apkm|xapk>` reads the package and version with `aapt2`, then runs jadx and apktool in parallel into `analysis/<package>/<version>/`. With `TWEAKBOX_ANALYSIS` set, the data is stored on that disk and `analysis/<package>` is a symlink.

- [jadx](https://github.com/skylot/jadx) (`jadx-gui` to browse, `jadx -d analysis/<app>/<version>/jadx <apk>` to dump) for Java-like reading and string search.
- [apktool](https://apktool.org) (`apktool d -o analysis/<app>/<version>/apktool <apk>`) for smali, `res/values/public.xml` resource ids and the manifest.
- `aapt2 dump badging <apk>` or `apkanalyzer manifest version-name <apk>` for package name, version name and version code.
- `adb logcat` while using the original app to find log tags and strings near the behaviour you want to change.
- For APKM/XAPK split bundles, patch the bundle itself with Morphe Desktop. Decompile only `base.apk` (plus the language/density splits if resources matter).

## Finding a good anchor

1. Start from what the user sees: a visible string, a resource id from `public.xml`, a log tag, a server field or experiment-flag name.
2. Search for it in jadx and land in the method that decides the behaviour. Note its *role* (for example "decides if a feed item is an ad"), never its obfuscated name.
3. Write down the stable features of that method: the strings and literals it uses, the framework calls (with full types), its return and parameter types (obfuscated ones become `"L"`), and the order of distinctive instructions.
4. Check the same anchors in at least one older and one newer version, if you can, so the fingerprint survives updates. Unique strings tend to survive. Obfuscated names, access flags and register layouts do not.
5. Record the anchors and versions in the spec's *Fingerprints* table, then write the fingerprint (`docs/guides/patch-conventions.md`).

## Version notes

- Keep per-version decompiles side by side (`analysis/<app>/<version>/`) so you can diff a fingerprint's anchors across updates.
- When an update breaks a fingerprint, record what changed in the spec's *Known limits* (or add a `Legacy` fingerprint) instead of loosening filters until it matches.
