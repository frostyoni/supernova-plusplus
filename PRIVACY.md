# Privacy policy

Effective 17 December 2026. Applies to the Supernova++ launcher app
(`com.frostyoni.supernovaplusplus`) wherever it is installed from, including GitHub
releases and locally built APKs.

## In short

Supernova++ collects no data. It has no internet permission, no analytics, no
ads, no accounts and no tracking. Everything it reads stays on your phone,
and nothing is sent to the developer or anyone else.

## What Supernova++ reads locally

Each of these is used only on the device, only for the feature named, and
most are off until you turn the feature on.

| Access | Used for | When it is asked for |
| --- | --- | --- |
| Installed apps (`QUERY_ALL_PACKAGES`) | Showing your apps in the drawer, on the home screen and in search, and the Activities picker | Granted at install; a launcher needs it to work |
| Contacts (`READ_CONTACTS`) | Contacts in search results and the feed's contacts card | Only when you turn on contact search or that card |
| Calendar (`READ_CALENDAR`) | The feed's upcoming events card and calendar-keyword automation conditions in Scenes and Contexts | Only when you add that card or configure a calendar condition |
| Notification access | Notification badges, notifications in an app's long-press menu, the feed's media card, the read-only notification-glance feed card (app, title, text, time and small icon), and detecting whether media is playing for the media-playing automation condition | Only when you turn on one of these features or configure a media condition |
| Nearby devices (`BLUETOOTH_CONNECT` on Android 12+) | Naming paired Bluetooth audio devices for Scene and Context conditions; matching a Bluetooth device by MAC address can work without listing devices | Only when you configure a Bluetooth/device automation condition |
| Accessibility service | Locking the screen, opening Recent apps and opening Quick settings from a gesture or the Home button action. It reads no screen content and nothing you type | Only after you agree in Supernova++'s dialog and switch it on in Android's settings |
| Device admin (force lock only) | Locking the screen from a gesture, as an alternative to the accessibility service. It can't wipe data or change passwords | Only if you choose this lock method |
| Root (`su`) | Optional Lock method that turns the screen off with the power key via a root manager. Nothing is asked until you pick Root or run that lock action | Only if you choose Root as the lock method; no accessibility service |
| Phone (`CALL_PHONE`) | Direct dial shortcuts placed on the home screen | The first time you tap one |
| Post notifications | The "Test notification badge" row in Settings, and the quiet Revert / Keep notification while a Scene or Context **Test** preview is running | Only when you tap those actions |
| Bluetooth profile broadcasts | Best-effort background wakeups for Bluetooth audio/device automation conditions | No extra permission; only used by configured automation conditions |
| Power/date broadcasts and inexact alarms | Best-effort automation checks: power connect/disconnect and date changes while the app process is alive; scheduled deadline alarms, a midnight wake for calendar/all-day rules and a 15-minute charger fallback while charger-dependent rules exist | No extra permission; only used by configured automation conditions |
| Private space apps (`ACCESS_HIDDEN_PROFILES`) | Showing Android 15+ private space apps while Supernova++ is your home app | Granted at install |
| Set wallpaper, close apps, request uninstall | Setting a wallpaper you picked, the optional Close app row, and uninstalling an app you chose | Granted at install; used only when you take that action |

## What Supernova++ stores locally

Your layout, settings, icons, folders, drawer groups, automatic backups and
a crash log are kept in Supernova++'s private app storage on your phone.
Uninstalling Supernova++, or clearing its storage, deletes them.

Automation data is also local only:

- **Persistent configuration:** scenes and their priorities and grouped AND/OR/NOT conditions, reusable named condition groups, contexts and dock/widget bindings, condition delay defaults, structured parameterized macros and widget refresh policies. These can be included in a backup you export yourself and in Android's own backup as described below. Condition groups contain only the same condition settings (device names/MACs, calendar keywords, time windows, charging/media/usage thresholds) already described above; macro placeholders contain no user data until you supply arguments at run time.
- **Local runtime data:** the current manual baseline/override, the scoped automatic-scene baseline snapshot and the applied-scene snapshot used to merge back only what a scene changed (layout and scene state only, cleared after a successful restore), pending delay timers and evaluation state, a bounded event history (up to 500 events kept for 7 days), local launcher-originated launch counts for the hourly-usage condition, and bounded performance samples (PSS and startup times). Event history and runtime state are not included in backups. Macro command arguments typed into search are not stored by automation (normal search history settings apply to queries). Hourly usage counts only launches made from this launcher during the current clock hour; Supernova++ never requests Android Usage Access and does not collect general device or app usage, location or screen content.
- **Automation history export:** sharing automation history sends a plain-text file or text through Android's share sheet to the app you choose. Nothing is sent unless you choose it.
- **Why did this change? / Automation simulator:** both read your local rules, current state and local event history on the device. The simulator never changes or saves your home or rules; nothing is transmitted.

## When something leaves your phone

Only when you do it yourself:

- **Web search.** Tapping a web search result opens your browser with your
  query on the search engine you picked. From then on that search engine's
  and that browser's privacy policies apply.
- **Sharing.** Export backup, Export automation history, Share crash log and
  transition-pack sharing hand a file or text to the app you choose. The crash
  log holds the error, the app version and the device model, and is sent only
  if you share it.
- **Copy prompt for an AI.** The prompt copy actions for transitions and
  condition expressions place text on your clipboard; the condition prompt
  includes the grammar, your available saved condition group names and your
  current condition expression. Supernova++ sends nothing itself. If you paste
  the prompt into ChatGPT, Claude, Gemini or another external chat service,
  that service's privacy policy applies to what you paste.
- **Report an issue** opens a new GitHub issue in your browser with the app
  version, Android version and device model filled in. You can edit or
  remove these before posting.
- **Android backup.** If Android's own backup is on, Android backs up
  Supernova++'s launcher layout and settings (the main DataStore), saved scene
  layouts and wallpapers, the custom label font, and configuration
  SharedPreferences: contexts, macros, condition groups, automation delay and
  widget-refresh settings, saved themes, custom transitions and motion
  settings. It deliberately excludes automation event history, performance
  samples, the crash log, automatic backups, automatic-scene baseline/applied/trial
  snapshots (including their wallpaper files/fingerprints), local launch and search usage, device-vitals/UI-only state, and
  automation runtime state (manual override, pending timers/latches). These
  rules apply to both cloud backup and device transfer. Use the app's
  **Export backup** for a full manual move of layout and persistent automation
  configuration. Supernova++ doesn't send these itself; your device backup
  settings control it.

## Children

Supernova++ is not aimed at children and collects no data from anyone.

## Changes

Changes to this policy are published in this file in the source repository,
with a new effective date. Its history is public.

## Contact

Questions: open an issue at https://github.com/frostyoni/supernova-plusplus/issues.
