# Supernova++

A local-first, privacy-first **Android launcher with contextual automation** built on [Supernova](https://github.com/tanujnotes/Supernova) — scenes, contexts, grouped AND/OR/NOT rules, reusable condition groups, parameterized multi-action macros, authored motion, nested folders, widget stacks, a contextual dock, liquid glass, and a full settings surface you can actually finish reading.

**No ads. No tracking. No accounts. No in-app internet permission.**

Supernova++ is an independent project derived from Supernova by Tanuj. It is not an official Supernova build and does not replace the upstream app.

<!-- Screenshots: add a short strip here when ready. -->

## What it can do

A capability map of the shipped launcher. For maturity notes and contributor detail, see [docs/FEATURES.md](docs/FEATURES.md).

### Home screen

- Up to **100 pages**, with tappable dots to 10 and a compact `current / total` pill past that
- **Pages sheet** — two-column previews, set home, move, remove, add
- Desktop **grid**, icon size, labels (size / font / shadow / single-line), custom `.ttf` / `.otf` font
- Desktop **search bar** — placement, radius, opacity, chips (Voice, Assistant, Date, Play Store, Settings), glass pane
- Wallpaper scroll (on / off / reverse) and wallpaper zoom
- Page indicator styles, colour, auto-hide; infinite scroll; remove empty pages
- Desktop lock, padding, scrims, auto-add new apps
- Widget overlap rules, global widget padding / radius / border / shadow
- Edit-mode drop targets and undo-remove
- Apps: hide / show suspended and system apps; guarded launch for suspended ones

### Dock

- On/off, 3–8 slots (more with Big grid), **1–5 dock pages**, infinite scroll, remember page
- While a page turns or a drag runs, icons stay clipped inside the dock background (corners and inset)
- Empty-slot **suggestions** (recent apps; off by default)
- Background: none / rounded / **liquid glass** (nine optics: tone, backdrop, thickness, blur, tint depth, highlight, rim, colour split, light angle)
- Opacity, blur, radius, padding, behind-nav option
- Overlay mode and auto-close; independent icon size and labels

### Contexts

- First-class **Contexts** (like Scenes): each gets a name; conditions (charging, headphones, …) sit under it in the list, with a sectioned editor, condition delay pills and safe delete
- Conditions: wired headphones, Bluetooth audio, a specific paired device by name or MAC, media playing, charging (cable / wireless / fast / slow / full / not charging), calendar keyword, time window, hourly launcher usage — combine with AND
- **Dock** can turn to a page when a context is active (glow + arrow; optional auto-turn, off by default)
- **Widget stacks** can auto-surface a member linked to a context
- List order is priority (first match wins); overlapping setups show a warning you can open — nothing is auto-disabled
- Guided context wizard, **Test** preview, permissions explained in settings; user override always kept

### Automation, diagnostics & macros

- **One deterministic local engine** for Scenes, Contexts and Macros: scenes replace your home layout; contexts switch dock pages or widget stacks; macros run structured actions from a `!shortcut`
- **Scene arbitration** — explicit numeric priority, extra activation conditions, deactivation conditions, expiry after minutes, minimum active duration, and activate/deactivate macros. Timed scenes latch until exit/expiry or a newer scheduled occurrence; ties prefer more conditions, then the most recently fired schedule, then list order
- **Manual baseline** — applying a scene yourself protects it from automatic scenes until you choose **Resume automatic**; a Scenes banner shows when automation is paused and lets you resume in one tap. Without a manual scene, a fresh **scoped** baseline snapshot is captured every time the launcher leaves for an automatic scene and restored when automation ends; it covers only layout, scene settings, motion/transition state, animation speed and wallpaper, preserves macros/contexts/groups/themes edited during the scene, clears after a successful restore, and aborts the scene if it cannot be saved. A manual scene apply discards any old automatic baseline
- **Shared condition engine** — Bluetooth/device by name or MAC, wired headphones, media playing, charging states (any/full/cable/wireless/fast/slow/not charging), calendar keyword, time window, and hourly launcher usage (counts only apps opened from this launcher during the current clock hour — never Android Usage Access)
- **Grouped conditions (AND / OR / NOT)** — build nested condition trees instead of only flat AND lists: e.g. `(Bluetooth = Car OR Bluetooth = Android Auto) AND (Weekend OR time window) AND NOT(wireless charging)`. The editor opens in **Basic** for flat rules: match all (AND) ↔ match any (OR), **Exclude with NOT** (and stop excluding), edit delays, add/remove conditions and add saved groups. Switch to **Advanced** (nested trees open there automatically) for nested groups, wrap-in-new-AND/OR, move up/down, detach saved groups, text editing and the AI prompt; AND/OR/NOT stay available in both modes. Everything the text form can express is buildable through taps, including all trigger types and parameters. Leaves keep their individual entry/exit delays across text round-trips, ID changes and sibling reordering; diagnostics render the same tree with ✓/✗/waiting states
- **Parseable text mode** — tap **Edit as text** in the Advanced editor for a compact canonical grammar that stays in sync with the visual editor: `(device "Car" OR device "Android Auto") AND time weekend all-day AND NOT charging wireless`. Supports `AND`/`OR`/`NOT`, parentheses, precedence (NOT > AND > OR), every leaf token (`wired`, `bluetooth`, `media`, `charging cable|wireless|fast|slow|any|full|not`, `uncharged`, `calendar "x"`, `time weekdays 09:00-17:00`, `usage >= 10`, `device mac "AA:BB" name "Car"`), saved-group references `group "Car mode"` (or `group id "..."` for a missing or duplicate-named group), `ALWAYS`/`NEVER`, and per-leaf delays `[entry=2s exit=5s]`. **Copy prompt for an AI** copies a ready-to-send prompt with the grammar, exact saved-group references and current expression to the clipboard; nothing is sent by the app, and the reply pastes back into the validated editor. Tappable examples fill the editor (charging except wireless, car audio, weekday work+calendar, delays, saved group), a live status line validates as you type with the character position of errors, and Save stays disabled for invalid text, empty required rules and empty groups; formatting round-trips losslessly with ASCII 24-hour times under any locale
- **Reusable condition groups** — save a named condition set (e.g. “Car mode” or “Weekend”) in Settings → Automation → Condition groups and reference it live from any Scene activation/deactivation tree or Context. Editing the group updates every rule that references it; duplicate a group or detach a reference to make a variant; new or renamed groups get a unique name automatically. Saved groups can reference other saved groups up to 8 levels deep (boolean/group trees have a 64-level safety limit). Missing or cyclic references are shown clearly and never match silently, including inside NOT
- **Condition delays (hysteresis)** — configurable entry and exit delays per condition with global defaults for Bluetooth, charging and other conditions (all off by default). Boundary and pending-state deadlines use best-effort inexact alarms; manifest-exempt time/timezone/Bluetooth broadcasts plus dynamic power/date receivers cover the live process, with midnight wakes for calendar/all-day rules and a 15-minute charger fallback only while charger-dependent rules exist. The foreground monitor registers only the listeners/ticks configured rules (and macro conditions) need, and identical facts skip evaluation/state writes. No foreground service and no rapid polling
- **Guided setup** — plain-language wizards in Settings → Automation, Scenes and Contexts: build a scene from your current home screen with a simple trigger, build a dock context (asking switch automatically vs show a hint arrow), or create a `!command` shortcut. Done screens offer preview/test, run now and edit actions. A “How automation works” sheet explains the model
- **Multi-action macros** — a structured builder, no scripting language: Apply scene, Release manual override, Launch app, Show popup widget, Select widget-stack member, Navigate to page/widget, Open folder, Wait, Run another macro. Optional per-step condition, step reordering, rename/token validation, launch-order warning and **Run shortcut now** from the editor. **Parameterized shortcuts** let steps use `{1}`, `{2}` … placeholders in targets or numeric fields; run `!shortcut value` (quotes keep spaces together), with inline required-argument hints and an argument prompt for Run now (kept open if arguments are missing). Parameterized shortcuts are marked unavailable in scene activate/deactivate pickers and excluded from nested-step targets because those paths supply no arguments. Stack-member arguments are 1-based member numbers. Legacy single-line scene/folder bang macros migrate automatically. Execution is bounded (60 s, 64 steps, re-entrancy/cooldown guards); automation-run macros cannot override scene arbitration
- **Duplicate and tweak** — scenes have Duplicate (copies layout, triggers, priorities, macros and style under a unique name, then opens the copy’s menu); contexts duplicate with conditions and dock binding (the copy starts off); macros duplicate with a fresh unique `!token`; saved themes and condition groups duplicate with unique names too
- **Undo automatic scenes** — applying an automatic scene shows an **Undo** bar on Home; Undo restores the previous baseline (manual baseline scene or scoped snapshot) and holds automatic scenes there until you choose Resume automatic
- **Why did this change?** — long-press Home to open edit mode and tap **Why did this change?** for the current winner, recent automation events and the full scene/context state without leaving Home
- **Automation simulator** — Settings → Automation → **Automation simulator** dry-runs the real evaluator across day, time, charging/cable/wireless/fast/slow, Bluetooth/wired audio, named devices, media, calendar keywords and hourly usage; nothing is applied, saved or logged
- **Automation diagnostics** — “What is automation doing?” and “Why is this scene active?” show active/suppressed/inactive reasons, condition ✓/✗/waiting states (including the time a pending delay ends), expiry, next evaluation and plain-language summaries. A conflict visualizer lists overlapping scenes and contexts, expanding grouped condition trees and saved groups
- **Local event history** — 500 events / 7 days kept on this phone and excluded from backups; records trigger, check, match, chosen, applied, failed and skipped events with source and detail. View, clear or share from Settings → Automation
- **Permission health** — derives required permissions from configured scenes and contexts, shows which rules use each permission, marks unused ones as optional, and keeps unrelated launcher permissions under Settings → Permissions
- **Home widgets monitor & refresh policy** — lists current widget bindings and recent widget events; broken rows open fix actions (show on Home, remove widget/card, clear popup widget, open app info, Search settings). Built-in widgets can refresh on visibility, scene changes and battery/system events; third-party widgets stay provider-driven
- **App health** — groups the feature dependency map (what each feature needs on this Android version/phone) and bounded local performance history (PSS and startup samples) in one place. Backup import checks compatibility and names unknown future sections/settings before restoring

### App drawer

- Styles: vertical grid, paged grid, vertical list
- Sort: alphabetical, reverse, install date, most / recently used; optional in-drawer sort buttons
- Open motion: slide up / zoom / fade / **custom timeline builder**
- Gesture-**scrubbed** custom timelines (drag the animation instead of only playing it)
- Separate portrait and landscape grids; icon size; padding; background opacity and blur
- Frequent row, fast scroller, **alphabet index**, left-handed layout, start-list-lower for thumb reach
- Pull-to-search; drawer search bar (placement, glass, chips)
- **Tabs & groups**, smart folders, folders-first, work tab, default tab, hide All, isolate / loop tabs
- Hidden apps; remember position; auto-close; swipe indicator and haptic

### Folders

- **Nested folders** with a stacked window stack (outside tap / Back closes the front card; Home closes the stack)
- Spring-loaded open on drag-hover (including nested)
- Preview style, prioritise first member, folder columns, icon size, labels, per-item hidden labels
- Window or full-width mode; open offset (cover / above / below / corners); open animation (default / pop / fade / slide / zoom / **custom builder**)
- Folder **glass** (frost + tint + background blur where supported); shadow and border; distinct look for subfolders
- Nested parent motion: zoom / dim / tilt / blur presets and sliders, plus a **folder motion timeline** builder (tilt is held at 0 while folder glass is on; your tilt value is kept)
- Folder swipe up / down → First / Second / Last / custom member
- Optional **swipe-to-open folder**: tap launches the first member; swipe opens the folder (the inverse of the shortcuts above)

### Icons, labels & badges

- Match all sizes; reshape legacy; normalize footprint
- Icon packs, shapes, themed icons (Android 13+) with optional auto-generate
- Icon **glass** (frost + tint); shadow with light direction; global and per-icon rotation (−45°…+45°)
- Optional **allow icon resize** so rotated icons shrink to fit instead of clipping
- Custom icons per app / folder; label colour; bulk reset for custom icons and hidden labels
- Notification badges: dynamic / dots / numeric; colour, text colour, size, corner, outline, position; settle animation; test badge from Settings

### Popup menus

- Grow from the touch point, retract toward the nearest corner
- Icons on every row; configurable home / drawer row sets (optional **Uninstall** off by default; Close app)
- Popup style, grouped shortcuts, card backgrounds, inline notification lines
- Action picker: launch activity, apply scene, open Scenes, and more

### Search

- Providers: apps, folders, contacts, shortcuts, cards, calculator; optional hidden-app search
- Optional **Fuzzy match** (off by default): letter sequences with gaps (`sptf` → Spotify, `gmn` → Gemini) in search and the drawer filter
- Web engines: Google, DuckDuckGo, Brave, Bing, Ecosia, Startpage, Qwant, Yahoo, Yandex, Kagi, or a custom URL (handed off to another app)
- Chips: Play Store, Maps, YouTube, Wikipedia, Spotify, Google
- Window or immersive mode; empty window shows **Frequent / Recent / New·Updated** app tabs (two rows) when Suggested apps is on — not a second drawer
- Dragging search results keeps the keyboard up so rows under the IME stay reachable
- Recent searches; private keyboard; contact cards
- Local bangs: `!a`, `!fol`, `!c`, `!s`, `!card`, `!calc`, `!p` / `!page`, `!w` / `!widget`, `!settings`, `!scenes`
- **Argument-taking bangs show inline command rows** while you type instead of firing early: `!p` lists all home pages and filters to a page as you type `4` (Enter/tap opens Pages or jumps); `!w` lists matching home widgets live with no queued ambiguity toasts (Enter/tap lands); `!settings` lets you finish the setting query before opening Settings search
- **Multi-step macros** as `!name` commands: build, reorder, condition, parameterize and test-run them in Settings → Automation (also reachable from Search settings). Legacy single-line bang macros such as `!work scene:Work` still import and work
- **Settings search by value** — `!settings animation speed` or `!settings dark mode` jumps directly when there is one visible match, otherwise opens the matching results list; value searches need a setting-name anchor

### Feed

- Optional swipe-left feed with edge swipe; swipe it back to dismiss
- Optional shortcut panel: scrollable app rail with up to 5 horizontally swipeable pages (page dots, per-page apps/widgets), long-press a shortcut to remove or move it, add-app/widget button; grows into a grid when it holds widgets; with the panel on, an edge swipe inward while the feed is open collapses back to the panel
- Contexts can bind a shortcut panel page, like a dock page
- Shortcut panel widgets share the feed's widget-card model (restore, backup and lifecycle included); each has a controls button (or long-press) to resize height, open widget settings, move page or remove
- Panel background image, colour/opacity and blur (Feed settings, shown when the panel is on)
- Cards: media, calendar, contacts, usage (local launch counts), notification glance (off by default)
- Custom cards: featured app / widget, action rows, height, background, pin, reorder
- Search bar, shade colour, background blur

### Widgets

- **Stacks** — up to 12 members in one cell; **drag a single widget onto another** to stack, or manage from the sheet (reorder / add / remove / front); swipe to switch with a light haptic
- **Auto-surface** — bring forward the member used most in the current six-hour band, or one linked to an active contextual dock rule (master switch off by default)
- **Pop-up widget** — bind any widget (KWGT shines here) to an icon’s swipe; positioned card with resize, change, remove; also bindable as a gesture action
- Per-widget radius, border, shadow and padding (long-press → Style & padding)
- Native **Device status (Vitals)** widget — battery ring and charge time, temperature sparkline, memory / storage, optional CPU; theme-aware; per-widget history

### Motion & animations

- **Balanced default motion** — one smooth style for launch, drawer, folders and scrolling in Settings → Home screen → Motion, with every individual picker and timeline builder kept in the same page
- **Predictive back** follows your finger on the app drawer, folder cards and bottom sheets (Android 13+, with gesture progress on Android 14+)
- **20+ page scroll effects**, plus a full **custom transition builder** (two-lane chip timeline, cross-lane drag, presets, undo/redo, JSON, shareable transition packs)
- Unlock / cold-open motion (optional; off by default) with its own builder and Cheap / Good blur
- Custom builders also for **drawer open**, **folder open**, and **nested folder stack**
- Shared motion duration control, 0.25× slow-mo preview, and a copyable external-AI prompt (nothing is sent from the app)
- Global animation speed (including a 10–500% custom slider with snap + tap-to-type); launch animation styles; disable-all switch
- Micro-feel: swipe-launch nudge, press spring, edit wiggle ease-in, search top-hit rise, badge settle, stack haptic tick
- Liquid glass and unlock blur degrade safely — a rejected shader or bad radius will not take the launcher down

### Home pages

- Up to **100** pages; dots, then a `current / total` pill that opens the **Pages** sheet
- **Bang-only (swipe-hidden) pages** — staging, widget dumps, vaults: skipped by swipe and the indicator, still openable via `!p`, the Pages sheet, or Settings → Home → Hidden pages. Long-press the edit-mode **+** (or the Pages sheet Add tile) to add one already hidden

### Scenes & themes

- **Scenes** save pages, folders, widgets, wallpaper, settings, motion timelines and theme; apply manually or automatically
- Sectioned scene menu (Use, When it runs, Look and motion, Manage) showing current schedule, conditions, priority, timing, macro, theme and “Why” summaries inline
- Schedule by weekday / time; grouped AND/OR/NOT activation conditions and deactivation conditions (with reusable condition groups); expiry and minimum active duration; numeric priority for arbitration; activate/deactivate macros
- Pin a custom page transition and/or a saved theme into a scene
- **Apply** for keeps; **Test** for a two-minute preview with a quiet notification (**Revert** / **Keep**) and the same wipe as Apply — works for scenes and for context dock previews. Applying a scene yourself pauses automatic switching until **Resume automatic**
- Guided scene wizard, plus one-tap **Car / Work / Night quick starters** with a preview of the trigger and what will be captured before saving
- Update from current, duplicate & tweak (opens the copy’s menu), rename, delete
- **Saved themes** with four built-ins (OLED Pitch, Frosted Glass, Warm Paper, Monochrome); save / apply / update / rename / delete / JSON
- Theme mode (light / dark / system / schedule), palette from wallpaper / custom / system, accent colour
- Per-surface style for Home, Drawer, Dock, Folder, Popup, Cards, Search bars and Settings

### Gestures & Home button

- **14 gesture slots** — one-finger and two-finger swipes, double-tap, double-tap-swipe, pinch, rotate
- **24+ actions** — drawer, search, feed, notifications, quick settings, recents, assistant, lock, **reachability** (grid drops a third), jump to page, desktop previews, toggle dock / status bar, launch app / shortcut / folder item / activity / popup widget, private space, apply scene, open Scenes, and more
- Home button re-press: none, search, or the same action set (including Recents, Quick settings, Lock)
- Screen lock via Accessibility, Device admin (force lock), or optional **Root** (`su` power key — no accessibility needed)
- Other apps (KWGT, Tasker, shortcut pickers) can place a **Supernova++ action** shortcut; only offered actions run

### System chrome

- Hide status bar; light / dark / auto status and nav icons
- Transparent status and navigation bars
- Orientation: follow system, or force portrait / landscape (never writes the system auto-rotate setting)

### Backups & setup

- Export / import / share full backups (layout, prefs, scenes and priorities, grouped condition trees, reusable condition groups, contexts, hysteresis defaults, parameterized macros, widget refresh policy, themes, custom font, page transitions, drawer / folder / unlock motion timelines, contextual dock)
- **Android Auto Backup / device transfer** includes the launcher layout, scene files, custom font, and configuration SharedPreferences (contexts, macros, condition groups, delay/widget-refresh settings, themes, transitions, motion); history, crash log, automatic backups, baseline/trial snapshots, local usage/vitals/UI state and automation runtime state are excluded by explicit backup rules
- Automation runtime state is excluded from manual backups too: event history, current manual override, pending delays/timers and volatile evaluation state stay on the phone
- Backup compatibility inspection names unknown or future versions/sections/settings before restoring; newer automation, contextual dock and macro backup formats are rejected instead of partially restored
- Upstream Supernova and compatible third-party backups: folder window look, icon sizes/labels/pack, and more come over when present; unknown fields are ignored; missing apps drop and sparse folders dissolve cleanly
- Blank or unreadable settings with automatic snapshots restore the newest readable backup instead of wiping the home screen
- An unfinished first run no longer replants the default layout over a home screen already in use
- Rolling automatic snapshots; reset to defaults; re-run quick start; restart launcher
- Stopping the launcher mid-page-drag cancels cleanly instead of leaving a stuck drag

### Accessibility & polish

- TalkBack: icon name first (folders say “folder”), badge counts, drawer/folder/page announcements, long-press menu takes focus
- Move item / Edit / App info / Remove (and drawer Uninstall when that menu row is on) as accessibility actions; Move opens a spoken placement layer
- Long-press badge notifications: swipe through the queue (lines refill from unread), not only the two on screen
- Undo bars take over in place when another removal happens (no flash with animations off); automatic scene applies use the same bar
- Settings root is shorter: deeper setup lives under **Advanced** (automation, gestures, apps, labs, permissions, backup), and motion controls live together on the Motion page

### Labs & languages

- **Low-spec** (kills animations, wallpaper zoom, dock glass shader) and **low-RAM** (tighter icon / widget host caps)
- Widget memory saver under background pressure; icon cache size; clear / export icons
- Live launcher resource readout (PSS, heap, CPU)
- Big grid; show component names; Vitals CPU graph and refresh rate
- **Nine locales** (en, de, es, fr, it, pl, pt-BR, ru, zh-CN) with an in-app picker and Android 13+ per-app language support

### Privacy-facing extras

- Permissions page for every optional grant, with plain explanations
- Android 15+ **Private space** as a gesture target / folder card (uses the folder look)
- Wallpaper crop from files; pin shortcuts / widgets; apply icon pack intents
- Folder and search glass / One UI Samsung blur where Android’s window blur is off — same controls, phone-appropriate path

---

### Try these

A few combinations that feel greater than their parts — steal freely:

- **Pop-up widget + KWGT** — bind a KWGT (or any widget) to an app icon’s swipe. The icon stays clean; a swipe peeks the widget, resizable, with change/remove. Chef’s kiss.
- **Drag widgets into a stack** — drop one widget onto another (source must be a single widget). One cell, swipe between them; Manage stack for reorder / front.
- **Guided setup first** — Settings → Automation → Guided setup builds a scene, dock context or `!shortcut` in a few taps, then lets you preview, run or fine-tune it.
- **Car mode with grouped logic** — create a reusable “Car audio” group `(Bluetooth = Car OR Bluetooth = Android Auto)`, then in a Car scene use `Match all`: that group AND `(Weekend OR time window)` AND `NOT(wireless charging)`. Prefer typing it? Use Edit as text: `group "Car audio" AND (time any all-day OR time weekend all-day) AND NOT charging wireless`.
- **Parameterized shortcut** — build `!go` with `Apply scene: {1}` and `Navigate to page: {2}`, then type `!go Work 2` in search and press Enter; the editor shows the needed argument count and prompts for values on Run now.
- **Clone to experiment** — duplicate a scene, context, macro, theme or condition group, tweak the copy, and keep the original untouched (context copies start off so they do not compete).
- **Contexts + dock + auto-surface stacks** — one “Headphones” context; the dock can turn to a page and a music stack can surface the player you use (or the member linked to that context).
- **Charging / calendar Scenes** — “Evening” when plugged in after 21:00; “Meeting” when the calendar keyword matches. Add priority, expiry/minimum hold and activation macros as needed.
- **Multi-step morning shortcut** — `!morning` applies a scene, waits a couple of seconds, opens a folder or page, then launches your first app — with step conditions and reordering in the macro editor.
- **Condition delays that stop flicker** — give Bluetooth 5 s entry / 15 s exit (or your own values) so a brief disconnect does not swap the dock or scene immediately.
- **Hourly usage context** — use “at least N launcher launches this hour” for a work or evening dock page without granting Android Usage Access.
- **Manual apply + Resume automatic** — apply a scene manually for the day; when you want automatic scenes back, tap Resume automatic in the Scenes banner or Settings → Automation.
- **Diagnostics without guesswork** — open “What is automation doing?” to see what matched, what didn’t win, why a scene is active and when the next check runs; export local history if you want to inspect it.
- **Scenes + macros** — `!work` applies your Work scene; `!photos` opens a Camera folder. Build them in Settings → Automation and they ride in the backup.
- **Scene Test before Apply** — try a layout for two minutes; Revert from the shade if it is wrong.
- **Bang-only page + `!p` / `!w`** — park widgets on a swipe-hidden page; jump with `!p 4` or find a widget with `!w clock`.
- **Fuzzy match + one-handed typing** — short skeletons (`gmn`, `sptf`) when you want them; leave the toggle off for a strict drawer.
- **Folder swipe + nested folders** — tap opens the nest; swipe launches First / Second / Last without opening anything.
- **Swipe-to-open folder + First member** — tap launches the daily driver; swipe opens the rest of the pack.
- **Custom page transition packs + Scenes** — author a transition once, pin it into a scene, schedule the scene for evenings.
- **Unlock motion + Cheap blur** — a soft cold-open after the keyguard, without paying for live blur on every frame.
- **Liquid glass dock + per-surface styles** — real dock optics next to a folder/popup look you actually designed, not a single global theme wash.
- **Folder glass + distinct subfolder look** — frosted parent window; nested card with its own border so depth still reads.
- **Reachability + left-handed drawer** — grid drops a third for your thumb; drawer scrubber and alphabet sit on the left.
- **Gesture-scrubbed timelines** — drag the drawer or folder open and scrub the custom motion yourself instead of watching it play.
- **Private space gesture + folder look** — one gesture opens the Android 15+ private space in a card that matches your folder chrome.
- **Search bangs + calculator / contacts** — `!calc 12*8` or `!c Alex` without leaving home; macros for the rest.
- **Usage feed card + dock suggestions** — local launch counts on the feed; empty dock slots fill with recent apps (off by default).
- **Saved themes + theme schedule** — OLED Pitch by night, Warm Paper by day, without rebuilding the home layout.
- **Icon glass + themed icons** — frosted panes over monochrome (or auto-generated) layers for a quieter grid.
- **Two-finger rotate → Apply scene** — a deliberate gesture for a big layout change, so a one-finger swipe never fires it by accident.

## Install

Download the latest APK from [Releases](https://github.com/frostyoni/supernova-plusplus/releases).

- Package: `com.frostyoni.supernovaplusplus`
- Current release: **v1.1.18**
- Installs alongside upstream Supernova and older Supernova++ test builds
- Coming from the legacy `com.abrah.supernova` package? Follow [docs/MIGRATION.md](docs/MIGRATION.md): export a backup, install the new app, then import it
- Set Supernova++ as your default home app after installing; Android does not switch it automatically

## Your data stays here

Supernova++ has **no internet permission** and does not fetch RSS, run web bangs or contact an AI service. Copy prompt for an AI only puts text on your clipboard; nothing leaves the app unless you paste it into an external service yourself. Web search and provider rows hand a URL to another app; that app may use its own network. Layouts, settings, backups, scenes, wallpapers, grouped condition trees, reusable condition groups, automation rules, parameterized macros, local event history, launcher-originated hourly launch counts and performance samples stay in the app’s private storage on the phone. Automation history and current manual override/runtime timers are not included in backups. Hourly usage counts only apps opened from this launcher; Supernova++ never requests Android Usage Access and does not use location.

Optional permissions are requested only for the features that need them: notification access for badges, media and the media-playing automation condition, contacts for contact search, calendar for events and calendar-keyword automation conditions, nearby devices for Bluetooth/device automation conditions, accessibility / device admin for screen locking (Root lock uses `su` only when you pick that method), and private-space access for Android 15+ profiles. See [PRIVACY.md](PRIVACY.md).

---

## First run

1. Set Supernova++ as the default home app.
2. Import a Supernova++ backup if you have one. Supernova and compatible third-party launcher backups may import layout, but not every setting, widget, shortcut or folder is guaranteed. Keep the original backup.
3. Grant only the optional permissions you want.
4. Arrange the home screen, then create a Scene when it feels right.
5. Open **Settings → Automation → Guided setup** to create an automatic scene, a dock context or a `!shortcut` without editing advanced options first.

## Local bang examples

Open search and type:

- `!a maps` — apps only
- `!fol Work` — folders only
- `!c Alex` — contacts only
- `!s chat` — shortcuts only
- `!card weather` — cards only
- `!calc 12*8` — calculator only
- `!p` — shows all pages inline; keep typing `!p 2` to narrow to page 2, then press Enter or tap (empty Enter opens the Pages overview; out-of-range clamps to the last page)
- `!w clock` / `!widget clock` — matching home widgets appear inline as you type; press Enter or tap the right one (no toast per keystroke)
- `!settings dark mode` — type the query, then Enter or tap the Settings search row; `!settings` alone opens Settings
- `!scenes` — jump to Scenes
- `!morning` / `!go Work 2` — any custom shortcut macro you built in Settings → Automation (with optional arguments)

An explicit bang works even when that provider is disabled in normal search. Unknown bangs are treated as ordinary text. Legacy single-line macros like `!work scene:Work` are migrated into the structured macro editor automatically.

## Project links

- [Feature reference](docs/FEATURES.md)
- [Migrating from the legacy package](docs/MIGRATION.md)
- [Privacy](PRIVACY.md)
- [Building from source](docs/DEVELOPING.md)

## License and credit

AGPL-3.0. See [LICENSE](LICENSE) and [NOTICE](NOTICE). Supernova++ is derived from Supernova by Tanuj (`tanujnotes`); the original copyright and licence remain in place. Fork-specific features are documented here and should not be attributed to upstream.
