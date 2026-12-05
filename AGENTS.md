# Subspace

Subspace is a Kotlin Android app for remotely managing BitTorrent clients. The Android application lives in the `:app` Gradle module.

## Project Layout

Under `app/src/main/kotlin/me/nanova/subspace/`:

- `ui/` contains Compose Material 3 screens, shared components, ViewModels, and theming. Navigation uses Navigation 3.
- `domain/` contains models, repository interfaces, and use cases.
- `data/` contains repository implementations, Retrofit and Moshi API code, Room and Paging storage, and preferences.
- `di/` contains Hilt bindings and configuration.

Android resources live in `app/src/main/res/`. JVM tests live in `app/src/test/`, and device tests live in `app/src/androidTest/`.

## Build and Test

- Use the Gradle wrapper from the repository root with JDK 21 and the Android SDK platform specified by `compileSdk` in `app/build.gradle.kts`.
- The distribution flavors are `github` and `play`. Use an explicit variant for targeted checks. For changes affecting both flavors, use the CI unit test command.

| Check | Command |
| --- | --- |
| GitHub debug unit tests | `CI_TEST=true ./gradlew :app:testGithubDebugUnitTest` |
| CI unit tests | `CI_TEST=true ./gradlew test --no-daemon` |
| GitHub debug APK | `CI_TEST=true ./gradlew :app:assembleGithubDebug` |
| GitHub debug device tests | `CI_TEST=true ./gradlew :app:connectedGithubDebugAndroidTest` |

- Device tests require a running emulator or connected Android device. Debug APKs are under `app/build/outputs/apk/github/debug/`.
- Keep dependency versions in `gradle/libs.versions.toml`. Check `app/build.gradle.kts` and `.github/workflows/release.yml` for release configuration. Keep local SDK settings, signing material, and server credentials out of commits and logs.

### End-to-end tests

- Use the [Android CLI skill](.agents/skills/android-cli/SKILL.md) to install and launch the debug APK on an emulator or test device, exercise the affected UI flow, and verify the result.
- For flows that call a server, run the pinned fixtures from [compose.yml](compose.yml) in a separate test project. Start all three with `docker compose -p subspace-test up -d --wait qbittorrent4 qbittorrent5 transmission`, or name just the services the test needs.
- See [Local Dev](README.md#local-dev) for endpoints, credentials, and emulator networking. Stop the test project with `docker compose -p subspace-test --profile test down`.

## Implementation Guidelines

- Follow the existing flow from Compose UI and ViewModels through use cases and repository interfaces to data implementations. Reuse existing components and Hilt bindings where applicable.
- Keep client-specific API behavior in the data layer and map responses to domain models before rendering them. For qBittorrent API changes, check both supported server families in the README's server compatibility table, especially where filters, states, or actions differ.
- Preserve existing installs when changing Room schemas. Update the migration and its registration when needed. For Paging changes, check refresh and append behavior, including retries after a failed load.
- Put user-facing text in Android string resources and reuse the existing Material 3 theme. Check new Android API calls against the app's `minSdk`.
- For changes to reflective JSON models or R8 rules, validate affected minified release variants and exercise decoding where possible.

## Code Review Protocol

- Conduct comprehensive, multi-pass reviews.
- Do not stop at the first actionable finding.
- Inspect the full diff and affected execution paths.
- Independently examine correctness, regressions,
  edge cases, concurrency, security, performance,
  compatibility, and test coverage.
- Continue until two consecutive review passes
  reveal no new actionable findings.
- Report all validated findings in one response.
- Never impose an arbitrary limit on findings.
- Do not defer discoverable issues to follow-up turns.
- Prioritize findings by severity and confidence.
- Disclose incomplete coverage and verification limits.
- Do not modify code unless explicitly requested.
