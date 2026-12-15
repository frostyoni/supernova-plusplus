# Supernova++

A local-first Android launcher built on [Supernova](https://github.com/tanujnotes/Supernova) — scenes, authored motion, nested folders, widget stacks, a contextual dock, liquid glass, and a full settings surface you can actually finish reading.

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

- First-class **Contexts** (like Scenes): each gets a name; conditions (charging, headphones, …) sit under it in the list
- Conditions: wired headphones, Bluetooth audio, a specific paired device, media playing, charging (cable / wireless / fast / slow), calendar keyword, time window — combine with AND
- **Dock** can turn to a page when a context is active (glow + arrow; optional auto-turn, off by default)
- **Widget stacks** can auto-surface a member linked to a context
- List order is priority (first match wins); overlapping setups show a warning you can open — nothing is auto-disabled
- Permissions explained in settings; user override always kept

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
- User **bang macros** (e.g. `!work scene:Work`) with backup support

### Feed

- Optional swipe-left feed with edge swipe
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

- **Scenes** save pages, folders, widgets, wallpaper, settings, motion timelines and theme; apply manually or on schedule
- Schedule by weekday / time; optional conditions (charging / full battery / not charging / calendar keyword)
- Pin a custom page transition and/or a saved theme into a scene
- **Apply** for keeps; **Test** for a two-minute preview with a quiet notification (**Revert** / **Keep**) and the same wipe as Apply — works for scenes and for context dock previews
- Update from current, duplicate, rename, delete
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

- Export / import / share full backups (layout, prefs, scenes, themes, custom font, page transitions, drawer / folder / unlock motion timelines, bang macros, contextual dock)
- Upstream Supernova and compatible third-party backups: folder window look, icon sizes/labels/pack, and more come over when present; unknown fields are ignored; missing apps drop and sparse folders dissolve cleanly
- Blank or unreadable settings with automatic snapshots restore the newest readable backup instead of wiping the home screen
- An unfinished first run no longer replants the default layout over a home screen already in use
- Rolling automatic snapshots; reset to defaults; re-run quick start; restart launcher
- Stopping the launcher mid-page-drag cancels cleanly instead of leaving a stuck drag

### Accessibility & polish

- TalkBack: icon name first (folders say “folder”), badge counts, drawer/folder/page announcements, long-press menu takes focus
- Move item / Edit / App info / Remove (and drawer Uninstall when that menu row is on) as accessibility actions; Move opens a spoken placement layer
- Long-press badge notifications: swipe through the queue (lines refill from unread), not only the two on screen
- Undo bars take over in place when another removal happens (no flash with animations off)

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
- **Contexts + dock + auto-surface stacks** — one “Headphones” context; the dock can turn to a page and a music stack can surface the player you use (or the member linked to that context).
- **Media-playing context + Feed media card** — dock tools when something is playing; the feed shows the session.
- **Charging / calendar Scenes** — “Evening” when plugged in after 21:00; “Meeting” when the calendar keyword matches. Theme + transition pin optional.
- **Scenes + bang macros** — `!work` applies your Work scene; `!photos` opens a Camera folder. Typed, local, in the backup.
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
- Current release: **v1.1.8.1**
- Installs alongside upstream Supernova and older Supernova++ test builds
- Coming from the legacy `com.abrah.supernova` package? Follow [docs/MIGRATION.md](docs/MIGRATION.md): export a backup, install the new app, then import it
- Set Supernova++ as your default home app after installing; Android does not switch it automatically

## Your data stays here

Supernova++ has **no internet permission** and does not fetch RSS, run web bangs or contact an AI service. Web search and provider rows hand a URL to another app; that app may use its own network. Layouts, settings, backups, scenes and wallpapers stay in the app’s private storage on the phone.

Optional permissions are requested only for the features that need them: notification access for badges and media, contacts for contact search, calendar for events, nearby devices for Bluetooth context, accessibility / device admin for screen locking (Root lock uses `su` only when you pick that method), and private-space access for Android 15+ profiles. See [PRIVACY.md](PRIVACY.md).

---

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
- `!p 2` / `!page 2` — go to page 2 (clamps to the last page; empty `!p` opens the Pages sheet)
- `!w clock` / `!widget clock` — land on a single matching home widget (ambiguous names toast instead of guessing)
- `!settings` / `!scenes` — jump to those surfaces

An explicit bang works even when that provider is disabled in normal search. Unknown bangs are treated as ordinary text.

## Project links

- [Feature reference](docs/FEATURES.md)
- [Migrating from the legacy package](docs/MIGRATION.md)
- [Privacy](PRIVACY.md)
- [Building from source](docs/DEVELOPING.md)

## License and credit

AGPL-3.0. See [LICENSE](LICENSE) and [NOTICE](NOTICE). Supernova++ is derived from Supernova by Tanuj (`tanujnotes`); the original copyright and licence remain in place. Fork-specific features are documented here and should not be attributed to upstream.
