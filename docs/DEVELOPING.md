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

## Versioning

- `major.minor.feature.micro`: tiny fixes take a fourth component, e.g. `1.1.0.1`.
- A notable feature takes a feature bump, e.g. `1.1.1` for the transition work.
- A larger release takes a minor bump, e.g. `1.2.0`.
- `versionCode` increments monotonically for every published build; never reset it.
- GitHub release tags mirror `versionName` without the leading `v` if one is used.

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

Run the unit tests, detekt, lintVitalRelease and assembleRelease. Install the resulting APK on a clean profile and exercise install, backup import, scene apply, transitions, widget stacks, search and the default-home role before publishing. Niche upstream paths (TalkBack Move item, Root lock, Tasker action shortcuts) are covered mainly by unit tests — spot-check when you can.
