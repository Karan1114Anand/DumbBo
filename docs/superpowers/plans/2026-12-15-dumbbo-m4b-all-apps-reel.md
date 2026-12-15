# M4b: All Apps with icons and a cassette-reel scroll — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:subagent-driven-development. Never commit (owner is sole contributor); snapshots + `diff -ruN` for reviews; one Gradle run at a time.

**Goal:** ALL APPS shows each app's logo (coloured, as it is an image) with its name, and scrolls like a cassette reel: apps sit on the rim of a big reel whose centre is off-screen to the left; the app at the highlight point is biggest, neighbours curve away smaller and fainter; the list snaps so one app is always highlighted.

**Spec:** `docs/superpowers/specs/2026-12-14-dumbbo-design.md` (style: black & white, only images coloured, mono font, thin outlines, no gradients/shadows). Owner request: logos + "cassette kind scroll" (clarified: reel on the left, current app highlighted, others smaller behind).

## Global Constraints
- Simple mode still shows only allowed apps (existing `AppVisibility`); search keeps working (`AppSearch.filter`), IME Go launches the first match.
- No QUERY_ALL_PACKAGES, no INTERNET, no new permissions. Icons come from `PackageManager` for apps already in the catalog (`AppEntry.packageName/activityName`).
- Tap targets >= 48dp; nothing clips at fontScale 2.0 / 280dp wide; works with 1 app and with 300 apps; TalkBack: each row is one button with the app label; reduced animation friendly (no infinite animations; only scroll-driven transforms).
- Icons load off the main thread, cached (LruCache sized by bytes), never block scrolling; a missing/failed icon shows an outlined square with the first letter.

## Review Focus
1. Zero results / one result / two results: the reel must still show them (centred), no crash from snap with < 3 items.
2. Fast fling over 300 apps: no icon decode on main thread, no jank; cache eviction OK.
3. Search typing while the list is mid-scroll: list resets to first match highlighted.
4. Large font: rows stay >= 48dp, label wraps/ellipsises to 2 lines, highlight row not clipped.
5. Adaptive/mono-chrome icons and icons with transparency draw on both Paper and AMOLED backgrounds.

### Task 1: ReelGeometry (pure) + IconCache
**Files:** Create `domain/ReelGeometry.kt`, `data/AppIconLoader.kt`; tests `ReelGeometryTest.kt`.
**Interfaces:** `data class ReelItemTransform(val scale: Float, val alpha: Float, val translationXFraction: Float)`; `object ReelGeometry { fun transform(distancePx: Float, radiusPx: Float): ReelItemTransform; fun rotationDegrees(scrollPx: Float, radiusPx: Float): Float }`: with `theta = clamp(distancePx / radiusPx, -PI/2, PI/2)`, `scale = max(0.55, cos(theta))`, `alpha = max(0.25, cos(theta)^2)`, `translationXFraction = -(1 - cos(theta))` (multiply by radius in UI: items curve toward the reel's left), rotation = `scrollPx / radiusPx` in degrees. `interface AppIconLoader { suspend fun icon(app: AppEntry, sizePx: Int): ImageBitmap? }` and `PackageManagerIconLoader(context)` with an `LruCache` (max 1/16 of app memory by `byteCount`), loads on `Dispatchers.IO`, catches every exception -> null, rethrows CancellationException.
**Tests:** centre item = scale 1 alpha 1 translation 0; symmetric for +/-d; monotonic decreasing scale/alpha with |d|; clamps beyond radius; radius <= 0 returns the identity transform (no NaN); rotation sign and zero.
- [ ] tests RED -> implement -> GREEN; build passes.

### Task 2: AllAppsScreen reel UI
**Files:** Modify `ui/apps/AllAppsScreen.kt` (+ new `ui/apps/ReelBackdrop.kt`, `ui/apps/AppRow.kt`), `MainActivity.kt`/`DumbBoApp.kt` to provide the icon loader (lazy).
**Behavior:** search field stays on top. Below: a `LazyColumn` with `rememberSnapFlingBehavior(state, SnapPosition.Center)`, content padding of half the viewport so first/last can centre. For each visible item compute `distancePx` from viewport centre via `LazyListState.layoutInfo.visibleItemsInfo` and apply `ReelGeometry.transform` through `graphicsLayer` (scale, alpha, translationX = fraction * radiusPx with `radiusPx = viewportHeight * 0.9f`). Row = 40-56dp icon (coloured) + label (mono, uppercase not required) left-aligned along the curve; the highlighted row gets a thin 1dp outline pill. A faint cassette-reel backdrop (circle + 3 spokes + hub, 1dp outline, ink at low contrast via drawn lines only, no alpha greys beyond the palette's own tokens: use dashed lines) is centred off-screen-left so only its right arc shows, rotating by `ReelGeometry.rotationDegrees(scrollOffsetPx, radiusPx)`, read in the draw lambda. Tap any row launches it. `AppRow` is >= 48dp, `clearAndSetSemantics` label + Button role.
- [ ] build + full suite green; controller screenshot on the phone.
