# Extension `.mpe` & ProGuard Rules (`extensions/`)

Loaded when editing Java/Kotlin extension code or `extensions/proguard-rules.pro`. Full reference: `docs/guides/patch-conventions.md`.

## Module Layout

- One extension module per app (`extensions/<app>/`), registered via `extendWith("extensions/<app>.mpe")` in patch code and `extension { name = "extensions/<app>.mpe" }` in `build.gradle.kts`.
- Move helpers to a shared extension module only once two apps need them.
- List new extension source files in `docs/apps/<app>/README.md` before committing.

## Class responsibilities

- Give each class one reason to change. Separate independently testable rules, data access and work scheduling from rendering. Keep tightly coupled private helpers with their owner.
- Before extending a class, decide which state it owns and what can change independently. Follow [extension review guidance](../docs/guides/patch-conventions.md#extension-responsibilities) for `extension-focus` prompts. No line limit or suppression comment is required.

## Runtime Invariants

- **Disabled does nothing:** When a patch's setting is off, return immediately—no UI mutations, threads, database/file I/O, network calls, or work in hot hooks.
- **API 26 floor:** `./gradlew buildAndroid` runs `checkAndroidApi` (AnimalSniffer). Never suppress it; replace missing JDK APIs with Android-safe alternatives.
- **Exception safety:** Wrap injection-point entry methods in `try/catch` and log failures via Android `Log`; never swallow exceptions silently or crash the host app. (Trivial getters need no `try/catch`.)
- **Interacting with host classes:** Prefer adding a `patch_`-prefixed interface method over reflection.
- **Code style:** `@Nullable` where null is possible, `final` for primitive locals/fields, named constants over magic numbers, ASCII comments.
- **Resources:** English `values/` strings only; use `%s` placeholders (`%1$s` only with multiple args).

## ProGuard (`extensions/proguard-rules.pro`)

- Every static hook entry point called from Smali (`invoke-static`, `Lapp/tweakbox/extension/...`) and every `patch_`-prefixed interface must be kept from shrinking/obfuscation.
- Keep public extension classes/methods referenced by patch strings explicitly documented when adding custom keep rules.

## Testing

Pure extension logic can use JUnit under `extensions/<app>/src/test/java/` and run via `./gradlew check`.
