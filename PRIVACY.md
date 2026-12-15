# Privacy policy

Effective 2 December 2026. Applies to the Supernova++ launcher app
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
| Calendar (`READ_CALENDAR`) | The feed's upcoming events card | Only when you add that card |
| Notification access | Notification badges, notifications in an app's long-press menu, the feed's media card, and the read-only notification-glance feed card (app, title, text, time and small icon) | Only when you turn on one of these |
| Accessibility service | Locking the screen, opening Recent apps and opening Quick settings from a gesture or the Home button action. It reads no screen content and nothing you type | Only after you agree in Supernova++'s dialog and switch it on in Android's settings |
| Device admin (force lock only) | Locking the screen from a gesture, as an alternative to the accessibility service. It can't wipe data or change passwords | Only if you choose this lock method |
| Root (`su`) | Optional Lock method that turns the screen off with the power key via a root manager. Nothing is asked until you pick Root or run that lock action | Only if you choose Root as the lock method; no accessibility service |
| Phone (`CALL_PHONE`) | Direct dial shortcuts placed on the home screen | The first time you tap one |
| Post notifications | The "Test notification badge" row in Settings, and the quiet Revert / Keep notification while a Scene or Context **Test** preview is running | Only when you tap those actions |
| Private space apps (`ACCESS_HIDDEN_PROFILES`) | Showing Android 15+ private space apps while Supernova++ is your home app | Granted at install |
| Set wallpaper, close apps, request uninstall | Setting a wallpaper you picked, the optional Close app row, and uninstalling an app you chose | Granted at install; used only when you take that action |

## What Supernova++ stores locally

Your layout, settings, icons, folders, drawer groups, automatic backups and
a crash log are kept in Supernova++'s private app storage on your phone.
Uninstalling Supernova++, or clearing its storage, deletes them.

## When something leaves your phone

Only when you do it yourself:

- **Web search.** Tapping a web search result opens your browser with your
  query on the search engine you picked. From then on that search engine's
  and that browser's privacy policies apply.
- **Sharing.** Export backup and Share crash log hand a file to the app you
  choose. The crash log holds the error, the app version and the device
  model, and is sent only if you share it.
- **Report an issue** opens a new GitHub issue in your browser with the app
  version, Android version and device model filled in. You can edit or
  remove these before posting.
- **Android backup.** If Android's own backup is on, Android may include
  Supernova++'s app files and some settings in your device backup (for
  example to your Google account) or copy them to a new phone. Android
  backup is not complete: some shared preferences may be excluded. Use the
  app's **Export backup** for a full move. Supernova++ doesn't send these
  itself; your device backup settings control it.

## Children

Supernova++ is not aimed at children and collects no data from anyone.

## Changes

Changes to this policy are published in this file in the source repository,
with a new effective date. Its history is public.

## Contact

Questions: open an issue at https://github.com/frostyoni/supernova-plusplus/issues.
