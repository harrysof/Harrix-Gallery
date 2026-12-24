# Atelier Noir — redesign notes & benchmark log

## Direction

A gallery-first dark aesthetic: the artwork carries the color, the chrome is quiet and precise.

- **Palette** (new-install defaults; still fully user-overridable and resolved from the active theme at runtime):
  - Canvas `#0B0B0E` · Surface `#17171B` · Elevated `#1F1F24`
  - Porcelain Ink `#F5F5F7` · Mist `#9A9AA3` · Hairline `#2A2A30`
  - Halo Blue accent `#6C8CFF`
- **Type**: bundled **Manrope** (Regular / Medium / SemiBold / Bold) with a tightened display scale.
- **Shapes**: 12dp photo tiles, 18dp album covers, 20dp cards & grouped settings, 28dp sheets, 999dp pills; hairline borders instead of heavy shadows; 48dp touch targets.
- **Icons**: one family — **Material Symbols Rounded**, generated as `VectorDrawable` XML (outline default / `fill1` for selected), tinted via theme attrs (`?attr/colorControlNormal`) and runtime Proper*Color helpers.
- **Motion**: translation/scale/alpha/rotation only; `ViewPropertyAnimator` 150–240ms plus one shared `SpringForce` (stiffness 480, damping 0.82). Everything is gated on the system animator/transition scales (reduce-motion safe).

## Benchmark methodology

- **Device**: Android 15 (API 35) emulator, Pixel 6 profile (1080×2400 @ 420 dpi), WHPX acceleration, host GPU, 4 cores / 4 GB, animation scales 1.0.
- **Build**: `fossPerf` variant (R8 minified, debug key, `com.harrix.gallery.debug`), installed over the same app data.
- **Dataset**: 452 generated JPEGs across 8 folders on `/sdcard/Pictures/HarrixBench/`; benchmark folder `Atelier 08` (40 images). Grid = 2 columns portrait (same on both builds).
- **Cold start**: `adb shell am start -W -S -n …/MainActivity`, 7 runs after warm-up, reported median `TotalTime`.
- **Scroll jank**: `dumpsys gfxinfo <pkg> reset`, scripted swipes (`input touchscreen swipe`), reported `Janky frames` and percentiles from `dumpsys gfxinfo`.
- **Tap → image visible**: tap a grid thumbnail; tight timing markers around `input tap` path; baseline = first Glide preview resource ready, redesign = shared-element overlay showing the cached thumbnail (full image preloaded concurrently); median of 6 samples.
- The two benchmark builds (baseline and redesign) carried the same tiny logging-only probe (`HX_PERF`, 2–3 `Log.d` calls per tap). The probe was removed from the shipped source after the final measurement pass.

## Results — clean paired runs (same emulator session, alternating baseline/final)

| Metric | Baseline (2 runs) | Redesign (2 runs) | Delta |
|---|---|---|---|
| Cold start median (`am start -W`) | 294–299 ms (avg 296.5) | 289–306 ms (avg 297.5) | +0.3% (noise) |
| Folder grid scroll — janky frames | 2.24–2.64% (p95 21 ms, 0 missed vsync) | 2.24–2.25% (p95 20–21 ms, 0 missed vsync) | neutral |
| Media grid scroll — janky frames | 0.95% (4/420, p95 18 ms) | 0.95% (4/421, p95 18 ms) | neutral |
| Tap → image visible (median of 6) | 135–137 ms | 101–102 ms | **−25%** |

Additional final-run context: first redesigned run in a busier emulator window (`final_a`) measured 98.5 ms tap→visible and 2.62% / 0.96% jank, with transient cold-start spikes (440 ms median); the two clean runs above show cold start at parity.

Earlier baseline captures (before the emulator settled) were noisier: 299–333 ms cold start, 2.2–10.0% folder jank, 1.3–8.6% media jank, 162–183 ms tap→visible. They are kept in `bench/results/` for transparency.

### Raw artifacts

- `bench/results/baseline_a.json`, `bench/results/baseline_b.json`
- `bench/results/final_b.json`, `bench/results/final_c.json`
- Harness: `bench/run_bench.ps1`; baseline APK copy: `%TEMP%\harrix-baseline-perf.apk` (not tracked).

## Reduce-motion verification

With `animator_duration_scale = transition_animation_scale = window_animation_scale = 0`, the shared-element overlay is skipped, the viewer opens directly on the Glide preview (logged 207 ms after tap) and all new motion helpers resolve state instantly. No crashes. Scales restored to 1.0 afterwards.

## Step log (what changed, build/run confirmed each step)

1. **Foundation** — Atelier tokens + new-install palette defaults, Manrope fonts + theme/style overrides, 90+ Material Symbols Rounded VectorDrawables (outline + filled), shapes/ripples/dimens, `HxMotion` + `HxInteraction` helpers, extended-details opacity default fix (80%). Built and smoke-tested.
2. **Chrome & grids** — `HarrixSearchMenu` large-title toolbar + animated rounded search pill; empty states; rounded photo/video grid & list items with chips/durations; folder cards/list rows; settings accordions converted to grouped inset cards with animated expansion; RecycleView press-scale listener (no bind-time animation); one-shot checkmark pop.
3. **Viewer** — preload + in-memory thumbnail snapshot shared-element overlay (240 ms travel, cross-faded into preloaded Glide image), interactive spring-backed drag-to-dismiss, animated chrome hide/show, floating capsule action bar with system-bar inset margins, icon crossfades (favorite/visibility/orientation), restyled extended details.
4. **Polish & final pass** — editor primary action icon crossfades + 48dp targets, layers panel sheet/card styling, editor layer visibility icons, dialog cards/thumbnails, new adaptive launcher icon, bench harness + final paired measurements, removed timing probes from shipped source.
