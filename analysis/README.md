# analysis/

Local-only workspace for original APKs, jadx/apktool output and research notes. Everything here except this README is git-ignored. Decompiled code is the app vendor's copyright and must never be committed.

Layout: `analysis/<package>/<version>/{original.apk,jadx/,apktool/}` plus `analysis/<package>/NOTES.md`, created by `scripts/decompile.sh`. Per-app folders may be symlinks to a roomier disk (`TWEAKBOX_ANALYSIS`). See `docs/guides/reverse-engineering.md`.
