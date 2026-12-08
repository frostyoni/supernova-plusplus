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

## Signature / novel (local-only)

Hard-to-copy ideas in the spirit of custom page transitions. No new dangerous permissions; page model stays primary. Ranked cut line for product: Feel packs → drawer timeline → scene choreography first.

### Motion authorship

- **Feel packs** — One shareable JSON bundling page transition, folder-motion timeline, glass optics, drawer curve into a named “feel.”
- **Drawer open/close chip timeline** — Two-lane (sheet / home) builder over drawer progress; same chip language as page transitions.
- **Scene apply choreography** — Chip timeline when a scene applies (wallpaper dissolve, tint settle, icon settle), interrupt-safe.
- **Per-page transition override** — Soft on page 0, sharp on work; scenes can pin per-page feels.
- **Gesture → motion binding** — A gesture’s reveal uses a named Feel, not only its action.
- **Folder as portal** — Opening a folder morphs the page behind with a chip timeline, not only the parent card.
- **Launch / return motion builder** — Chip timeline for swipe-launch nudge and return-to-home settle (graceful when the system owns the window anim).
- **Popup-peek reveal timeline** — Author how a bound popup widget arrives from the icon pivot.
- **Stack-switch motion timeline** — Chip lanes for front/back stack members (keep front±1 inflate).
- **Menu / sheet motion packs** — Author long-press menus and Pages sheet grow/retract; few presets first.
- **Page parallax layers** — Icons/widgets on 2–3 depth planes driven by swipe-progress chips (not free canvas).
- **Edge peek of neighbor** — Authored sliver of the next page; still `offscreenPageLimit = 1`.

### State / ritual

- **Focus modes** — One token (`!deep`) applies scene + feel + badge hide + page jump.
- **Bang rituals / bang packs** — Multi-step local macros and shareable macro sets as text.
- **Typed layout ops** — `!hide badges`, `!page 3`, `!stack next` as first-class local verbs.
- **Recent ritual recall** — Last N bang/scene/feel applies, re-run from search; never leaves the device.
- **Calendar-keyword theatre** — Scene keyword triggers short choreography, not only a pref dump.
- **Undo stack for home edits** — Local timeline of place/move/resize; shareable as a session without cloud.
- **Clock-driven light field** — Local time steers icon shadow + glass light angle at idle only (no location).

### Optics / material

- **Glass beyond the dock** — Same AGSL optics on folder/search/popup/Pages; glass packs like transition packs.
- **Per-surface glass recipes** — Named looks per surface if full Feel packs are too heavy.
- **Ink / paper modes** — Tonal recipes retargeting all `SurfaceId`s + label font as one pack.
- **Widget matte vs glass frame** — Authored chrome around stacks without touching host content.

### Spatial (still page-primary)

- **Icon orbit / constellation edit** — Optional non-grid placement *inside one page* in edit mode only.
- **Minimap for many pages** — Evolve Pages sheet into a spatial overview without Lightning free pan.

### Craft / tooling

- **Motion lint** — Builder warns when a lane isn’t identity at rest or exceeds blur/overdraw budget.
- **Perf budget badge in Labs** — Live “neighbor ready / far hosts paused / pin hits” for authors.
- **Deterministic preview seeds** — Share a Feel with a fixed fake home so recipients see the same motion.

### Parked

- Full Lightning 2D canvas (see above).
- Drag-widget-onto-widget stacking beyond current stacks.
- Anything needing location, usage-stats, or network.
