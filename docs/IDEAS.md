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

- 100-page ceiling.
- At 1–10 pages, keep tappable dots.
- Above 10, replace the all-pages dot row with a compact `current / total` pill; tapping it opens a **Pages** sheet.
- Pages sheet: number strip at the top, then a lazy 2-column grid of page tiles; “Add page” tile at the end; remove/reorder from each tile’s menu.
- Generate page previews lazily on bind, cap cache to visible pages + neighbours, and drop previews when offscreen.

## Folder open target

- Per-folder **Open item** setting: First / Second / Last / Custom number.
- Custom input is 1-based; negative means last.
- Applies to both tap-on-swipe-to-open and the folder’s “open” action.
- Out-of-range values fall back to First; deleting members does not leave a broken target.

## Missing apps on import

- Current behavior drops apps that are not installed and dissolves folders left with zero or one member (same as a live edit). `ImportResult.droppedMissingApps` reports the count.
- A future import option could choose “Keep missing apps as placeholders” or keep today’s “Skip missing apps / dissolve sparse folders.”
