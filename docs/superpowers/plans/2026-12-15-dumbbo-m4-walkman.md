# DumbBo Milestone 4: Walkman Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Page 2 is a Walkman: two reels that spin only while Spotify plays, album art, title, artist or show, progress bar, and controls (-15 s, previous, play/pause, next, +15 s) with the steps row beneath. A mini cassette on Page 1 opens it.

**Architecture:** A pure core (`NowPlaying`, `ReelAnimation`, `ProgressMath`) tested on the JVM; a thin Android layer (`MediaSessionRepository`) built on `MediaSessionManager` through a notification-listener component; a stub `DumbBoNotificationListener` service that only exists to authorise media-session access (it NEVER touches notifications in this milestone; the notification filter is Milestone 2). UI is two Compose pieces (`WalkmanPage`, `MiniCassette`). Everything stays on the phone.

**Tech Stack:** Kotlin, Compose (Canvas for the cassette), `android.media.session.MediaSessionManager` / `MediaController`, JUnit4, coroutines-test. Same toolchain as Milestone 3 (`source scripts/env.sh`).

**Spec:** `docs/superpowers/specs/2026-12-14-dumbbo-design.md` (sections on Page 2 Walkman, permissions, style). Visual reference: `Gemini_Generated_Image_5tf88w5tf88w5tf8.png` (mini cassette on Page 1; Page 2 layout is mine, in the same style).

## Global Constraints

- **Git: nobody runs `git add`, `git commit` or `git push`.** No Co-Authored-By lines. The owner is the sole contributor. Subagents receive this verbatim.
- **No emulator.** Unit tests and builds only for subagents. The controller installs on the owner's phone and takes screenshots; it never taps the phone or changes its settings without asking.
- **Gradle runs one at a time.** Only one agent may run Gradle at a time (parallel runs hung in Milestone 3). Reviewers do not run Gradle. Implementers run `./gradlew testDebugUnitTest assembleDebug --console=plain` in the foreground with a 600000 ms Bash timeout, and stop only processes they started.
- minSdk 35, compile/target 37, JDK 21, package `com.dumbbo`, applicationId `com.dumbbo.launcher`.
- Data stays on the phone: no INTERNET permission. Track data is shown, never stored or sent.
- No Accessibility service, no overlay permission, no QUERY_ALL_PACKAGES. The notification-listener service declares `BIND_NOTIFICATION_LISTENER_SERVICE` and is not exported to other apps beyond what the system needs.
- **The listener service must not cancel, snooze or otherwise change any notification in this milestone.** It exists only so `MediaSessionManager.getActiveSessions` is allowed.
- UI: black and white only (album art is the one coloured thing), `MonoFont`, 1.dp outlines, no gradients, no shadows, no ripple, no grey alpha, themes Paper and AMOLED through `LocalPalette`. Fits 280.dp width and large font scale without clipping text.
- Only Spotify is controlled (package ids `com.spotify.music`, `com.spotify.lite`). Other players are ignored.
- Never lock the owner out: no media failure may affect Home, All Apps, modes or Settings.
- TDD for all logic: failing test first, then code.

## Review Focus

1. No Spotify session, session ends mid-play, Spotify force-stopped: Page 2 shows an idle cassette with "NOTHING PLAYING" and an OPEN SPOTIFY text button; no crash (Tasks 3, 5).
2. Notification access not granted or revoked later: Page 2 explains and offers the settings shortcut; Home unaffected (Tasks 4, 5).
3. Podcast: long durations (hours), no next track, `-15 s/+15 s` near start and end clamp correctly; unknown duration (live/ad, `-1`) shows an indeterminate bar, never divides by zero (Task 2).
4. Position drift: progress is extrapolated from `PlaybackState.position`, `lastPositionUpdateTime`, `playbackSpeed`; paused state does not advance; negative or stale values clamp to `0..duration` (Task 2).
5. Battery: reels animate and the progress ticker runs only while playing AND the screen is resumed AND Page 2 or the mini cassette is visible (Tasks 2, 5, 6).
6. Rapid taps on controls, a controller that rejects a command (action not supported), and a null album art bitmap never crash (Tasks 3, 5).

## File Structure

```
app/src/main/java/com/dumbbo/
  domain/NowPlaying.kt            NowPlaying, PlayState, MediaAccess
  domain/ReelAnimation.kt         pure reel angle advance
  domain/ProgressMath.kt          position extrapolation, fraction, seek clamp, mm:ss text
  data/MediaSource.kt             interface MediaSource (flows + commands)
  data/MediaSessionRepository.kt  Android implementation
  app/DumbBoNotificationListener.kt  stub listener service
  ui/walkman/WalkmanPage.kt       Page 2
  ui/walkman/Cassette.kt          shared cassette drawing (full and mini)
  ui/home/HomeScreen.kt           modified: Page 2 content, mini cassette on Page 1
  ui/home/HomeViewModel.kt        modified: walkman state + controls
  ui/onboarding/*                 modified: NOTIFICATION_ACCESS step
app/src/main/AndroidManifest.xml  modified: listener service, queries for Spotify
docs/testing/m4-checklist.md
```

---

### Task 1: Pure models: NowPlaying, ReelAnimation, ProgressMath

**Files:** Create `domain/NowPlaying.kt`, `domain/ReelAnimation.kt`, `domain/ProgressMath.kt`; tests `NowPlayingTest`-free (models only) plus `ReelAnimationTest.kt`, `ProgressMathTest.kt` under `app/src/test/java/com/dumbbo/domain/`.

**Interfaces (Produces):**
- `enum class MediaAccess { GRANTED, NOT_GRANTED }`
- `sealed interface WalkmanState { data object NoAccess; data object Idle; data class Active(val nowPlaying: NowPlaying) }`
- `data class NowPlaying(val title: String, val artist: String, val durationMs: Long, val positionMs: Long, val positionUpdatedAtMs: Long, val speed: Float, val isPlaying: Boolean, val canPrevious: Boolean, val canNext: Boolean, val canSeek: Boolean)` (album art is held separately by the UI layer as a `Bitmap?` so the model stays JVM-testable)
- `object ReelAnimation { fun advance(angleDeg: Float, dtMs: Long, isPlaying: Boolean): Float }` spinning 90 deg/s (clockwise, wraps into `0 until 360`); not playing or `dtMs <= 0` returns the angle unchanged.
- `object ProgressMath { fun positionNow(n: NowPlaying, nowMs: Long): Long; fun fraction(n: NowPlaying, nowMs: Long): Float?; fun seekTarget(n: NowPlaying, nowMs: Long, deltaMs: Long): Long; fun clock(ms: Long): String }`

**Tests (exact assertions):**
- `ReelAnimationTest`: `playing_1000ms_adds90`; `paused_returnsSameAngle`; `wrapsAt360` (350 + 1000 ms at 90 deg/s = 80); `negativeDt_isIgnored`; `zeroDt_isSame`; `hugeDt_staysIn0Until360`.
- `ProgressMathTest`: `positionNow_playing_extrapolatesBySpeed` (pos 10_000, updated at 1_000, speed 1.0, now 6_000 -> 15_000); `positionNow_speed2x`; `positionNow_paused_doesNotAdvance`; `positionNow_clampsToDuration` and `...clampsToZero` (negative pos); `positionNow_unknownDuration_doesNotClampAbove` (duration -1 or 0 treated as unknown); `fraction_known_isPositionOverDuration` (15_000 / 60_000 = 0.25); `fraction_unknownDuration_isNull`; `seekTarget_plus15_clampsToDuration`; `seekTarget_minus15_clampsToZero`; `seekTarget_unknownDuration_minus15ClampsToZero_plusAllowed`; `clock_formats` (0 -> "0:00", 65_000 -> "1:05", 3_725_000 -> "1:02:05", negative -> "0:00").

- [ ] **Step 1:** write the tests above. **Step 2:** run, confirm FAIL (compile). **Step 3:** implement with plain Long/Float maths, `coerceIn`. **Step 4:** PASS.

**Acceptance:** all assertions pass.

---

### Task 2: MediaSource interface, Spotify filter, stub listener service, manifest

**Files:** Create `data/MediaSource.kt`, `app/DumbBoNotificationListener.kt`, `domain/SpotifyFilter.kt`; modify `app/src/main/AndroidManifest.xml`; test `SpotifyFilterTest.kt`.

**Interfaces:**
- Produces: `interface MediaSource { val state: StateFlow<WalkmanState>; val albumArt: StateFlow<Bitmap?>; fun refreshAccess(); fun play(); fun pause(); fun next(); fun previous(); fun seekTo(positionMs: Long) }`
- `object SpotifyFilter { val PACKAGES = setOf("com.spotify.music", "com.spotify.lite"); fun isSpotify(pkg: String?): Boolean; fun pick(candidates: List<Candidate>): Candidate? }` with `data class Candidate(val packageName: String, val isPlaying: Boolean)`: picks a playing Spotify session first, otherwise the first Spotify session, else null.
- `DumbBoNotificationListener : NotificationListenerService` with NO overrides that touch notifications (empty body besides class declaration); manifest `<service android:name=".app.DumbBoNotificationListener" android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" android:exported="true">` with action `android.service.notification.NotificationListenerService`; add `<package android:name="com.spotify.music"/>` and `com.spotify.lite` to `<queries>` only if needed to launch Spotify (the existing launcher-intent query may already cover it; check and say).

**Tests:** `isSpotify_music_true`, `isSpotify_lite_true`, `isSpotify_other_false`, `isSpotify_null_false`, `pick_prefersPlayingSpotify`, `pick_ignoresNonSpotify`, `pick_noSpotify_null`, `pick_pausedSpotifyOverNothing`.

- [ ] **Step 1:** tests, RED. **Step 2:** implement filter, interface, stub service, manifest. **Step 3:** GREEN; merged manifest shows the service with the bind permission and still no INTERNET/QUERY_ALL_PACKAGES/accessibility/overlay.

**Acceptance:** tests pass; build green; service has no notification-touching code.

---

### Task 3: MediaSessionRepository (Android implementation)

**Files:** Create `data/MediaSessionRepository.kt`; modify `app/DumbBoApp.kt` (lazy `mediaSource`); test `MediaSessionMappingTest.kt` (pure helpers only).

**Interfaces:**
- Consumes: `MediaSource`, `SpotifyFilter`, `NowPlaying`, `WalkmanState`.
- Produces: `class MediaSessionRepository(context: Context, scope: CoroutineScope) : MediaSource`; pure internal helpers `internal fun toNowPlaying(title: CharSequence?, artist: CharSequence?, durationMs: Long, position: Long, updatedAt: Long, speed: Float, state: Int, actions: Long): NowPlaying` and `internal fun isPlayingState(state: Int): Boolean` (PLAYING and BUFFERING with speed > 0 count as playing; PAUSED, STOPPED, NONE, ERROR do not).

Behaviour: access = `NotificationManagerCompat.getEnabledListenerPackages(context)` contains our package, else `WalkmanState.NoAccess`; with access, `MediaSessionManager.getActiveSessions(ComponentName(context, DumbBoNotificationListener::class.java))` filtered through `SpotifyFilter`; register `OnActiveSessionsChangedListener` and a `MediaController.Callback` on the chosen controller (metadata, playback state, session destroyed); every read is wrapped: `SecurityException` -> `NoAccess`, any other exception -> `Idle`, never thrown; `CancellationException` rethrown. Commands call `transportControls` only if the matching action bit is set (`ACTION_SKIP_TO_NEXT`, `ACTION_SKIP_TO_PREVIOUS`, `ACTION_SEEK_TO`); album art from `METADATA_KEY_ALBUM_ART` or `METADATA_KEY_ART`, null if absent. Listeners are registered on `refreshAccess()` (called on resume) and released when no longer needed; no leaks.

**Tests (pure helpers):** `playing_isPlaying`; `buffering_withSpeed_isPlaying`; `paused_notPlaying`; `stopped_notPlaying`; `error_notPlaying`; `missingTitle_becomesEmptyOrUnknown` (title null -> "UNKNOWN", artist null -> ""); `durationMinus1_kept_asUnknown`; `canNext_fromActionsBit`; `canSeek_fromActionsBit`.

- [ ] **Step 1:** tests, RED. **Step 2:** implement helpers and repository. **Step 3:** GREEN, build passes.

**Acceptance:** helper tests pass; reading code shows every Android call guarded and listeners released.

---

### Task 4: Home state, 1-second ticker, controls and notification-access flow

**Files:** Modify `ui/home/HomeViewModel.kt`, `MainActivity.kt`, `ui/onboarding/PermissionSteps.kt`, `OnboardingViewModel.kt`, `OnboardingScreen.kt`; tests extend `HomeViewModelTest.kt`, `PermissionStepsTest.kt`, `OnboardingViewModelTest.kt`.

**Interfaces:**
- Consumes: `MediaSource`, `ProgressMath`, `ReelAnimation`.
- Produces: `HomeUiState.walkman: WalkmanState`, `reelAngle: Float`, `progress: Float?`, `positionText: String`, `durationText: String`; `HomeViewModel(…, media: MediaSource)` with `onPlayPause()`, `onNext()`, `onPrevious()`, `onSeekBy(deltaMs: Long)`, `setMediaOnScreen(Boolean)` (true while Home pages 1 or 2 are showing and no other screen covers Home); `PermissionStep.NOTIFICATION_ACCESS` (last, after HEALTH_CONNECT) whose button opens `Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS`, text exactly: "Walkman: DumbBo needs notification access to see what Spotify is playing. It does not read your messages." Granted = access present; skippable.

Behaviour: a 1 s ticker (virtual-time testable) updates reel angle, progress and position text ONLY while the screen is resumed AND `mediaOnScreen` AND the state is Active with `isPlaying`; it stops otherwise; `MainActivity.onResume` calls `media.refreshAccess()`; seek uses `ProgressMath.seekTarget` and is ignored when `canSeek` is false; every command is wrapped so an exception is swallowed (no crash).

**Tests:** `tickerRunsOnlyWhilePlayingAndOnScreenAndResumed` (virtual time; counts ticks in each of the four conditions); `reelAngleAdvancesWhilePlaying`; `pausedStopsReel`; `onSeekBy_clampedViaProgressMath`; `onSeekBy_ignoredWhenCannotSeek`; `commandThrows_doesNotCrash`; `noAccess_stateExposed`; `refreshAccess_calledOnResume`-style VM test; permission plan tests (`order_...HealthThenNotificationAccess`, `skipsNotificationAccessWhenGranted`).

- [ ] **Step 1:** tests, RED. **Step 2:** implement. **Step 3:** full suite GREEN.

**Acceptance:** tests pass; with a fake `MediaSource` the VM never runs the ticker outside the allowed conditions.

---

### Task 5: Page 2 UI and the cassette drawing

**Files:** Create `ui/walkman/Cassette.kt`, `ui/walkman/WalkmanPage.kt`; modify `ui/home/HomeScreen.kt` (pager page index 1 shows `WalkmanPage`; leave media-on-screen handling to Task 6); test `WalkmanTextTest.kt` (pure helper `walkmanHeadline(state): String`).

**Interfaces:**
- `@Composable fun Cassette(reelAngleDeg: Float, modifier: Modifier = Modifier)`: Canvas cassette outline (rounded rectangle 1.dp ink, label area, two reels as circles with three spokes each rotated by `reelAngleDeg`, tape window), black and white via `LocalPalette`.
- `@Composable fun WalkmanPage(state: HomeUiState, art: Bitmap?, onPlayPause, onNext, onPrevious, onSeekBy, onOpenSpotify, onOpenAccessSettings)`: cassette at top; album art (the only colour) in a square outlined frame; title (max 2 lines), artist; progress bar (1.dp outline, ink fill, `positionText / durationText` below, indeterminate when `progress == null`); controls row `-15` `|<` play/pause `>|` `+15` as text-and-glyph buttons with >= 48.dp targets, evenly spaced via weight; disabled controls (cannot previous/next/seek) drawn as outline only and inert; steps row from Milestone 3 beneath (reuse `StepsRow`).
- `internal fun walkmanHeadline(state: WalkmanState): String`: `NoAccess` -> "WALKMAN NEEDS NOTIFICATION ACCESS", `Idle` -> "NOTHING PLAYING", `Active` -> title uppercased.

States: NoAccess shows the headline plus an ALLOW ACCESS button; Idle shows the headline plus OPEN SPOTIFY (launches `com.spotify.music` or `.lite` if installed, otherwise the button is hidden); Active shows everything.

- [ ] **Step 1:** tests for `walkmanHeadline` (3 cases plus empty-title -> "UNKNOWN"), RED. **Step 2:** implement composables. **Step 3:** build green; report minimum widths (< 280.dp) and the vertical budget at 320x640.

**Acceptance:** helper tests pass; widths and budget stated; controller screenshot check on the phone.

---

### Task 6: Mini cassette on Page 1

**Files:** Modify `ui/home/HomeScreen.kt`; reuse `Cassette`.

**Interfaces:** `@Composable fun MiniCassette(angle: Float, playing: Boolean, onClick: () -> Unit)` in `ui/walkman/Cassette.kt` (small ~56.dp tall outlined cassette; one line of text `NOW PLAYING` / `WALKMAN` beside it, title truncated to one line with ellipsis, MonoFont). Tap scrolls the pager to Page 2 (`pagerState.animateScrollToPage(1)`). Placed on Page 1 in the free middle area under the steps row, above the page dots (habits will go above it in Milestone 5; leave room, do not add habits). Its reels spin only while playing and on screen (the Task 4 ticker rule already covers both pages); wire `setMediaOnScreen` (already defined in Task 4): true on Home pages 1 and 2, false when another screen such as All Apps or Settings covers Home.

- [ ] **Step 1:** extend the Task 4 VM tests for the renamed flag (`tickerStopsWhenAllAppsOpen`). **Step 2:** implement. **Step 3:** build and suite green.

**Acceptance:** tests pass; mini cassette tap goes to Page 2; no ticker while All Apps or Settings is open.

---

### Task 7: Milestone 4 verification, APK and checklist

**Files:** Create `docs/testing/m4-checklist.md`; output `dist/DumbBo-m4.apk`.

- [ ] **Step 1:** Controller runs `./gradlew clean testDebugUnitTest --rerun --no-build-cache assembleDebug --console=plain` (one Gradle at a time), counts failures from the XML results, checks the merged manifest (listener service present; no INTERNET, QUERY_ALL_PACKAGES, accessibility, overlay).
- [ ] **Step 2:** Copy the APK to `dist/DumbBo-m4.apk`; install on the owner's phone (upgrade; no Home change; if the phone shows an install prompt, wait for the owner). Screenshot Page 1 and Page 2 (idle state).
- [ ] **Step 3:** Write `docs/testing/m4-checklist.md`: grant notification access (via onboarding or Page 2 button), play a Spotify song and a podcast, check title/artist/art/progress, reels spin only while playing, each control, pause freezes everything, close Spotify -> idle, revoke access -> explanation, mini cassette tap, large font, AMOLED.
- [ ] **Step 4:** Final whole-milestone review (fresh opus reviewer), one fix wave, one scoped re-review. Then stop and hand over.

**Acceptance:** fresh counts quoted with evidence; APK installed; checklist written; stop for the owner.

---

## Later milestones

M5 Habits (Room, streaks, month grid, reminders) -> M2 Notification filter (extends the same listener service) -> M6 Mood and water -> M7 Moments.

## Self-review

- Spec coverage: reels spin only when playing (Tasks 1, 4, 5), art/title/artist/progress/controls (Task 5), -15/+15 (Tasks 1, 4, 5), steps row beneath (Task 5), mini cassette to Page 2 (Task 6), Spotify via MediaSession through notification-listener access, no Accessibility (Tasks 2, 3), permission step (Task 4).
- Names consistent: `WalkmanState`, `NowPlaying`, `MediaSource`, `ProgressMath`, `ReelAnimation`, `SpotifyFilter`, `setMediaOnScreen` (defined in Task 4, wired in Task 6).
- Open risk: the owner's Spotify on OnePlus may expose sessions under another package or hide the album art; the checklist covers it.
