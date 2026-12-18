# Predictive back audit

Checked against the manifest and back handlers; `enableOnBackInvokedCallback="true"`
is on `<application>` in `AndroidManifest.xml`, so the setting is app-wide. The
unit test `BackupRulesTest.manifestEnablesPredictiveBackAppWide` guards that
attribute.

Test on Android 14+ with **Predictive back animations** enabled in Developer
options. Each gesture should follow the finger and cancel cleanly; completing
the gesture should perform the same action as a Back tap.

## Surfaces with predictive progress

| Surface | Handler | Expected gesture |
| --- | --- | --- |
| App drawer | `DrawerController` registers `PredictiveBack` while open | Sheet follows the finger; cancel springs back open; invoke closes and resets search |
| Folder popup | `FolderPopup` registers `PredictiveBack` while shown | Folder card collapses toward its icon; cancel restores; invoke closes the folder |
| Bottom sheets | `PredictiveSheetDialog` via `Sheets.open` | Sheet translates down with scrim fade; cancel restores; invoke dismisses |
| Widget picker sheet | `WidgetPickerSheet` now uses `PredictiveSheetDialog` | Same sheet follow/cancel/dismiss as other bottom sheets |
| Settings sub-pages and Settings search | `SettingsActivity` registers `PredictiveBack` while its back callback is enabled | Content shifts left and fades with the gesture; cancel restores; invoke runs the same keyboard-hide / parent / search-exit logic as Back |
| Settings root / Style list without an active back callback | Platform task back (no overlay callback registered) | System handles the predictive transition out of Settings |

## Surfaces handled through the launcher's central back callback

`LauncherActivity` dispatches Back through one `OnBackPressedCallback` for the
following overlays. They handle Back correctly on every API level, but they do
not yet drive a finger-following progress animation:

- Long-press menu / Move-item spots (`closeMenuOrMove()`)
- Widget resize frame (`widgets.dismissResizeFrame()`)
- Home edit mode (`editMode.exit()`)
- Desktop previews (`desktopPreviews.dismiss()`)
- Global Search overlay (`search.hide()`)
- Feed pane (`feed.close()`)
- Drawer query -> list -> drawer close

## Other dialogs and activities

| Surface | Handler | Notes |
| --- | --- | --- |
| Onboarding | `OnboardingActivity` `OnBackPressedCallback` | Plain callback; platform handles finish when callback disabled |
| Custom card editor dialog | `CustomCardEditorSheet` `onBackPressedDispatcher` | Plain dismiss callback |
| Material alert dialogs | `MaterialAlertDialogBuilder` | No custom back animation; default dialog back dismisses |
| Context/folder popup menus | Popup windows dismissed by outside/back paths | No predictive progress; Back closes menu through the central dispatcher |

## Regression checklist (Android 14+)

1. Open the app drawer and drag back halfway, cancel, then complete the gesture.
2. Open a folder card, drag back halfway, cancel, then complete it.
3. Open Settings → Automation, open a sheet (simulator/diagnostics), drag back halfway, cancel, then complete it.
4. Open Settings → sub-page (e.g. Scenes), drag back halfway, cancel, then complete it; repeat with Settings search and with the soft keyboard open.
5. Open Settings root and complete a back gesture; the system task animation should run without a custom overlay.
6. Open the widget picker sheet from Home, drag back halfway, cancel, then complete it.
7. Repeat gesture checks for Search, Feed, Home edit mode, long-press menu and widget resize; Back must close each in the same order as before.
8. With TalkBack enabled, trigger a removal/scene Undo and confirm the bar stays up for 15 seconds and the action is reachable.
