# Supernova++

A local-first Android launcher built on Supernova — with full home Scenes, custom transitions, nested folders and widget stacks.

**No ads. No tracking. No accounts. No in-app internet permission.**

Supernova++ is an independent project derived from [Supernova](https://github.com/tanujnotes/Supernova) by Tanuj. It is not an official Supernova build and does not replace the upstream app.

## Install

Download the latest APK from [Releases](https://github.com/frostyoni/supernova-plusplus/releases).

- Package: `com.frostyoni.supernovaplusplus`
- The app installs alongside upstream Supernova and older Supernova++ test builds.
- Coming from the legacy `com.abrah.supernova` package? Follow [docs/MIGRATION.md](docs/MIGRATION.md): export a backup, install the new app, then import it.
- Set Supernova++ as your default home app after installing; Android does not switch it automatically.

`v1.1.2.3` is the current release under the new package. The earlier `v1.0.0` release uses the legacy package.

## What it adds

- **Scenes** — save a whole home setup: pages, folders, widgets, wallpaper and safe settings. Apply it manually or on a weekday/time schedule.
- **Up to 100 pages** — tappable dots up to 10 pages, then a compact page pill that opens a two-column Pages sheet with previews, add, remove, reorder and home-page controls.
- **Custom page transitions** — a visual builder, validated JSON, a full-screen editor and a copyable prompt for an external AI. Nothing is sent from the app.
- **Nested folders** — open folders inside folders, with stacked folder windows and parent zoom, dim, tilt and blur.
- **Menu overhaul** — menus grow from the touch point and retract toward the nearest corner, with icons on every row, compact action strips and a border colour under Style → Popup menu.
- **Languages** — nine locales with an in-app picker on every Android version and Android 13+ per-app language support.
- **Folder swipe shortcuts** — a placed folder can launch its First, Second, Last or a custom position on swipe up or down while a normal tap still opens the folder.
- **Widgets** — stacks, pop-up widgets, per-widget styling and a native Device status widget.
- **Search** — apps, folders, contacts, shortcuts, cards and calculations. Optional local scopes: `!a`, `!fol`, `!c`, `!s`, `!card`, `!calc`.
- **Backups** — local export/import and rolling automatic snapshots.
- **Performance controls** — icon-cache trimming and a local memory/CPU readout.

## Your data stays here

Supernova++ has **no internet permission** and does not fetch RSS, run web bangs or contact an AI service. Web search and provider rows hand a URL to another app; that app may use its own network. Imported layouts, settings, backups, scenes and wallpapers stay in the app’s private storage on the phone.

Optional permissions are requested only for the features that need them: notification access for badges and media, contacts for contact search, calendar for events, accessibility/device admin for screen locking, and private-space access for Android 15+ profiles. See [PRIVACY.md](PRIVACY.md).

## First run

1. Set Supernova++ as the default home app.
2. Import a Supernova++ backup if you have one. Supernova and compatible third-party launcher backups may import layout, but not every setting, widget, shortcut or folder is guaranteed. Keep the original backup.
3. Grant only the optional permissions you want.
4. Arrange the home screen, then create a Scene when it feels right.

## Local bang examples

Open search and type:

- `!a maps` — apps only
- `!fol Work` — folders only
- `!c Alex` — contacts only
- `!s chat` — shortcuts only
- `!card weather` — cards only
- `!calc 12*8` — calculator only

An explicit bang works even when that provider is disabled in normal search. Unknown bangs are treated as ordinary text.

## Project links

- [Feature reference](docs/FEATURES.md)
- [Migrating from the legacy package](docs/MIGRATION.md)
- [Privacy](PRIVACY.md)
- [Building from source](docs/DEVELOPING.md)

## License and credit

AGPL-3.0. See [LICENSE](LICENSE) and [NOTICE](NOTICE). Supernova++ is derived from Supernova by Tanuj (`tanujnotes`); the original copyright and licence remain in place. Fork-specific features are documented here and should not be attributed to upstream.
