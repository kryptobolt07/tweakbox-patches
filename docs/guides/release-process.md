# Release Process

Releases are produced only by `.github/workflows/release.yml` with semantic-release (`.releaserc`). Nobody creates releases, tags or generated files by hand.

## Branches and channels

| Branch | Channel | Who sees it |
|---|---|---|
| `dev` | Pre-release (`vX.Y.Z-dev.N`) | Morphe Manager users who enable pre-releases for this source |
| `main` | Stable (`vX.Y.Z`) | Everyone who added this source |

- All commits land on `dev`. For a stable release, merge `dev` into `main` with a plain merge commit (never squash or rebase), then the workflow back-merges `main` into `dev`.
- Never force push either branch and never rewrite a release commit; fix a bad release with a new one.

## What triggers a release

| Commit type | Release |
|---|---|
| `feat:` | minor |
| `fix:` (also `perf:`) | patch |
| `chore:` | none |
| `BREAKING CHANGE:` footer | major (avoid; patch sources rarely need it) |

`feat:` and `fix:` subjects appear in `CHANGELOG.md` and the GitHub release notes, so write them for users ("Hide the Shorts button", not "add fingerprint").

## What the workflow does

1. Runs semantic-release, which builds the bundle when a release is due. When no release is due (`chore:` commits, other branches), the "Verify project compiles" step runs `./gradlew :patches:buildAndroid` instead, so every push is still compile-checked.
2. Computes the version, updates `gradle.properties`, `CHANGELOG.md`, `patches-list.json`, `patches-bundle.json`, `PATCHES.md` and the README patch table, then commits them as a release commit.
3. Publishes the `.mpp` bundle to a GitHub release with build provenance attestation, and signs it if `MORPHE_SIGNING_KEY` is set.

## One-time repository settings

- Settings > Actions > General > Workflow permissions: allow GitHub Actions to create and approve pull requests (needed by the back-merge PR).
- Optional signing: `./gradlew generateSigningKey`, commit `morphe-signing.pub`, store `morphe-signing.key` as the `MORPHE_SIGNING_KEY` secret, keep a backup off-machine, and delete the local key. Never commit the key (`npm run check` fails if it is tracked).
- Optional: `patches-bundle.png` at the repo root for the icon in Morphe Manager.
