# Developer Setup

Contributor setup for **Tweakbox Patches**. For the patch workflow see `docs/guides/verify-loop.md`. For upstream background see the [Morphe development docs](https://github.com/MorpheApp/morphe-documentation/tree/main/docs/morphe-development) and the [patcher docs](https://github.com/MorpheApp/morphe-patcher/tree/main/docs).

## Prerequisites

- **JDK 21 or newer** (CI uses Temurin 21). Check with `java -version`.
- **Android SDK** with a platform matching `compileSdk` (extensions are built as Android modules). Set `ANDROID_HOME`, or `sdk.dir` in a git-ignored `local.properties`.
- **GitHub Packages token:** the Morphe Gradle plugin and patcher are published to GitHub Packages, which needs authentication even for public packages. Either:
  - add `gpr.user = <github user>` and `gpr.key = <PAT with read:packages>` to `~/.gradle/gradle.properties` (never the repo's `gradle.properties`), or
  - `gh auth refresh -s read:packages`, then `export GITHUB_ACTOR=<github user> GITHUB_TOKEN=$(gh auth token)`.
- **Node.js** (LTS) for `npm run check` and the release tooling.
- **Morphe Desktop** for L2/L3: `gh release download -R MorpheApp/morphe-desktop --pattern '*-all.jar' -D tools` (`tools/` is git-ignored), or set `MORPHE_DESKTOP_JAR`.
- **adb** (Android platform-tools) and an emulator or test device for L3.
- Optional: [jadx](https://github.com/skylot/jadx) and [apktool](https://apktool.org) for reverse engineering.

## Commands

```bash
npm ci                               # release tooling (also needed for local semantic-release dry runs)
npm run check                        # repo health and patch convention checks (<1 s)
npm run test:tooling                 # tests for the repo's own scripts
./gradlew buildAndroid               # patches/build/libs/patches-<version>.mpp (+ checkAndroidApi)
./gradlew check                      # compile, Android API check, extension unit tests
scripts/patch-apk.sh <app.apk>       # build + patch with --validate, output in artifacts/patched/
scripts/patch-apk.sh --install <apk> # same, then install on the adb device
```

`scripts/patch-apk.sh --help` lists every option. Extra Morphe Desktop flags go after `--`, for example `-- -d "Some patch" --striplibs arm64-v8a`.

## Repository layout

| Path | What |
|---|---|
| `patches/src/main/kotlin/app/tweakbox/patches/` | Patches and fingerprints, one folder per app and feature |
| `patches/src/main/kotlin/app/tweakbox/patches/shared/Constants.kt` | `Compatibility` declarations (app targets, pinned versions) |
| `patches/build.gradle.kts` | Bundle metadata (`about`), Android API check |
| `extensions/<module>/` | Java code merged into the patched app (`.mpe`) |
| `docs/` | Feature map, specs, guides, plans, TODO backlog |
| `scripts/` | `check-repo-health.mjs`, `patch-apk.sh` |
| `tests/tooling/` | `node:test` suites for `scripts/` |
| `analysis/`, `artifacts/`, `tools/` | Local only, git-ignored: decompiles, patch results, downloaded jars |

## Adding a new app

1. Add a `Compatibility` for the app in `shared/Constants.kt`, with the exact version you will test.
2. Create `patches/.../patches/<app>/` and, if the app needs Java code, an extension module `extensions/<app>/`. Copy `extensions/extension/build.gradle.kts`, set `name = "extensions/<app>.mpe"` and `namespace = "app.tweakbox.extension.<app>"`, then register it with `extendWith("extensions/<app>.mpe")`.
3. Add a row to `docs/FEATURE-MAP.md` and a spec in `docs/specs/`.
4. Follow `docs/guides/verify-loop.md`.

## Extension unit tests

Pure extension logic can be tested with JUnit, as upstream Morphe does. Add `testImplementation` dependencies and `testOptions { unitTests.isReturnDefaultValues = true }` to the module, put tests in `extensions/<module>/src/test/java/`, and run `./gradlew check`.
