# What Supernova++ adds

A feature map for users and contributors.

Legend: **stable** = used daily, believed solid · **experimental** = usable, rough
edges known · **dropped** = considered and deliberately not done.

Current release: **v1.1.18** (versionCode 54) — shortcut panel widget
controls (visible button and long-press: height slider, widget settings, move
page, remove), on top of v1.1.17's multiple shortcut panel pages with
horizontal page swipes and page dots, per-page apps/widgets, long-press
remove/move, and context page binding; on top of v1.1.16's
shortcut panel fixes (system-bar insets, scrolling, swipe-back feed dismiss,
panel widgets and panel background image/colour/blur), v1.1.15's per-scene
change animations and v1.1.14's feed edge choice and feed upgrades.

---

## Automation, diagnostics and macros

- **Contexts** — *stable*. First-class named contexts sit beside Scenes in Settings: each combines conditions with AND, may bind a dock page (glow + arrow; optional auto-turn off by default) or be linked from a widget stack, and has a sectioned editor with condition delay pills, Test preview, enable/disable and safe delete. List order is priority (first match wins); overlapping setups are flagged by the conflict visualizer without disabling anything. Permissions are requested only for the trigger that needs them and status is shown per rule.
- **Scene arbitration** — *new*. Scenes have an explicit numeric priority, optional extra activation conditions (shared with Contexts: Bluetooth/device by MAC or name, wired, media, charging any/full/cable/wireless/fast/slow/not charging, calendar keyword, time window), deactivation conditions, expiry and minimum hold, and activate/deactivate macros. Scenes and Contexts share one deterministic evaluator and keep independent winners per channel. Timed scenes latch until exit/expiry or a newer scheduled occurrence; ties prefer more conditions, then the most recently fired schedule, then list order. The scene menu is split into Use / When it runs / Look and motion / Manage with current values shown inline.
- **Manual baseline** — *new*. A user-applied scene is a manual override that automatic scenes cannot steal. Releasing it resumes automatic arbitration; if no manual scene exists, a **fresh scoped snapshot** is captured every time the launcher leaves the baseline for an automatic scene and restored when automation ends. The snapshot carries only layout, scene-owned preferences, label font, transition, drawer/folder/unlock motion, animation speed and wallpaper — not macros, contexts, condition groups, saved themes, automation config or other stores — so those edits made while a scene is active survive. It is kept while moving scene→scene, cleared after a successful restore, cleared when a manual scene replaces the baseline, and never used stale: if capturing or saving fails, the scene is not applied and any older snapshot is removed. Before moving scene→scene, edits made during the active scene are carried into the saved baseline. On restore, only keys/layout/items the scene changed return; the merged layout is checked afterwards (occupied cells, out-of-range pages and missing folders are resolved so user-added items stay reachable), and wallpaper returns only when the scene changed it and the user has not changed it since. Wallpaper comparisons use a small downscaled fingerprint rather than re-encoded JPEG bytes; scenes that carry no wallpaper skip the applied fingerprint and restore check, while every baseline still saves the current wallpaper so a later wallpaper scene can return to it. If the applied-scene snapshot is missing or unreadable, the current home layout and settings are kept and the user is told once. Scene application itself is scoped the same way (layout/settings/font plus the scene's explicit transition/motion/theme/wallpaper fields), and scene Test previews use the same scoped snapshot/restore. Applying a scene manually pauses automatic scenes; a warning banner on Scenes and Settings → Automation offers **Resume automatic** in one tap. Automatic Contexts keep dock/widget behaviour.
- **Grouped condition logic** — *new*. Scenes (activation and deactivation) and Contexts can use nested AND/OR/NOT expression trees instead of only flat AND lists. The editor opens in **Basic** for flat rules: see the current match summary, tap a group to switch match all (AND) ↔ match any (OR), tap a condition to edit it, edit its delays or **Exclude with NOT** (and **Stop excluding** to unwrap it), add conditions and add saved groups. Switch to **Advanced** (nested or negated-group trees open there automatically) for the full tree: nested AND/OR groups, wrap in new AND/OR, move up/down, detach saved-group references and indented rows. AND/OR/NOT remain available in both modes; anything the text form can express is buildable through taps, with the same trigger/parameter dialogs and delay pill. Leaf hysteresis keys are based on rule scope + condition content + occurrence order, not node IDs or sibling paths, so text round-trips and reordering keep pending delays; evaluation applies delays at leaves, then AND/OR/NOT with a tri-state certainty so unknown background facts (such as media) cannot turn positive inside NOT. Removing the only child of a root NOT clears to an empty root. Diagnostics and Why panels render the same tree with checkbox marks, pending-delay times and which branch matched. Backups carry optional `activationTree`, `deactivationTree` and Context `conditionTree` fields alongside legacy flat lists, so older rules keep working unchanged.
- **Condition text mode** — *new*. `ConditionText` (in `data/`) defines a small locale-independent parser/formatter for the same `ConditionNode` tree, exposed as **Edit as text / Back to visual editor** in the Advanced `ConditionTreeUi` editor. Grammar: `AND`/`OR`/`NOT` with parentheses and precedence NOT > AND > OR; `ALWAYS`/`NEVER`; leaf tokens `wired`, `bluetooth`/`bt`, `device "Car"`, `device mac "AA:BB" name "Car"`, `media`, `charging cable|wireless|fast|slow|any|full|not`, `uncharged`, `calendar "keyword"`, `time <any|weekdays|weekend|mon-fri|mon,wed> <HH:MM-HH:MM|all-day>`, `usage >= N`; saved groups `group "Name"` (or `group id "id"` for a missing or duplicate-named group); trailing per-leaf delays `[entry=2s exit=500ms]`. Duplicate group names are formatted as `group id "..."` so they round-trip, and parsing reuses existing node IDs at matching positions/kinds. Quotes support backslash escapes; parse errors report message and character position. Clock times format as ASCII 24-hour digits under any locale. The editor includes tappable examples (charging except wireless, car audio with no wireless charging, weekday work time + calendar, delays, saved group), a live **Valid expression** / **Not valid: …** status under the input, and disables Save for invalid text, empty required rules and empty groups; switching modes parses/formats, so text and click edits stay in sync and round-trip losslessly. Type and duration keywords are case-insensitive; canonical formatting uses double quotes and compact weekday ranges.
- **Copy prompt for an AI** — *new*. In the condition text editor, **Copy prompt for an AI** (`ConditionPrompt` in `data/`) copies a ready-to-paste prompt to the clipboard. It describes the full canonical grammar and leaf tokens, lists the exact usable saved-group references (escaping quotes; duplicate names fall back to `group id "..."`), states whether an empty rule is allowed, asks the model to confirm the situation first, and includes the current expression for edits. The app sends nothing and has no network permission; paste the returned expression into the text box, where the live validator accepts or reports errors with character positions before Save is enabled.
- **Reusable condition groups** — *new*. Settings → Automation → **Condition groups** stores named expression trees (for example “Car audio” = Car OR Android Auto, or “Weekend” = Saturday OR Sunday). Scenes and Contexts can insert a saved group with an Add saved group picker; references are live, so editing a group updates every rule that uses it. Duplicate a group or Detach to inline to keep a variant; new/renamed groups are kept unique automatically. Self-references and cycles are refused, saved groups can reference each other up to 8 levels deep, and the evaluator/collector share a 64-level tree safety limit so every allowed group chain evaluates. A deleted/missing group is shown as a warning and evaluates false (including inside NOT) rather than matching unexpectedly. Condition groups travel in the Automation backup (version 2).
- **Condition hysteresis** — *new*. Entry and exit delays are configurable per condition with global defaults for Bluetooth, charging and other (all 0 by default), persisted across process death; time-window boundaries, hourly-usage boundaries, calendar/all-day day rollover and pending turns arm best-effort inexact alarms. The defaults sheet explains wait-before-switching / wait-before-switching-back and fills suggested presets on request. Background wakeups use manifest-exempt time/timezone/Bluetooth broadcasts plus dynamic power-connect/disconnect and date-change receivers while the process is alive, midnight wakes for calendar/all-day rules, and a 15-minute charger fallback only while charger-dependent conditions exist (so plug/unplug is noticed when the process is dead; Doze may defer it). The foreground monitor registers only listeners/ticks used by configured rules and macro conditions (audio callback, battery receiver, media sessions, calendar refresh, minute/5-minute tick as needed); identical facts skip evaluation and state is persisted only when runtime state changed. No foreground service or rapid polling.
- **Hourly usage condition** — *new*. Counts only apps opened from this launcher during the current clock hour (never Android Usage Access, not general device usage), with a configurable threshold and next-hour wakeup; hand-label matching and charge-state conditions combine with it by AND.
- **Guided setup** — *new*. Settings → Automation, Scenes and Contexts offer plain-language wizards: build a scene from the current home screen (or pick an untriggered saved scene) and choose a simple trigger; build a dock context with trigger, page and an explicit choice of automatic switching vs hint arrow; or build a `!command` shortcut from a name and simple actions. Done screens offer Preview scene / Edit scene or Run it now / Edit step-by-step. A companion "How automation works" sheet explains manual baseline, automatic scene arbitration and contexts without the advanced controls. Guided shortcuts reuse the normal macro store and remain editable in the advanced builder.
- **Why is this scene active?** — *new*. Scenes and Settings → Automation show plain-language active/suppressed/inactive reasons, condition ✓/✗/waiting states with pending-until times, suppression causes, expiry and next evaluation. The conflict visualizer lists overlapping scenes/contexts, expanding grouped condition trees and saved groups to the same leaves the evaluator uses. On Home, long-press to open edit mode and tap **Why did this change?** for the current winner, the latest eight events and the full scene/context state in one sheet with a shortcut to Full diagnostics.
- **Undo an automatic scene** — *new*. When arbitration applies or ends an automatic scene, Home shows an Undo bar; an apply undone restores the previous baseline and holds a manual override, while an ended scene can be brought back as a manual hold by restoring the exact pre-restore screen. Resume releases that manual hold but does not recreate the consumed pre-scene baseline, so the scene stays as the home until another scene is chosen; the end card says Undo keeps the scene. Background applies show a timestamped “applied HH:mm” bar on the next unlock; a persistent **Automation paused · Resume** chip on Home makes a manual override visible and releases it in one tap. Undo bars stay up 15 seconds with TalkBack. Settings → Automation / Scenes still offer Resume automatic in one tap. A failed undo reports honestly and leaves the current state in place.
- **Automation simulator** — *new*. Settings → Automation opens a dry-run sheet driven by the same pure `AutomationEngine`: single-snapshot mode chooses day, time, charging state (not charging / charging / full), charger type (fast cable / slow cable / wireless), Bluetooth audio, wired headphones, named audio devices found in rules, media playing, calendar-keyword match and hourly usage; **Timeline** mode chains timed snapshots with hysteresis, dwell times and an optional live-state (including manual override) start; each status row shows per-condition ✓/✗/pending lines and why losers were suppressed. A **Conflict finder** sweeps 7 days × clock hours × relevant signal combinations evenly across the week (capped at 20,000 situations, with never-wins marked not checked and partial results noted) to report scenes that can never win, top-rank ties and situations where no scene wins. History events open a replay sheet showing nearby events and the same clock time in the simulator. Nothing is applied, persisted or logged.
- **One-tap scene starters** — *new*. Settings → Scenes has **Quick starters** for **Car** (Bluetooth audio), **Work** (weekdays 09:00) and **Night** (daily 22:30). Each opens a preview of the trigger, what will be captured from the current home and a short explanation of when it applies/ends; **Create scene** captures the current home with that trigger already set under a unique name. Scenes stay fully editable through the normal scene menu.
- **Event history** — *new*. Local 500-event / 7-day ring buffer (not backed up) records trigger, evaluation, qualification, selection, application, failure and suppression with source and reason; Settings → Automation can view, clear or share it. History is excluded from backup payloads so restores never ship stale runtime state.
- **Multi-action macros** — *new*. Settings → Automation (and the Search settings entry) has a structured builder with token, name, steps and per-step optional condition. Actions: Apply scene, Release manual override, Launch app, Show popup widget, Select widget-stack member, Navigate to page/widget, Open folder, Wait, Run another macro. Steps can be moved up/down; the editor can run the shortcut on Home with a result toast and warns when an app launch is not last. **Parameters:** use `{1}`, `{2}` … placeholders in target strings or pick Use argument {n} for scene/app/widget/folder/macro targets; page and wait dialogs also accept `{n}`, and widget-stack member arguments are 1-based member numbers. Invoke with `!token value` (single/double quotes keep spaces together); parameterized macros show an inline command row with argument count/hint and execute on Enter/tap, while Run now prompts for the required values and keeps the dialog open if they are missing. Parameterized macros are marked unavailable in scene activate/deactivate pickers and excluded from nested-step targets because those paths supply no arguments; an existing nested parameterized target shows a warning. Missing or non-numeric arguments stop the macro and are recorded as failed in history. Existing single-line scene/folder bang macros migrate automatically. Execution is bounded (60 s, 64 steps, 400 ms cooldown and re-entrancy/loop guards) in an application-scoped coroutine; automation-run macros cannot override arbitration with Apply scene.
- **Inline bang commands and parameters** — *new*. Argument-taking built-ins no longer fire while their token is being completed. `!p` shows the Pages overview row plus every page inline; typing `!p 4` narrows to Page 4 and Enter/tap jumps there (out-of-range clamps to the last page with an inline subtitle). `!w` lists matching home widgets live as you type and lands on the selected one with Enter/tap, removing the queued ambiguity toasts that used to lag behind the prefix; `!settings` shows Open Settings or Search Settings-for-“query” rows so the query can be finished before commit. No toast is emitted for intermediate invalid/ambiguous text. Command-row icons follow the active search text colour for light and dark surfaces.
- **Duplicate and clone** — *new*. Scenes duplicate layout bytes, triggers, conditions, priority, macros and style under a unique copy name, then open the copy's menu to tweak it. Contexts duplicate conditions/tree and dock binding with a new UUID under a unique “X copy” name; the copy starts disabled so it does not compete. Macros duplicate steps under a unique derived token (`work` → `work2`) and open the copy's editor. Saved themes and condition groups also duplicate with unique names; group copies can be edited independently.
- **Settings search by value** — *new*. `!settings <query>` understands setting names, synonyms, categories and known values; a unique visible match jumps directly to the row, multiple matches open the results list. Value terms need a setting-name anchor, so a bare `on` does not list every enabled switch.
- **Permission health** — *new*. Settings → Automation derives required permissions from configured scenes and contexts, shows which rules use each permission ("Used by: …"), marks unused permissions optional and keeps unrelated launcher permissions behind Settings → Permissions.
- **Widget refresh policy** — *new*. Built-in Supernova widgets can refresh on visibility, scene changes and battery/system events, configurable as a tappable On/Off sheet; third-party Android AppWidgets stay provider-driven and are never pretended to be controlled.
- **Home widgets monitor** — *new*. Lists current widget bindings, missing providers, unbound placeholders, popups, feed widget cards and the search-bar widget plus recent meaningful widget lifecycle events. Broken rows are tappable for fix actions: show on Home, remove widget from Home, clear popup widget, remove feed card, open app info and open Search settings.
- **App health** — *new*. Groups the feature dependency map (permission / Android version / default-home role required by each feature) with local bounded performance history (PSS/startup samples, recent rows, clear) instead of cluttering the Automation root. Backup compatibility inspection names unknown sections/settings before restoring, and future automation/dock/macro backup versions are rejected rather than partially applied.

---

## Interface and navigation

- **Predictive back** — *new*. With `enableOnBackInvokedCallback` enabled app-wide, the app drawer scrubs its open progress with the back gesture, folder cards collapse back toward their icon, every bottom sheet (automation, pickers, editors, widget picker) translates with the finger and fades its scrim, and Settings sub-pages/search follow the gesture before navigating back; cancelling springs back open, completing closes. API 34+ uses `OnBackAnimationCallback` progress; API 33 gets a plain back callback; older Android keeps the existing Back handling. See `docs/PREDICTIVE-BACK-AUDIT.md` for the surface-by-surface audit and device checklist.
- **Balanced default motion** — *new*. The Motion page (Settings → Home screen → Motion) offers one **Balanced default** that sets launch, drawer, folder and scrolling to a coherent smooth style (adaptive icon launch, slide-up drawer, default folder open, no scroll effect, relaxed speed, scrubbed timelines on) in one tap. Every individual motion choice and all timeline builders (transition, drawer, folder open, unlock, nested folder) stay available on the same page; changing any picker marks the style Custom.
- **Shorter Settings root with Advanced** — *new*. The front page keeps Default launcher, Screens (Home, Dock, Drawer, Folders, Feed), Customize (Style, Icons & labels, Search) and Supernova++ (About, Advanced, Restart, language where offered). **Advanced** gathers Automation (Scenes, Contexts, Automation), Power user (Gestures, Apps, Labs) and System (Permissions, Backup) with grouped links; Back returns to Advanced, and settings search still finds every row and opens its real page directly.

---

## Folders

- **Folder item swipes** — *stable*. A folder icon's own Swipe up / Swipe down
  (Edit → Swipe) can launch the folder's first or second app, by the folder's
  order. The folder is the icon being swiped, so there is no folder picker and no
  ambiguity. The position rides in the action payload (0-based), so an nth item
  is just another payload. A folder with nothing at that position opens instead.
  The action is only offered on folder icons; home gestures and standalone action
  icons cannot select it.

- **Folder swipe actions** — *new*. A placed folder's **Swipe up** and
  **Swipe down** rows offer First, Second, Last or a custom 1-based position in
  the folder's own order. Tap the folder normally to open it; the swipe action
  launches the selected member. The optional **Swipe to open folder** switch is
  separate: it makes a tap launch the first member and a swipe open the folder,
  so turn it off to use both swipe rows for member shortcuts.

- **Nested folder motion** — *stable*. The parent card can zoom out, dim, tilt and
  blur while a subfolder is open. Tilt anchors bottom-left for right-handed layouts and bottom-right for
  left-handed ones, snapping to the nearest bottom corner near a screen edge. Flat / Soft / Balanced /
  Dramatic looks set all four at once; the sliders stay for a custom mix. A **Folder motion timeline**
  reuses the transition chip model on one PARENT lane (scale/dim/tilt/blur over the stack animation)
  and rides in backups. Controls live under Folders → Nested folder motion. Soft matches the old
  zoom/dim defaults.
- **Folder look** — *stable*. The window group controls the card's shadow
  spread (its elevation, 0–24dp) and colour, plus a border width and colour.
  *Different look inside folders* gives a folder opened inside another its own
  shadow spread/colour and border, so a subfolder stands out from its parent;
  off, it uses the folder look. Defaults keep the old look (shadow on, 8dp,
  no border). The drawer folder and private space take the folder look.

- **Nested folders** — *stable*. A folder inside a folder, on the home
  screen or the dock: dragging a folder onto another nests it (a folder cannot
  be dropped into itself or into a folder it contains). The child opens as its
  own card above the parent, with a small folder mark beside its name; the
  parent stays behind it, a tap outside or Back closes the front card, and Home
  closes the stack (including on screen-off / rotation). A nested folder's last
  member takes its place in the parent (the two-app rule, all the way up);
  removing a folder takes its whole subtree with it; a folder's preview
  recurses, so a folder containing a folder shows a little folder in its icon.

## Search

- **Not a second drawer** — *stable*. The empty search window shows recent
  searches, suggested-shortcut pills and (when Suggested apps is on) a
  **Frequent / Recent / New·Updated** tab strip over two rows of apps. It no
  longer lists the drawer's folders and every app: search should not replicate
  the app drawer, which is one swipe away. Hidden apps stay out of the rows and
  are still found when typing (where *Search hidden apps* allows).
- **Fuzzy match** — *new*. Settings → Search → **Fuzzy match** (off by default).
  Adds a lower `AppMatcher` tier: query letters in order with gaps (`sptf` →
  Spotify) and a consonant skeleton (`gmn` → Gemini, `snpsd` → Snapseed). Used
  by search apps and the drawer filter. Existing typo / prefix gating still
  prefers denser matches (e.g. `calc` keeps Calculator over Calendar). A T9
  dialer-pad UI is not included.
- **Keyboard stays up** — *stable*. Dragging search results (window or drawer
  search) scrolls the list instead of dismissing the IME, so rows under the
  keyboard stay reachable while typing.
- **Window style, tightened** — *stable*. No status-bar inset twice (the floating
  card already sits below the status bar); the card is sized by its list and
  stops above the keyboard instead of being a screen-tall box. The immersive
  style keeps upstream's navigation-button strip. The date chip's end padding
  matches the magnifier's start inset optically.

## Pages

- **Up to 100 pages** — *new*. The desktop supports 100 pages. The indicator
  stays tappable dots up to 10 pages; past that it becomes a compact
  `current / total` pill (counts **swipe-visible** pages only).
- **Pages sheet** — *new*. Tap the pill, or use the Desktop previews action,
  for a scrollable sheet with a number strip and two-column page tiles. Tiles
  open a page; their menu sets the home page, moves it left/right, hides or
  shows it in swipe, or removes it. An Add page tile sits at the end (long-press
  adds a swipe-hidden page) and is disabled at the limit.
- **Bang-only (swipe-hidden) pages** — *new*. Per-page `swipeHidden` flag on the
  layout: swipe, infinite scroll and the indicator skip them; `!p N`, the Pages
  sheet and Settings → Home → **Hidden pages** can still open them. Home may
  land on a hidden page only when it is the configured default (settings warn
  if you set that). Edit-mode long-press on **+** adds a page already hidden.
  Remaps survive add / remove / move / empty-page cleanup and ride in backups.
- **Previews are bounded** — *new*. A tile draws a small preview only for a page
  the pager has actually visited; the rest are numbered placeholders. The
  cache holds 12 small bitmaps, so opening the sheet never keeps 100 page views
  or full-size previews alive. Hidden pages are marked in the sheet.

## Page transitions

- **Four more effects** — *stable*. Fade, Push, Parallax, Swing, on top of
  upstream's sixteen. Push shrinks and dims its outgoing page; Parallax keeps it
  whole and grows it while both planes trail the finger.
- **Custom transitions** — *stable*. A versioned JSON spec of chips on an
  incoming and an outgoing lane: each chip moves a channel (move, scale, fade,
  roll, pitch, yaw) between two points of the swipe, with an easing; chips overlap
  and stack (`add`). The lanes are **roles**, not sides: the arriving page reads
  the incoming lane whichever way the finger goes, X is mirrored by the page's own
  side, and the departing page always fades out by the neighbour slot. The
  row pastes, saves and shares a spec.
- **Transition builder** — *stable*. Cards-based screen with a live
  mini-home preview, a **zoomable, side-scrolling** two-lane timeline (pinch or − /
  +, Fit), a playhead fed by the preview, draggable/resizable chips with edge
  grips, **cross-lane chip drag**, lane washes, ruler ticks and a selected-chip
  inspector (channel, from, value, at, to, easing, additive). Add / duplicate /
  delete. Seven presets (Nod, Crossfade, Drift, Pop, Lift, Spin, Curtain), each
  tested to be identity at rest and gone by the neighbour slot. Save / Import
  JSON / Share / **transition packs** / Reset. Undo/redo are available; the
  preview uses coloured tiles when fewer than six launcher icons load. Entry
  lives under Desktop beside Scroll effect.
- **Unlock motion** — *experimental*. Optional cold-open after unlock: one HOME
  lane of chips (scale / fade / move / roll / pitch / yaw / blur / Z) over 0..1
  with identity at settled home. Soft / Rise / Flat / Pop / Blur / Drift / Settle /
  Lift looks, Add / Duplicate / Delete chips, Edit JSON, and an AI copy-prompt —
  same authorship language as page transitions. Parks at the first frame while
  locked so unlock does not flash full home. **Unlock blur** Cheap (skip live
  RenderEffect) or Good. Off by default; rides in backups. Desktop → Animations.
- **Screen orientation** — *stable*. Default / Auto-rotate follow the system
  rotate lock (never write Settings.System). Force portrait / landscape still
  pin the home activity. Desktop → Animations.

## Look

- **Menu motion and icons** — *new*. Long-press and action menus grow from the
  touch point, retract toward the nearest corner, and give every row an icon:
  outlined launcher glyphs at menu-text tint, app/store art in full colour.
  The shortcut/app menu calls and choice menus share the same motion; folder
  windows and the Pages sheet keep their existing behaviour. A popup border
  colour is available in Style → Popup menu → Border.

- **Icon rotation and light direction** — *stable*. Global and per-icon rotation, kept full-size by default with an optional **Allow icon resize** fit, and five shadow light directions. Applies to apps, shortcuts and placed folders; each Edit preserves its own value.
- **Action picker** — *stable*. Launch any app activity, Apply a scene, Open Scenes, and reorder optional popup rows from Settings → Popup menu rows.
- **App states** — optional suspended/system-app visibility, muted suspended entries and guarded launching.
- **Scenes** — time/day schedules can combine with extra activation/deactivation conditions, expiry, minimum duration, numeric priority and activate/deactivate macros (see Automation above). Legacy charging, battery-full/not-charging and calendar keyword conditions remain supported and are shown alongside the newer condition list. All selected activation conditions must match. **Apply** covers home with a snapshot, swaps underneath, then plays the scene's chosen change animation (follow page effect, fade in/out, 3D flip horizontal, 3D flip vertical, zoom fade, cube, accordion or a custom transition built from the timeline, JSON or AI prompt) so the new layout does not flash or pop. Scene layouts restore layout, scene preferences and label font plus only the scene's explicit style/motion/transition/theme/wallpaper fields; macros, contexts, condition groups, saved themes and unrelated stores are never overwritten by a scene. **Test** takes the same scoped snapshot, applies the same animation, and posts a quiet ongoing notification (**Revert** / **Keep**) for two minutes; Revert and the timer restore only that scoped scene state with the same animation. Contexts have the same Test entry: force the rule, turn the dock if bound, then Revert restores the previous dock page.
- **Languages** — nine locale resources, an in-app picker on every Android
  version, and Android 13+ per-app language via the generated locale config.
- **Local bangs** — `!a`, `!fol`, `!c`, `!s`, `!card`, `!calc`, `!p` / `!page`,
  `!w` / `!widget`, plus `!settings` and `!scenes`. `!p N` jumps to a 1-based
  page (clamps; empty opens the Pages sheet). `!w name` lands on a single home
  widget match (ambiguous or missing toasts; no guess). User bang macros
  (`!work scene:…`) ride in the backup payload with the rest of settings.


- **Liquid glass dock** — *stable*. The dock can use real optics instead of a stack
  of gradients: a rounded slab's signed-distance field gives the edge and a bevel
  normal; that normal refracts the backdrop, splits it slightly by wavelength at
  the rim, catches a Blinn-Phong highlight and brightens at grazing angles
  (Fresnel); colour comes from absorption through the slab. One AGSL pass, with a
  Canvas fallback below Android 13 or if a driver rejects the program. On
  Android 13+ the wallpaper bitmap is not readable, so the backdrop is a soft
  field of the wallpaper's reported colours; where it is readable, the blurred
  wallpaper. Applies to the dock only. Its optics are settings, under
  Dock → Glass: tone (Auto/Clear/Frosted/Smoked), backdrop (Automatic/Wallpaper
  colours/None), refraction, blur, tint depth, highlight, rim light, colour
  split and light angle. The dock and its preview resolve the same look, so they
  cannot drift apart.
- **Custom label font** — *stable*. Pick a `.ttf`/`.otf`; it is validated before it
  is stored, then used by every label surface. The bytes ride in backups (4 MB
  cap) and a Remove row restores a system family.

## Widgets

- **Widget stacks** — *stable*. A workspace cell can hold up to **12**
  widgets. Swipe to switch (direction-aware slide, dots with a counter past seven,
  a light haptic, reduced-motion and animation-speed aware, rapid-swipe safe,
  accessible next/previous actions), long-press to add another, and a **Manage
  stack** sheet listing every member in order (drag handle or arrows to reorder,
  **Pop out** onto a free home cell, remove with the widget id released, add,
  front marked). Long-press the stack for Pop out / Manage / Unstack. Dropping a
  single widget stacks when footprints overlap by about half the smaller area
  (full coverage not required). Uninstalling one stacked provider keeps the other
  members. Stack swipes always win; a widget's own horizontal scrolling is not
  available inside a stack. Stored as the primary widget plus `widgetStack`
  members; restore remaps stack and popup widget ids; orphan sweep, page
  signature and backups all know about them. The front is kept on its own widget
  across reorder/remove, unbound restores and missing providers; duplicate widget
  ids are rejected; app info/settings and export label target the visible member;
  adding stops at the total 12-member bound; cached host views and stack
  containers are reused; only the active member and its neighbours are inflated;
  hidden members and off-neighbour pages pause RemoteViews updates, latest updates
  are coalesced, and memory pressure trims inactive hosts.
- **Per-widget appearance**: long-press a widget or widget stack → **Style & padding**
  to override corner radius, border width/color, shadow, shadow color, and
  padding for that cell alone; **Reset** returns it to the global settings.
  Colors open the normal color picker, not a hex field.
- **Device status** — *stable*. A native Vitals widget in the Supernova
  picker group: battery ring with charge time, temperature sparkline, memory and
  storage, and an optional CPU sparkline (Labs → CPU graph). Defaults to
  **4×2** with a 4×2 minimum; wider placements use the expanded layout. Theme
  accent with normal/warm/critical colouring, fade-down graph fills, persisted
  **per-widget** history, configurable refresh, and per-widget style/padding.
  Tap the ring for battery, the bars for device care; long-press for the
  launcher menu. CPU uses the readable cpufreq counters where `/proc/stat` is
  blocked.
- **Home Uninstall row** — *stable, off by default*. An app's home/folder menu
  can carry **Uninstall** from Settings → Popups → Popup menu rows; it follows
  the Home popup row set instead of being forced on.
- **Pop-up widget** — *stable*. A home icon can carry a widget it peeks at on a
  swipe: a card opens at the icon — above it, below when there is no room above,
  beside it in landscape — holding the widget itself, so its taps and scrolling
  work. Bind it in **Edit → Popup widget**, or pick **Popup widget** in the
  icon's swipe picker with nothing bound, which asks for the widget and then
  binds that swipe. One host view per widget, so a second peek does not reload
  it; rebound from backups and released with the icon. A little tab at the
  card's edge points at the icon and carries the card's controls - tap or
  long-press it: **Resize** (a corner grip; the card may shrink below the
  provider's grid minimum to a readable floor, and the size is remembered per
  icon), **Reset size**, **Change widget**, **Remove popup widget**. The tab is
  outside the widget, so a widget that treats long-press or sliding as its own
  never loses it. A peek from an app inside a folder leaves the folder open -
  it is an overlay, not a launch - so dismissing the card returns you to the
  folder. Tap outside the card or press Back to put it away. An app, a
  shortcut, a folder, or an app inside a folder; a dock icon has no swipes, so
  it has none. The card is placed against the display in the activity's own
  window, so a folder member's card opens at its icon even in a dock folder,
  where the folder's window sits near the bottom of the screen.

- **Dock suggestions** — *stable*. Off by default (Dock → Suggestions): the main
  page's empty slots fill with apps used recently, excluding the dock's own
  items, hidden apps and private space. A suggestion is an ordinary dock cell;
  tap opens, long-press arms the drawer's drag to keep it.

## Daily use

- **Feed and shortcut panel** — *stable*. The feed parks on either edge and swipes back toward its edge to dismiss. With the panel on, an edge swipe inward while the feed is open collapses back to the shortcut panel; with the panel off it is ignored. The panel supports 1–5 dock-like pages: horizontal swipes on the panel switch pages (or tap the dots), each page carries its own apps and widgets, the add button and app checklist work on the current page, and long-pressing an app shortcut offers Remove or Move to page. Contexts can bind a shortcut panel page like a dock page; panel pages, assignments and widgets travel in scenes and backups. Panel widgets are stored as widget cards flagged for the panel, so backup/restore, Android widget remap, the orphan sweep and the widget lifecycle monitor treat them like other widgets; the rail widens when it holds widgets and the app icons flow into a grid. Each panel widget has a visible controls button and long-press opens the same control dialog: a height slider (60–800 dp), widget settings when the provider reconfigures, a per-page move chooser, and Remove. System-bar insets keep icons and widgets clear of the status/navigation bars. Panel background can be a gallery image (compressed base64 JPEG), a tint colour with opacity, or blurred where RenderEffect is supported, configured together under Feed settings only while the panel is on.
- **Usage feed card** — *stable*. Top apps by launch counts the launcher already
  keeps locally, with proportional bars; tap to launch. No permission, no polling,
  nothing running while the feed is hidden.
- **Notification glance card** — *stable*. The newest **badged** notifications,
  read-only, newest first; a tap sends the notification's own content intent.
  Uses only the notification access already granted for badges, nothing is read
  while the card is off screen, and without access the card says so instead of
  looking empty. Off by default (Feed settings → Notifications).
- **Reachability** — *stable*. A bindable action (Gestures → any gesture →
  Reachability): the home's grid comes down a third with a dimmed band above it;
  tap the band, repeat the action, or leave the launcher to put it back. Ignored
  over the drawer, search, feed and edit mode.
- **Alphabet index** — *stable*. Drawer → Alphabet index: the column now reserves
  its own edge instead of drawing over the last icon column, fits the list's
  vertical padding, and shows the selected letter in the normal large bubble
  while scrubbing.
- **Drawer that starts lower** — *stable*. Drawer → *Start the list lower*: 28% of
  the sheet's height above the list, so the grid and its scroller sit in the
  thumb's half.
- **Launcher resources** — *stable*. Labs → Launcher resources: live PSS, Java and
  native heap, heap used/max, and the launcher process CPU.
- **Low-spec mode** — *stable*. Labs → Low-spec: the launcher's animations stop,
  wallpaper zoom stops, and the dock glass falls back to the painted pane (no
  shader, no wallpaper sampling).
- **Left-handed drawer** — *stable*. Drawer → Left-handed: the fast scroller and
  its letter bubble move to the left, with the scroller's geometry mirrored.

## Feel

- **Swipe-launch nudge** — *stable*. A swipe-launched item (folder first/second,
  swipe-bound intent) rises a little in the swipe's direction, grows, fades, and
  the app scales up out of it, instead of the icon flying to the screen centre.
- **Badges settle** — *stable*. A badge arriving or clearing gives its item a short
  spring instead of a silent redraw (home and dock).
- **Press feedback** — *stable*. Icons settle under a finger and spring back, via a
  state list animator (home, dock, folder members).
- **Wiggle eases in** — *stable*. Edit mode's rock ramps up over the first frames
  instead of starting at full swing.
- **Top hit rises** — *stable*. A new search top hit rises 6 dp with a fade, once
  per answer - a slower provider re-submitting the same hit does not re-animate.
- **Stack tick** — *stable*. One light haptic per stack switch.

## Upstream polish (ported from Supernova `dev`)

Shipped in v1.1.8.0 versionCode 39. Verified by unit tests and code review;
several paths need TalkBack, root, or Tasker to exercise on device.

- **Undo bar takeover** — *stable*. A second removal reuses the visible Undo bar
  (fresh text and timer) instead of flashing a replacement when animations are
  off. Popup-widget host ids still release when Undo is not pressed.
- **Dock page clip** — *stable*. While a dock page turns or a drag runs, slots
  clip to the dock background shape; at rest nothing is clipped so badges and
  labels can overhang.
- **Badge notification refill** — *stable*. Long-press popup still shows two
  lines; swiping one away pulls the next unread notification for that app.
- **Home button actions** — *stable*. Home re-press can open Recents, Quick
  settings or Lock (same accessibility prompts as gestures where needed).
- **Root lock** — *stable*. Lock method Root asks `su` once when picked; the
  action sends the power key off the main thread with a timeout. No
  accessibility service. Needs a working root manager to try on device.
- **External action shortcuts** — *stable*. `CREATE_SHORTCUT` “Supernova++
  action” for KWGT/Tasker/other launchers. `decodeExternal` only runs offered
  actions (Jump to page needs a numeric page).
- **Folder-window / icon-look import** — *stable*. Third-party backups can bring
  folder window colour/opacity/radius/fullscreen/name/scroll/shadow and icon
  sizes/labels/pack; glass folder prefs on this fork stay untouched by the
  import mapping.
- **First-run / blank store** — *stable*. Reopening an unfinished first run does
  not replant the default layout; a blank store with automatic backups restores
  the newest readable one.
- **TalkBack pack** — *stable*. Name-first descriptions with badge counts; menu
  focus on open; drawer/folder/page announcements; Edit / App info / Remove /
  Move item on home and dock; drawer Uninstall when that popup row is on; Move
  opens a spoken placement layer (`PlacementSpots` + `FolderNesting.canNest`).
  Nested-folder spring-open touch feedback (`FolderPopup.onFolderTouched`) is
  still a no-op stub — FolderParts #401 was not ported.

## Correctness and hardening

- **Backups are a known state** — *stable*. The custom transition and the
  custom font ride in the payload (blank means none and clears; absent means the
  backup predates the field and leaves the current one alone; the user's saved
  transition presets ride in the payload the same way). Export and
  serialization move off the main thread; automatic snapshots are written aside
  and renamed when whole; the pre-import snapshot is taken under the lock.
- **Page drag ends with the launcher** — *stable*. Stopping cancels the page drag
  (it owns the pager's alpha) and a deferred page move checks it still lives.
- **Accessibility** — *stable*. Recycled search rows drop the previous result's
  content description. TalkBack pack above covers icons, menus and Move item.
- **Glass cannot crash the launcher** — *stable*. A shader rejected at creation or
  draw falls back to the Canvas reading.

---

## Dropped on purpose

- **Swipe-indicator fade** — the indicator is the icon's foreground drawable, so a
  fade would replay on every page bind; it would draw attention rather than remove
  a jump.

## Known limits

- Widget stacks: drag a *single* widget onto another to stack when footprints
  overlap enough (`moveWidgetIntoStack`); a source that is already a stack is
  refused (toast). A member that scrolls horizontally cannot scroll inside the
  stack — the stack swipe wins. Desktop **subgrid** (grid dialog) enables half-cell
  widget placement/resize; it is off by default.
- Liquid glass: an approximation on Android 13+ (no wallpaper pixels), dock only.
- Reachability moves the workspace pager only; the page indicator stays.
- Folder badges are upstream (Badges → Folder badges), not a fork addition.
- Wallpaper-adaptive theming is upstream (`PaletteSource.WALLPAPER`), not a fork
  addition.
- Charging **fast/slow** contexts need the battery wattage extras; many phones
  never report them — use cable/wireless instead (settings warn when plugged
  without watts).
- Root lock and external action shortcuts need root / Tasker (or similar) to
  verify on hardware; unit tests cover encoding and the `su` shell helper.
- Tasker / KWGT can **run** Supernova++ actions (inbound shortcuts only). The
  launcher does not expose variables or fire events back to Tasker (no icon-tint
  bridge). Parked until an opt-in local event bus is designed.
- Scene apply plays the scene's chosen change animation (built-ins or a
  per-scene CustomTransition timeline) over a snapshot so the layout does not
  flash. Custom timelines use the page-transition lane semantics and match the
  builder's preview.
- Scene / context **Test** needs notification permission for the shade Revert /
  Keep actions; the two-minute timer still fires without it. Only one trial at a
  time.
- Swipe-hidden pages are omitted from the pager strip (infinite wrap and flings
  stay on visible neighbours). A hidden page opened via `!p` / Pages is pinned
  into the strip until you swipe away.
- Fuzzy match is opt-in; a T9 dialer-pad UI is deferred.
- Automation is local and best-effort, with no permanent foreground service and no rapid polling. Android wakes the launcher for exempt time/timezone/Bluetooth broadcasts, dynamic power/date events while its process is alive, scheduled deadline alarms, midnight calendar/all-day rules and a 15-minute charger fallback while charger-dependent rules exist; Doze may defer these. Media sessions are checked while the launcher is running or when you return. If the app is force-stopped, conditions catch up on the next open.
- Applying a scene manually pauses automatic scene switching until you choose **Resume automatic**; contexts continue their own dock/widget behaviour. Manual scene apply and manual shortcut testing are intentionally different: testing a shortcut runs its real actions.
- Macro execution is bounded (60 s total, 64 steps, wait clamp, re-entrancy/cooldown guards). An automation-run macro cannot apply a scene behind the arbiter; a user-typed macro with Apply scene sets the manual baseline like a manual apply. There is no macro volume action in this release.
- Backup carries persistent automation configuration (scenes, grouped condition trees, reusable condition groups, priorities, contexts, hysteresis defaults, parameterized macros, widget refresh policies) but excludes event history, current manual override, pending delays/timers, automatic-scene baseline snapshots and runtime evaluation state. Automation backup is version 2 (condition groups), contextual dock backup is version 2 (condition trees) and macro backup is version 2 (argument fields); pre-1.1.9 builds reject those newer sections, and this build accepts versions 1–2 while rejecting future versions. Scene activation/deactivation trees travel inside the scenes preference, which older builds ignore in favour of the legacy flat lists — restoring scene trees needs v1.1.9+. Android Auto Backup/device transfer use an explicit whitelist: main DataStore layout/settings, scene layouts/wallpapers, custom font and configuration SharedPreferences (contexts, macros, condition groups, automation_config, themes, transitions, motion); history, performance samples, crash log, automatic backups, baseline/trial snapshots, local usage/vitals/UI state and automation runtime state are excluded. After restore, automatic scenes may evaluate and apply anew.
- Third-party widget refresh schedules are controlled by their providers; only Supernova's built-in widget policy is configurable. Missing/unbound widget fix actions cover Home widgets, popups, feed widget cards and the search-bar widget; widgets inside folders are still managed from their folder on Home.
- Widget lifecycle history and automation context wiring are best-effort: a provider that disappears or changes its package is reported in Home widgets, but Android may retain stale host views until the launcher refreshes or restarts.

