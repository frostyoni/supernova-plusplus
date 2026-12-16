# Migrating from com.abrah.supernova

The public package is now **`com.frostyoni.supernovaplusplus`**. Android treats this as a new app; it does **not** replace the old `com.abrah.supernova` test install.

## Before installing

1. Open the old Supernova++ app.
2. Export a backup: Settings → Backup → Export.
3. Keep the backup file somewhere safe.

## Install the new package

1. Install the new APK from the latest GitHub release.
2. Set it as the default home app and grant the permissions you use.
3. Open Settings → Backup → Import and choose the exported backup.
4. Re-add package-bound widgets and shortcuts if Android lost them.
5. Verify scenes, contexts, automation rules/macros, folders, wallpaper, gestures and notification access.
6. Keep or uninstall the old package only after verification.

## What does not transfer automatically

- External widget IDs and the search-bar widget.
- Default-launcher role, notification access, accessibility service, device-admin registration, contacts/calendar/usage permissions and work/private-space grants.
- Per-package widget state.
- Shortcuts may need re-pinning.

The launcher layout, folders, widget stacks, scenes, scene priorities, grouped condition trees, reusable condition groups, contexts, condition delay defaults, parameterized macros, widget refresh policies, scene wallpapers, custom fonts and transitions are carried in the app's manual **Export backup** file. Automation backup is version 2, contextual dock backup is version 2 and macro backup is version 2 for the grouped-logic and parameter releases; pre-1.1.9 builds reject those newer sections instead of partially dropping them. Scene activation/deactivation trees travel inside the scenes preference rather than a versioned section, so older builds ignore them and fall back to the legacy flat condition lists (losing OR/NOT grouping and saved-group references): restore any backup that uses scene trees with v1.1.9 or newer. Automation event history, the current manual scene override and pending runtime timers are intentionally not carried; after import, automatic scenes may evaluate and apply anew. Android's own device/cloud backup is partial: it includes app files but not every shared-preference store, so use Export backup for a complete move.

## Reverting

The old package stays installed, so you can switch back until you uninstall it. Do not clear its storage before verifying the new app.
