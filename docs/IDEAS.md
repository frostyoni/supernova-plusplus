# Ideas not yet implemented

## 2D canvas navigation

A Lightning Launcher-style free canvas: move the viewport in X and Y, not only between vertical pages, with widgets/icons placed on a larger plane.

Why it is attractive: a genuinely different spatial model and a strong wedge against grid launchers.

Why it is dangerous:
- conflicts with system swipe-down notifications and swipe-up app drawer;
- breaks the normal page model, scene snapshots, infinite scroll, wallpaper offsets, drag/drop, folders, and accessibility;
- needs a clear way to recover when the user is “lost” on the canvas.

A safer first form:
- keep pages as the primary unit;
- allow an optional **2D pan inside a page** only in edit mode or with two-finger drag;
- use edge regions to move to the next page;
- never hijack a one-finger vertical system gesture from the home screen;
- add a minimap / “return to origin” control.

Do not implement without an explicit product decision; it is a fork-level navigation model, not a cosmetic effect.

## Page overview for many pages

Shipped in substance (100-page ceiling, pill, Pages sheet, capped visited previews). Further polish only.

## Folder open target

- Per-folder **Open item** setting: First / Second / Last / Custom number.
- Custom input is 1-based; negative means last.
- Applies to both tap-on-swipe-to-open and the folder’s “open” action.
- Out-of-range values fall back to First; deleting members does not leave a broken target.

## Missing apps on import

- Current behavior drops apps that are not installed and dissolves folders left with zero or one member (same as a live edit). `ImportResult.droppedMissingApps` reports the count.
- A future import option could choose “Keep missing apps as placeholders” or keep today’s “Skip missing apps / dissolve sparse folders.”

---

## Novel cuts (verdicts)

Authored motion in the spirit of custom page transitions and rotatable icons. Local-only; opt-in when it would annoy people who “just want their phone.”

### Building now

- **Unlock / cold-open timeline** — *pass*. Optional chip timeline after unlock (home reconstructs: scale/fade/blur/roll over 0..1), same authorship language as page transitions. Off by default.

### Soft maybe

- **Dock content reflection** — toggle + settings; likely heavy for a subtle look. Not a priority.
- **Paper page-turn mesh** — hard under icons/widgets; easy to under-appreciate. Not a priority.
- **Feel-as-QR (zipped)** — air-gap share is cool; camera permission, dense QR limits, and decode reliability make it a poor daily path. Prefer file/share packs if sharing matters.

### Rejected

- Idle gyro parallax (gimmick / unused).
- Empty-cell grammar (empty space is for notifs / drawer).
- Ephemeral pages.
- Reach-weighted home (breaks “where I put it”).
- Stillness labels.
- Usage constellation, dust/frost, haptic page signatures, focus-mode theatre, and the rest of the brainstorm pile that was not listed as pass/maybe.

### Additive (not novel; deferred)

Packaging and extending the existing chip language — Feel packs, drawer open timeline, richer scene-apply CustomTransition timelines — remains useful infrastructure. Scene apply already has a Flip/Cube wipe; full per-scene chip timelines can follow.

### Shipped from this fork’s backlog

- Fuzzy subsequence / consonant-skeleton match (Search toggle, off by default).
- Scene and context **Test** with quiet notification Revert / Keep and timed wipe.
- `!p` / `!page` and `!w` / `!widget` bangs.
- Bang-only (swipe-hidden) pages + Settings → Hidden pages + long-press Add.
- Deterministic scene/context automation engine: priorities, extra activation/deactivation conditions, expiry/minimum hold, timed latches, manual baseline/override, condition delays, hourly launcher usage and best-effort background wakeups.
- Guided setup wizards for scenes, dock contexts and `!command` shortcuts, with preview/edit/run follow-ups.
- Multi-action structured macros with per-step conditions, step reordering, Run now, loop/cooldown bounds and legacy bang migration.
- Automation diagnostics, conflict visualizer, local event history, permission health, Home widgets monitor with fix actions, built-in widget refresh policy, backup compatibility checks and **App health** (feature dependency map + bounded performance history).
- `!settings` value search by name, synonym, category and known values.
- Grouped condition trees with nested AND/OR/NOT and reusable named condition groups (live references, duplicate/detach, cycle/missing handling).
- Parameterized `!shortcuts` with `{1}` placeholders, quoted arguments, inline required-argument hints and Run-now argument prompts; inline command rows for argument-taking bangs (`!p`, `!w`, `!settings`) with no per-keystroke toasts.
- Clone actions everywhere: scenes (duplicate and open copy), contexts (copy starts off), macros (unique token), saved themes and condition groups.

### Parked hard

- Full Lightning 2D canvas.
- T9 dialer-pad fuzzy UI (typing fuzzy covers the one-handed win without a new surface).
- Drag-widget-onto-widget stacking beyond current stacks (single→stack drop exists).
- Anything needing location, usage-stats, network, or camera.
- FolderParts spring-open touch (`FolderPopup.onFolderTouched` / upstream #401):
  the hook is wired but still a no-op; needs the FolderParts motion path, not a
  stub fill-in.
- Bidirectional Tasker (variables / events out, icon colour from Tasker): inbound
  action shortcuts only today; needs an opt-in local event bus and a privacy pass.
- Optional macro volume action: deliberately left out of v1.1.8.2 to keep the
  audio-permission surface minimal; revisit only if a concrete use case needs it.
- Periodic refresh policy for third-party AppWidgets: providers control their own
  schedules; only Supernova's built-in widgets can honestly follow a configurable policy.
