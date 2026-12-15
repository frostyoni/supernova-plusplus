# Building Supernova++

## Requirements

- JDK 21 for the Gradle/Android build.
- The project compiles Java/Kotlin 17; `gradle/gradle-daemon-jvm.properties` pins the daemon toolchain to 17.
- Android SDK with the compile SDK used by the project.
- The Gradle wrapper in the repository.

## Build

```sh
JAVA_HOME=/path/to/jdk21 \
ANDROID_HOME=/path/to/android-sdk \
ANDROID_SDK_ROOT=/path/to/android-sdk \
./gradlew :app:assembleRelease
```

Useful checks:

```sh
./gradlew :app:testDebugUnitTest :app:detekt :app:lintVitalRelease
```

If the repository lives on a filesystem that makes Gradle’s daemon JVM configuration unreliable, move `gradle/gradle-daemon-jvm.properties` aside for the build and restore it afterward.

## Signing

Release signing is configured outside the repository. Never commit a keystore, password or `keystore.properties`.

## Automation architecture

- `automation/AutomationEngine.kt` is pure JVM logic: facts in, deterministic scene/context decisions and arbitration out. It owns priorities, activation/deactivation conditions, expiry, minimum hold, timed latches, tie-breaking, hysteresis and next-evaluation wake calculation. Keep Android imports out of it so regression tests need no real Bluetooth devices or chargers.
- `automation/AutomationHub.kt` is the single arbiter that gathers facts/evaluates config, owns runtime state, event history and best-effort wakeups, and notifies the launcher host. Diagnostics read the `SceneDecision` / `ContextDecision` objects it emits; do not reconstruct reasons in UI code.
- `automation/AutomationStore.kt`, `AutomationHistory.kt` and `AutomationMacros.kt` keep persistence separate: persistent configuration travels in backups (with version gates); event history, manual override and pending runtime state stay local and are excluded. `MacroRuntime.kt` bounds execution (60 s, 64 steps, 400 ms cooldown, re-entrancy guards) and lives in an application-scoped coroutine.
- `AutomationReceiver.kt` / monitors only acquire facts and schedule best-effort wakeups; there is no permanent foreground service or continuous polling. Media state is treated as unknown in background snapshots and reconciled on resume.
- Settings UI lives in `ui/settings/Automation*.kt`, `MacroSettings.kt`, `SceneSettings.kt`, `ContextualDockSettings.kt`, `WidgetLifecyclePanel.kt`, `FeatureDependencyPanel.kt` and `PerformanceHistoryPanel.kt`. Use the shared `AutomationUi` sheet and keep the interactive smoke paths (guided setup, macro editor run/reorder, scene and context menus, widget fixes, App health) in the release check.

## Versioning

- `major.minor.feature.micro`: tiny fixes take a fourth component, e.g. `1.1.0.1`.
- A notable feature takes a feature bump, e.g. `1.1.1` for the transition work.
- A larger release takes a minor bump, e.g. `1.2.0`.
- `versionCode` increments monotonically for every published build; never reset it.
- GitHub release tags mirror `versionName` without the leading `v` if one is used.
- Add `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` for every publish. The build attaches that directory as app assets, so Settings → About → What's new reads the release notes matching the versionCode. Keep the file under 500 characters for store limits.
- Update `README.md` (current release), `docs/FEATURES.md`, `PRIVACY.md` and this file when a release adds user-facing features, permissions or stored data.

## Package identity

- Release: `com.frostyoni.supernovaplusplus`
- Debug: `com.frostyoni.supernovaplusplus.debug`
- Kotlin namespace remains `com.supernova.launcher`; that is not the installed identity.

## Upstream sync

- Upstream remote: `origin` → `tanujnotes/Supernova` (`main` / `dev`).
- Histories are unrelated to `plusplus/main` — port by cherry-pick / hand merge, never merge-base rebase.
- Prefer `origin/dev` for unreleased polish; land easy commits together, hard features one commit each; keep `LauncherPrefs` split, glass, and Contexts intact.
- After a port batch: full `:app:testDebugUnitTest`, `assembleRelease`, bump `versionCode`, refresh the GitHub release APK when shipping.

## Release checks

Run the unit tests, detekt, lintVitalRelease and assembleRelease. Install the resulting APK on the phone/emulator and exercise install, backup import, scene apply, transitions, widget stacks, search and the default-home role before publishing. For automation releases also open Settings → Automation, Guided setup, Macros, Scenes, Contexts, Automation diagnostics, Permission health, Home widgets and App health; verify a Scene/Context Test and a macro run/reorder path. Niche upstream paths (TalkBack Move item, Root lock, Tasker action shortcuts) are covered mainly by unit tests — spot-check when you can.

Release checklist:

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts` and add `<versionCode>.txt` to `fastlane/metadata/android/en-US/changelogs/`.
2. Update `README.md`, `docs/FEATURES.md`, `PRIVACY.md` and `docs/DEVELOPING.md` when behaviour, permissions or stored data changed.
3. Run unit tests, detekt, lintVitalRelease and assembleRelease.
4. Install the release APK on the phone and smoke-test it before tagging.
5. Commit, merge to `main`, create the annotated `v<versionName>` tag, push `main` + tag to the GitHub release repo and mirror, then create the GitHub release with the signed APK and `.sha256` asset and the release notes.
