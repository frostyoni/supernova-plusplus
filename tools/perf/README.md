# Render measurement

Automates a fixed home page-swipe leg and Settings scroll leg and records `gfxinfo` + `meminfo` three times.

```sh
# phone unlocked, Supernova++ is the default home app
export ADB_SERIAL="your.adb.serial:5555"   # or pass --serial
python3 tools/perf/measure_render.py --label before
# install/rebuild the candidate, then
python3 tools/perf/measure_render.py --label after
```

Keep the phone awake, unlocked, and out of the notification shade. Use the same phone, wallpaper, widgets, brightness, orientation and temperature. The script aborts rather than measuring a sleeping or covered screen. `--cold` force-stops the launcher before each run; use the same mode for both labels. Results land in `perf-results/` as Markdown, CSV and raw captures.

Drawer scrolling and folder open/close remain manual: automating a vertical drawer swipe can launch an app if the home screen has a swipe action bound, so the script refuses to guess. The fixed leg is five horizontal home swipes plus five Settings swipes. Compare the median `p95`, `p99`, `janky %` and `legacy %`; PSS is recorded after a twenty-second settle, not immediately after the last swipe.
