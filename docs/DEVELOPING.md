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
./gradlew :app:testDebugUnitTest :app:detekt :app:lint
./gradlew :app:lintVitalRelease
```

If the repository lives on a filesystem that makes Gradle’s daemon JVM configuration unreliable, move `gradle/gradle-daemon-jvm.properties` aside for the build and restore it afterward.

## Signing

Release signing is configured outside the repository. Never commit a keystore, password or `keystore.properties`.

## Automation architecture

- `automation/AutomationEngine.kt` is pure JVM logic: facts in, deterministic scene/context decisions and arbitration out. It owns priorities, grouped activation/deactivation condition trees (nested AND/OR/NOT and reusable group references), expiry, minimum hold, timed latches, tie-breaking, hysteresis and next-evaluation wake calculation. Keep Android imports out of it so regression tests need no real Bluetooth devices or chargers.
- `data/ConditionTree.kt` defines the serializable condition expression (`ConditionNode` with LEAF/AND/OR/NOT/GROUP kinds, `ConditionGroup`) and pure tree helpers (leaf collection, cycle/depth checks, `removeAt`, legacy flat-list conversion, `needsAdvancedEditor` for the Basic/Advanced default). `MAX_DEPTH = 8` caps saved-group reference chains; `MAX_EVAL_DEPTH = 64` is the shared evaluator/collector safety limit. `data/ConditionText.kt` is the pure lexer/recursive-descent parser and canonical formatter for the same tree; parsing can reuse existing node IDs, duplicate group names format as `group id`, and time formatting is ASCII/locale-independent — keep the grammar in sync with every leaf field and add round-trip/error tests when a trigger changes. `data/ConditionPrompt.kt` builds the copyable AI prompt from the same grammar and exact saved-group references; keep it in sync with `ConditionText` and cover it with tests. `AutomationStore` persists named condition groups in configuration backup version 2; `ContextRules` backup version 2 carries optional context trees; `Scene` carries optional activation/deactivation trees (older pre-1.1.9 builds ignore those scene tree fields, so backups using them require v1.1.9+). Missing or cyclic group references evaluate false (with tri-state `certain` keeping unknown leaves from becoming positive inside NOT). `AutomationEngine` keys leaf hysteresis by rule scope + condition content + occurrence, never node IDs or sibling paths, so text round-trips and reordering keep delays. `ui/settings/ConditionTreeUi.kt` is the shared basic/advanced visual and text tree/group editor; all modes edit the same `ConditionNode`, Basic keeps AND/OR/NOT/delays/saved groups while Advanced adds nesting, wrap/move, text editing and the AI prompt, group names are kept unique, and both text validation and Save reject empty required rules and empty groups. Summaries/diagnostics/conflict checks read formatted or expanded trees and `EvaluatedCondition` instead of re-deriving logic. `data/CopyNames.kt` is the shared unique-name helper for duplicate actions.
- `automation/AutomationHub.kt` is the single arbiter that gathers facts/evaluates config, owns runtime state, event history and best-effort wakeups, and notifies the launcher host. Diagnostics read the `SceneDecision` / `ContextDecision` objects it emits; do not reconstruct reasons in UI code. `AutomationHubEnv` (`AutomationHubEnv.kt`) is the Android seam: production wires stores/history/alarms/snapshots and tests build the hub with an in-memory environment and fake host (`AutomationHubTest`). Baseline lifecycle rules live in `automation/AutomationBaselineSession.kt` (fresh snapshot on every baseline→scene, abort on capture/save failure, keep across scene→scene, clear only after successful restore or a manual scene) and wake calculation in `automation/AutomationWakePolicy.kt` (15-minute charger fallback while charger-dependent rules exist). The foreground monitor (`ui/ContextualDockMonitor.kt`) is re-planned through `host.onAutomationRulesChanged()` whenever scenes or configuration rules change, and evaluates once before stopping when the last rule goes away. `data/SceneStateSnapshot.kt` defines the scoped scene/baseline snapshot (layout, scene prefs, font, transition/motion/speed/wallpaper) and extracts only that scope from existing scene layout backups; `LauncherRepository.exportSceneSnapshot` / `restoreSceneLayout` / `restoreSceneBaseline` must never touch macros, contexts, condition groups, themes or other standalone stores. `data/SceneStateMerge.kt` is the pure three-way restore merge (baseline / applied-scene snapshot / current): only keys, layout items and scene extras the scene changed are restored, while edits made during the scene survive. The baseline file is `automation_scene_baseline.json` and the middle-point snapshot is `automation_scene_applied.json`; both are local and cleared together. Missing or unreadable baselines keep the current layout, reset applied state to baseline and notify the host once. Legacy `automation_baseline.json` is discarded on startup.
- `automation/AutomationStore.kt`, `AutomationHistory.kt` and `AutomationMacros.kt` keep persistence separate: persistent configuration travels in backups (with version gates; current automation/context/macro backup versions are 2); event history, manual override and pending runtime state stay local and are excluded. Automation config (hysteresis, widget policy, condition groups) lives in SharedPreferences `automation_config` (migrated from `automation_runtime`), while runtime state stays in `automation_runtime` so Android backup rules can include config and exclude runtime. `MacroRuntime.kt` bounds execution (60 s, 64 steps, 400 ms cooldown, re-entrancy guards), lives in an application-scoped coroutine, and resolves parameterized macro placeholders (`{1}`… in targets, `numberArg` for numeric fields) with missing/invalid arguments failing cleanly into history. Search command bangs render inline `SearchResult.Command` rows and only execute on Enter/tap, never per keystroke; no toasts for intermediate arguments.
- `AutomationReceiver.kt` / monitors only acquire facts and schedule best-effort wakeups; there is no permanent foreground service or rapid polling. `automation/AutomationMonitorPlan.kt` derives which foreground listeners/ticks are needed from configured conditions (plus macro conditions and scheduled scenes); `ContextualDockMonitor` registers nothing when there is no work and skips unused fact gathering. `AutomationHub.onFacts` drops identical fact snapshots when no deadline is due and only writes runtime state when it actually changed. Manifest filters are limited to Android implicit-broadcast exceptions (explicit TICK alarm, TIME_SET/TIMEZONE_CHANGED, Bluetooth profile broadcasts); power/date changes are registered dynamically by `AutomationHub` while the process is alive, and inexact alarms cover midnight rollover and a 15-minute charger fallback when it is not. Media state is treated as unknown in background snapshots and reconciled on resume. `app/src/main/res/xml/backup_rules.xml` and `data_extraction_rules.xml` use the same explicit whitelist of layout/scene files and configuration SharedPreferences; keep `BackupRulesTest` updated when adding a new store or file.
- Dry-run and helper logic stays pure and tested: `automation/AutomationSimulator.kt` feeds an invented `SimulationInput` through the real context/scene evaluator (no Android imports) and `simulateTimeline` carries state across timed snapshots; `automation/AutomationConflictFinder.kt` sweeps weekdays, clock minutes and relevant signals (capped by `DEFAULT_MAX_COMBINATIONS`) for never-winning scenes, ties and situations where no scene wins; `data/SceneStarters.kt` defines the Car/Work/Night trigger presets, and `data/MotionDefaults.kt` defines the Balanced motion match/preset constants. `AutomationDiagnostics.showWhyChanged` / `showEventReplay` and the simulator sheet only read these decisions/events; neither applies, saves or logs automation changes. Undoing an automatic scene uses `AutomationHub.undoAutomaticScene` (restoring either the manual baseline scene or the scoped snapshot and setting the baseline override) and `undoAutomaticSceneEnd` (bringing an ended scene back as a manual hold); Home also shows a persistent pause chip while a manual override is active and a timestamped undo card for background applies.
- Settings layout: `SettingsActivity` builds the short root plus a synthetic **Advanced** section (its child pages remain in `SettingsCatalogue.sections` so search works and `subPageParents` returns Back to Advanced). `ui/settings/MotionSettings.kt` owns the Motion subpage (linked from Home screen) with the Balanced default and every individual motion picker/builder; keep the individual builders listed there when adding new ones.
- Predictive back: `ui/PredictiveBack.kt` wraps `OnBackInvokedDispatcher.PRIORITY_OVERLAY` (API 33 callback, API 34+ `OnBackAnimationCallback` progress). `DrawerController`, `FolderPopup`, `SettingsActivity`, `PredictiveSheetDialog` (all `Sheets.open` sheets and the widget picker) register while visible and unregister on close/dismiss; `AndroidManifest.xml` sets `enableOnBackInvokedCallback="true"` app-wide. Below API 33 the previous Back paths and folder popup behavior are untouched. See `docs/PREDICTIVE-BACK-AUDIT.md` for the surface list, remaining plain-callback overlays and the Android 14+ device checklist. `HomeEditController` adds the edit-mode "Why did this change?" pill (`LauncherActivity.openWhyChanged`).
- Settings UI lives in `ui/settings/Automation*.kt`, `MacroSettings.kt`, `SceneSettings.kt`, `ContextualDockSettings.kt`, `MotionSettings.kt`, `WidgetLifecyclePanel.kt`, `FeatureDependencyPanel.kt` and `PerformanceHistoryPanel.kt`. Use the shared `AutomationUi` sheet and keep the interactive smoke paths (guided setup, macro editor run/reorder, scene and context menus, simulator, starter preview, widget fixes, App health) in the release check.

## Versioning

- `major.minor.feature.micro`: tiny fixes take a fourth component, e.g. `1.1.0.1`.
- A notable feature takes a feature bump, e.g. `1.1.1` for the transition work.
- A larger release takes a minor bump, e.g. `1.2.0`.
- `versionCode` increments monotonically for every published build; never reset it.
- GitHub release tags mirror `versionName` without the leading `v` if one is used.
- Add `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` for every publish. The build attaches that directory as app assets, so Settings → About → What's new reads the release notes matching the versionCode. Keep the file under 500 characters for store limits.
- Update `README.md` (current release), `docs/FEATURES.md`, `PRIVACY.md` and this file when a release adds user-facing features, permissions or stored data.
- Localization: every translatable string and plural must exist in each locale's `values-xx/strings.xml` or its explicit English fallback `values-xx/strings_fallback.xml`. `LocaleCoverageTest` enforces this; MissingTranslation is intentionally not in `lint-baseline.xml`, so CI catches new keys that do not land in a locale.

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

Run the unit tests, detekt, full `:app:lint`, lintVitalRelease and assembleRelease. `:app:detekt` uses `app/detekt-baseline.xml`; when existing code legitimately changes signatures, refresh it with `:app:detektBaseline` and then fix or explicitly baseline only the new findings. Install the resulting APK on the phone/emulator and exercise install, backup import, scene apply, transitions, widget stacks, search and the default-home role before publishing. For automation releases also open Settings → Automation, Guided setup, Macros, Scenes, Contexts, Automation diagnostics, Permission health, Home widgets and App health; verify a Scene/Context Test and a macro run/reorder path. Niche upstream paths (TalkBack Move item, Root lock, Tasker action shortcuts) are covered mainly by unit tests — spot-check when you can.

Release checklist:

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts` and add `<versionCode>.txt` to `fastlane/metadata/android/en-US/changelogs/`.
2. Update `README.md`, `docs/FEATURES.md`, `PRIVACY.md` and `docs/DEVELOPING.md` when behaviour, permissions or stored data changed.
3. Run unit tests, detekt, `:app:lint`, lintVitalRelease and assembleRelease.
4. Install the release APK on the phone and smoke-test it before tagging.
5. Commit, merge to `main`, create the annotated `v<versionName>` tag, push `main` + tag to the GitHub release repo and mirror, then create the GitHub release with the signed APK and `.sha256` asset and the release notes.
