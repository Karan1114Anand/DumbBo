# DumbBo Milestone 3: Dashboard, Timeline and Steps Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Page 1 of the launcher shows the day timeline with a NOW marker and the 12 step dots with `STEPS: n / goal`, fed by Health Connect, plus a fix for the dark onboarding/cold-start background seen on the owner's phone.

**Architecture:** Pure Kotlin for the maths (`StepDots`, `TimelineGeometry`, step-goal rules), a small `StepsSource` interface with a Health Connect implementation (thin, device-verified) and a fake for tests, wired into the existing `HomeViewModel`. UI additions are two Compose pieces (`DayTimeline`, `StepsRow`) placed under the date on Page 1. Everything stays on the phone.

**Tech Stack:** Kotlin, Jetpack Compose, DataStore, `androidx.health.connect:connect-client` (newest stable that works with the project's AGP/Kotlin; pin and note it), JUnit4, coroutines-test. Same toolchain as Milestone 1 (JDK 21 via `source scripts/env.sh`).

**Spec:** `docs/superpowers/specs/2026-12-14-dumbbo-design.md` (sections 8, 9, 10, 11). Visual reference: `Gemini_Generated_Image_5tf88w5tf88w5tf8.png` (Page 1: timeline with NOW pill, 12 step dots, `STEPS: 4,250 / 10,000`).

## Global Constraints

- **Git: nobody runs `git add`, `git commit` or `git push`.** No Co-Authored-By lines. The owner is the sole contributor; work stays uncommitted. Subagents receive this verbatim.
- **No emulator.** The owner's laptop lags with it. Unit tests and builds only for subagents. The controller installs the APK on the owner's phone (serial from `adb devices`) and only takes screenshots; it does not tap the phone without asking.
- minSdk 35, compile/target 37, JDK 21, package `com.dumbbo`, applicationId `com.dumbbo.launcher`.
- Data stays on the phone: no INTERNET permission, no network code. Health Connect reads are local.
- No Accessibility service, no overlay permission, no QUERY_ALL_PACKAGES.
- UI: black and white only (images excepted), `MonoFont` (bundled JetBrains Mono) for ALL text, thin outlines, no gradients, no shadows, no ripple, no grey alpha. Themes Paper (`#F4F1E8` / black) and AMOLED (black / white) via `LocalPalette`.
- Layouts must fit 280.dp usable width (320.dp screen minus 40.dp padding); nothing may clip at large font scale.
- Step dots: exactly 12. Default step goal 10,000. Label format `STEPS: 4,250 / 10,000` (thousands separators, uppercase, `Locale.ENGLISH`).
- Timeline: 24 h bar from 00:00 to 24:00 local time. Hatched = sleep window, solid = elapsed waking time, outlined = remaining waking time, NOW marker with a `NOW` pill under it (my call from the spec; mockup shows the same vocabulary).
- Anti-goal: never lock the owner out. A Health Connect failure of any kind must leave the home screen fully usable.
- TDD for all logic: failing test first, then code.

## Review Focus

1. Health Connect missing, not granted, revoked mid-session, provider update required, or throwing: home stays usable, text explains, no crash, no tight retry loop (Tasks 5, 6).
2. Midnight rollover and DST days (23 h / 25 h): step count resets at local midnight; timeline fractions never leave 0..1 (Tasks 2, 3).
3. Bedtime equals wake (no sleep segment) and overnight sleep windows; NOW exactly at a boundary (Task 3).
4. Steps above the goal, goal lowered below today's steps, goal 0, huge counts: dots clamp to 0..12, no division by zero, label stays readable (Task 2).
5. Health Connect aggregate returning no data (null / zero) is shown as 0 steps with the permission granted, not as an error (Task 5).
6. Cold-start and onboarding background shows the chosen theme, never a mismatched dark window (Task 1).

## File Structure

```
app/src/main/java/com/dumbbo/
  domain/StepDots.kt            filled-dot maths + label text
  domain/TimelineGeometry.kt    segments + NOW fraction for the 24 h bar
  domain/StepsSource.kt         StepsResult + StepsSource interface
  data/HealthConnectSteps.kt    Health Connect implementation of StepsSource
  ui/home/DayTimeline.kt        timeline composable
  ui/home/StepsRow.kt           step dots + label composable
  ui/home/HomeScreen.kt         modified: layout adds timeline + steps rows
  ui/home/HomeViewModel.kt      modified: steps state, refresh cadence
  ui/settings/*                 modified: step goal row
  ui/onboarding/PermissionSteps.kt  modified: HEALTH_CONNECT step
  data/SettingsRepository.kt    modified: stepGoal field
  ui/PermissionRationaleActivity.kt  Health Connect privacy rationale screen
app/src/main/AndroidManifest.xml     modified: READ_STEPS, rationale activity, queries
app/src/main/res/values/themes.xml   modified or created (Task 1)
docs/testing/m3-checklist.md
```

---

### Task 1: Cold-start and onboarding background shows the wrong (dark) colour

Bug seen on the owner's phone: first launch showed onboarding on a black background although the default theme is Paper. Use superpowers:systematic-debugging: find the root cause BEFORE changing anything (is the window theme `Theme.Material.NoActionBar` dark showing through? does `OnboardingScreen` paint no background? does the loading gate paint nothing?).

**Files:**
- Modify (as the root cause dictates): `app/src/main/AndroidManifest.xml`, `app/src/main/res/values/themes.xml` (create if needed), `ui/onboarding/OnboardingScreen.kt`, `MainActivity.kt`
- Test: `app/src/test/java/com/dumbbo/ui/theme/PaletteTest.kt` (extend) or a new pure test for any new helper

**Interfaces:**
- Consumes: `paletteFor(AppTheme): Palette`, `LocalPalette`, `DumbBoTheme`.
- Produces: every top-level screen (loading gate, onboarding, home, all apps, settings) paints `LocalPalette.current.background` as its root; the window background (XML) matches the Paper background so a Paper user never sees a dark flash.

- [ ] **Step 1:** Write the root cause (one paragraph with evidence, e.g. the view hierarchy or the theme attribute) at the top of the task's report before any fix.
- [ ] **Step 2:** If a pure helper is needed (e.g. `backgroundFor(theme: AppTheme?)` returning the Paper palette while the theme is not yet loaded), write its test first: `unloadedTheme_usesPaperBackground`, `amoled_usesBlack`.
- [ ] **Step 3:** Fix the cause with the smallest change; every screen root paints the palette background (check `OnboardingScreen`, loading gate, `AllAppsScreen`, `SettingsScreen`, `HomeScreen`).
- [ ] **Step 4:** `./gradlew testDebugUnitTest assembleDebug` passes; report which screens now paint the palette background.

**Acceptance:** root cause stated with evidence; no screen relies on the window colour for its background; the controller's phone screenshot after install shows cream onboarding under Paper.

---

### Task 2: Step dots and label maths

**Files:**
- Create: `domain/StepDots.kt`
- Test: `app/src/test/java/com/dumbbo/domain/StepDotsTest.kt`

**Interfaces:**
- Produces: `object StepDots { const val COUNT = 12; fun filled(steps: Long, goal: Int): Int; fun label(steps: Long, goal: Int): String }`.

- [ ] **Step 1: Write failing tests**, exact assertions:
  - `filled(0, 10000) == 0`; `filled(4250, 10000) == 5` (floor of 5.1); `filled(5000, 10000) == 6`; `filled(9999, 10000) == 11`; `filled(10000, 10000) == 12`; `filled(25000, 10000) == 12`.
  - `filled(-5, 10000) == 0` (negative steps treated as 0); a goal of 0 or below is invalid input: `filled(100, 0) == 0` and `filled(100, -5) == 0`, and neither may throw.
  - `filled(Long.MAX_VALUE, 10000) == 12` (no overflow).
  - `label(4250, 10000) == "STEPS: 4,250 / 10,000"`; `label(0, 8000) == "STEPS: 0 / 8,000"`; `label(1234567, 10000) == "STEPS: 1,234,567 / 10,000"`; `label(-3, 10000) == "STEPS: 0 / 10,000"`.
- [ ] **Step 2:** Run, confirm FAIL. **Step 3:** Implement with integer maths (`steps.coerceAtLeast(0)`, compute `min(12, steps*12 / goal)` using a division that cannot overflow, e.g. compare `steps >= goal` first); format with `NumberFormat.getIntegerInstance(Locale.ENGLISH)`. **Step 4:** PASS.

**Acceptance:** all listed assertions pass.

---

### Task 3: Day timeline geometry

**Files:**
- Create: `domain/TimelineGeometry.kt`
- Test: `app/src/test/java/com/dumbbo/domain/TimelineGeometryTest.kt`

**Interfaces:**
- Consumes: `SleepSchedule(bedtime: LocalTime, wake: LocalTime)`.
- Produces:
  - `enum class SegmentKind { SLEEP, ELAPSED, REMAINING }`
  - `data class Segment(val kind: SegmentKind, val start: Float, val end: Float)` with fractions of the day in `0f..1f`, `start < end`.
  - `data class Timeline(val segments: List<Segment>, val now: Float)`
  - `object TimelineGeometry { fun build(schedule: SleepSchedule, now: ZonedDateTime): Timeline }`

Semantics: the day is local midnight to next local midnight, measured by real elapsed time of that day (a 23 h or 25 h DST day is the full bar). The sleep window is [bedtime, wake) crossing midnight when bedtime > wake, so it appears as up to two SLEEP segments (00:00 to wake and bedtime to 24:00); bedtime == wake means no SLEEP segment. Outside sleep, time before `now` is ELAPSED and time after is REMAINING. Segments are contiguous, non-overlapping, sorted and cover 0..1 exactly; `now` is clamped to 0..1.

- [ ] **Step 1: Write failing tests** (zone `Asia/Kolkata` unless stated; schedule 23:00/06:30): `at1231_hasSleepThenElapsedThenRemainingThenSleep` (segments: SLEEP 0..06:30, ELAPSED 06:30..12:31, REMAINING 12:31..23:00, SLEEP 23:00..24:00 as fractions, `now` ≈ 12.5167/24); `segmentsCoverWholeDayContiguously` (first start 0, last end 1, each end == next start); `at0200_nowInsideSleep_noElapsedWakingSegment` (SLEEP 0..06:30 contains now, REMAINING 06:30..23:00, SLEEP 23:00..24:00); `at2330_nowInsideSleep_allWakingElapsed`; `bedtimeEqualsWake_hasNoSleepSegment`; `sameDaySleepWindow_0100to0900_singleSleepSegment`; `exactlyAtBedtime_nowAtBoundary_noZeroLengthSegments`; `exactlyAtMidnight_nowIsZero`; `dstDay_newYork_springForward_fractionsStayWithin0And1AndCover` (America/New_York, 2027-03-14, a 23 h day); `dstDay_newYork_fallBack_25hDay`.
- [ ] **Step 2:** Run, confirm FAIL. **Step 3:** Implement `build`; drop zero-length segments; compute fractions from `Duration` between `startOfDay` and the instant over the day's total duration. **Step 4:** PASS.

**Acceptance:** all tests pass; no segment has `start >= end`.

---

### Task 4: Step goal setting

**Files:**
- Modify: `data/SettingsRepository.kt`, `ui/settings/SettingsViewModel.kt`, `ui/settings/SettingsScreen.kt`, fakes in existing tests that construct `Settings(...)`
- Test: extend `SettingsRepositoryTest.kt` and `SettingsViewModelTest.kt`

**Interfaces:**
- Produces: `Settings.stepGoal: Int` (default `DEFAULT_SETTINGS.stepGoal == 10_000`), persisted as an int preference; `SettingsViewModel.stepStepGoal(delta: Int)` applying `delta * 500` inside `repo.update`, clamped to `1_000..50_000`.

- [ ] **Step 1: Write failing tests:** `stepGoal_defaultsTo10000`; `stepGoal_roundTrips`; `stepGoal_corruptValueFallsBackTo10000`; `stepStepGoal_plus1_adds500`; `stepStepGoal_clampsAt1000And50000`; `stepStepGoal_rapidTapsBothCount` (two +1 calls on a fake whose `update` applies the transform to the current value give +1000).
- [ ] **Step 2:** FAIL. **Step 3:** Add the field and key, the VM method, and a `STEP GOAL` row in Settings using the existing compact stepper style (value shown with thousands separators, [-] [+] buttons, fits 280.dp). Update every test fake/constructor call that breaks. **Step 4:** full suite PASS.

**Acceptance:** tests pass; Settings shows `STEP GOAL 10,000` with working buttons (phone check later).

---

### Task 5: StepsSource and the Health Connect implementation

**Files:**
- Create: `domain/StepsSource.kt`, `data/HealthConnectSteps.kt`, `ui/PermissionRationaleActivity.kt`
- Modify: `app/build.gradle.kts`, `gradle/libs.versions.toml`, `app/src/main/AndroidManifest.xml`
- Test: `app/src/test/java/com/dumbbo/data/HealthConnectStepsMappingTest.kt`

**Interfaces:**
- Produces:
  - `sealed interface StepsResult { data class Count(val steps: Long) : StepsResult; data object NeedsPermission; data object Unavailable; data object Failed }`
  - `interface StepsSource { suspend fun today(now: ZonedDateTime): StepsResult; fun permission(): String }` (the permission string `"android.permission.health.READ_STEPS"`).
  - `class HealthConnectSteps(context: Context, dispatcher: CoroutineDispatcher = Dispatchers.IO) : StepsSource`
  - pure helper `internal fun mapSdkStatus(status: Int): StepsResult?` returning `Unavailable` for `SDK_UNAVAILABLE` and `SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED`, `null` for `SDK_AVAILABLE` (meaning: go on and read), and `internal fun mapAggregate(total: Long?): StepsResult` returning `Count(total ?: 0)`.

- [ ] **Step 1: Write failing tests** (pure helpers only): `sdkUnavailable_mapsToUnavailable`, `providerUpdateRequired_mapsToUnavailable`, `sdkAvailable_mapsToNull`, `aggregateNull_isZeroSteps_notError`, `aggregateValue_isCount`.
- [ ] **Step 2:** FAIL. **Step 3:** Implement. Dependency `androidx.health.connect:connect-client` (newest stable compatible; record the version). `today(now)`: if status unavailable return that; check `getGrantedPermissions()` contains READ_STEPS else `NeedsPermission`; else `aggregate(AggregateRequest(setOf(StepsRecord.COUNT_TOTAL), TimeRangeFilter.between(startOfLocalDay.toInstant(), now.toInstant())))`; catch `SecurityException` -> `NeedsPermission`, other exceptions -> `Failed` (never throw). Manifest: `<uses-permission android:name="android.permission.health.READ_STEPS"/>`; `<queries><package android:name="com.google.android.apps.healthdata"/></queries>` added inside the existing `<queries>`; `PermissionRationaleActivity` (plain monospace screen, black and white, explains "DumbBo reads your step count to show progress. It stays on your phone.") exported with intent filters `androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE` and an `activity-alias` for `android.intent.action.VIEW_PERMISSION_USAGE` with category `android.intent.category.HEALTH_PERMISSIONS` (required, otherwise Android will not show the permission dialog). **Step 4:** PASS; `assembleDebug` succeeds; the merged manifest still has no INTERNET permission.

**Acceptance:** helper tests pass; build green; merged manifest contains READ_STEPS, the rationale activity and alias, and no network permission.

---

### Task 6: Home state, refresh cadence and the tap-to-allow flow

**Files:**
- Modify: `ui/home/HomeViewModel.kt`, `app/DumbBoApp.kt` (provide `StepsSource`), `MainActivity.kt` (register the Health Connect permission launcher before STARTED)
- Test: extend `HomeViewModelTest.kt`

**Interfaces:**
- Consumes: `StepsSource`, `Settings.stepGoal`, `StepDots`, `TimelineGeometry`.
- Produces: `HomeUiState` gains `steps: StepsResult?` (null = not loaded yet), `stepGoal: Int`, `timeline: Timeline`; `HomeViewModel(settings, apps, focus, clock, steps: StepsSource, ...)` with `fun refreshSteps()` and `fun onStepsPermissionResult()` (re-reads).

Behaviour: `refreshSteps()` runs on first load, on every resume (called from `MainActivity.onResume`), and every 60 seconds while the home screen is resumed (not while in the background); it must not run concurrently with itself, must not loop on `Failed`/`Unavailable` (those refresh only on resume or the 60 s cadence, never immediately again), and every call is wrapped so an exception becomes `Failed`.

- [ ] **Step 1: Write failing tests** (fake `StepsSource` returning scripted results; fake clock; `runTest`): `initialStepsIsNull_thenLoadsCount`; `refreshSteps_updatesStateWithCount`; `needsPermission_isExposedInState`; `failedResult_isExposedAndDoesNotRetryImmediately` (advance 59 s: source called once; at 60 s: twice); `permissionResult_triggersRefresh`; `sourceThrows_becomesFailed_noCrash`; `concurrentRefresh_collapsesToOneCall`; `timelineInState_matchesTimelineGeometry` (state.timeline equals `TimelineGeometry.build(settings.schedule, now)`); `stepGoalChange_isReflectedInState`; `midnightRollover_refetchesAndResetsCount` (source returns 9000 before midnight and 120 after; state follows).
- [ ] **Step 2:** FAIL. **Step 3:** Implement. In `MainActivity`, register `registerForActivityResult(PermissionController.createRequestPermissionResultContract())` unconditionally in `onCreate`, expose `requestStepsPermission()` to the UI, call `viewModel.onStepsPermissionResult()` in its callback. **Step 4:** full suite PASS.

**Acceptance:** all tests pass; a throwing source never crashes the ViewModel.

---

### Task 7: Timeline and steps UI on Page 1

**Files:**
- Create: `ui/home/DayTimeline.kt`, `ui/home/StepsRow.kt`
- Modify: `ui/home/HomeScreen.kt`
- Test: `app/src/test/java/com/dumbbo/ui/home/StepsRowTextTest.kt` (pure text helper only)

**Interfaces:**
- Consumes: `Timeline`, `Segment`, `StepDots`, `StepsResult`, `LocalPalette`, `MonoFont`.
- Produces:
  - `@Composable fun DayTimeline(timeline: Timeline, modifier: Modifier = Modifier)`: full-width Canvas bar ~14.dp high with 1.dp ink outline; SLEEP segments hatched with diagonal 1.dp lines; ELAPSED filled ink; REMAINING outlined only; a vertical NOW tick with a small outlined pill labelled `NOW` below it (pill kept inside the bar's horizontal bounds even near 0 or 1).
  - `internal fun stepsText(steps: StepsResult?, goal: Int): String`: `Count` -> `StepDots.label`; `null` -> `STEPS: ...`; `NeedsPermission` -> `STEPS: TAP TO ALLOW`; `Unavailable` -> `STEPS: UNAVAILABLE`; `Failed` -> `STEPS: --`.
  - `@Composable fun StepsRow(steps: StepsResult?, goal: Int, onRequestPermission: () -> Unit, modifier: Modifier = Modifier)`: 12 dots (filled = ink circle, empty = 1.dp outlined circle) evenly spread in the available width (`weight`, no fixed total), label under them; tapping the row calls `onRequestPermission` only when `NeedsPermission`; dots all empty unless `Count`.

- [ ] **Step 1: Write failing tests** for `stepsText`: `count_formatsLabel`, `null_isLoadingDots`, `needsPermission_saysTapToAllow`, `unavailable_text`, `failed_text`. Run FAIL.
- [ ] **Step 2:** Implement the helper and composables; in `HomeScreen`'s `ClockPage` add `DayTimeline` under the date and `StepsRow` under the timeline with 24.dp spacing, keeping the clock centred and leaving the middle space free for later milestones (habits, cassette). No new colours.
- [ ] **Step 3:** `./gradlew testDebugUnitTest assembleDebug` PASS. Compute and state in the report the minimum width each composable needs and confirm it is under 280.dp.

**Acceptance:** helper tests pass; build green; report states widths. Visual match to the mockup is checked by the controller on the phone.

---

### Task 8: Health Connect step in onboarding

**Files:**
- Modify: `ui/onboarding/PermissionSteps.kt`, `ui/onboarding/OnboardingViewModel.kt`, `ui/onboarding/OnboardingScreen.kt`
- Test: extend `PermissionStepsTest.kt`, `OnboardingViewModelTest.kt`

**Interfaces:**
- Produces: `PermissionStep` gains `HEALTH_CONNECT` (last). Explanation text: "Steps: DumbBo reads today's step count from Health Connect. It never leaves your phone." Button launches the same Health Connect permission request; granted = permission held; skippable; if Health Connect is unavailable, the step shows "NOT AVAILABLE ON THIS PHONE. TAP SKIP." and Skip works.

- [ ] **Step 1: Write failing tests:** `remaining_noneGranted_orderIsHomeRoleNotificationsHealth`; `remaining_skipsHealthWhenGranted`; update the three existing `PermissionPlan` tests for the new enum value; `healthStepUnavailable_isSkippable` in the ViewModel tests.
- [ ] **Step 2:** FAIL. **Step 3:** Implement; reuse `PermissionActions` for the unavailable decision where it fits. **Step 4:** full suite PASS.

**Acceptance:** tests pass; onboarding on a fresh install lists three permission steps in the stated order.

---

### Task 9: Milestone 3 verification, APK and checklist

**Files:**
- Create: `docs/testing/m3-checklist.md`; output `dist/DumbBo-m3.apk`

- [ ] **Step 1:** Controller runs `./gradlew clean testDebugUnitTest --rerun --no-build-cache assembleDebug`; counts failures from the XML results; confirms the merged manifest has no INTERNET, no QUERY_ALL_PACKAGES, no accessibility or overlay permission and has READ_STEPS.
- [ ] **Step 2:** Copy the APK to `dist/DumbBo-m3.apk`; install it on the owner's phone (same app, upgrade; no Home change); screenshot Page 1; compare against the mockup.
- [ ] **Step 3:** Write `docs/testing/m3-checklist.md`: allow Health Connect steps (tap the STEPS line), check count against Google Fit or the phone's own counter, walk a few steps and see the dots change after up to a minute, change the step goal in Settings, revoke the permission in system settings and confirm `STEPS: TAP TO ALLOW`, check the timeline NOW position against the clock and Sleep hatching against the schedule, toggle AMOLED, large font scale.
- [ ] **Step 4:** Final whole-milestone review (fresh opus reviewer), one fix wave, one scoped re-review, as in Milestone 1. Then stop and hand over.

**Acceptance:** fresh test counts quoted with evidence; APK installed; checklist written; stop for the owner.

---

## Later milestones (order changed by the owner: visible work first)

- **M4 Walkman** (next): Page 2, mini cassette on Page 1, MediaSession via notification access. Plan written after M3 ships.
- **M5 Habits**, then **M2 Notification filter**, then **M6 Mood + water**, **M7 Moments**. Each gets its own detailed plan when started.

## Self-review

- Spec coverage for M3: timeline with NOW (Task 3, 7), step dots and label (Task 2, 7), Health Connect steps with permission rationale (Task 5), refresh and failure handling (Task 6), goal setting (Task 4), onboarding permission step (Task 8), dark-background bug (Task 1), APK and checklist (Task 9). Habits row and cassette are deliberately not here (M5, M4).
- Names consistent across tasks: `StepsResult`, `StepsSource`, `StepDots`, `Timeline`/`Segment`/`SegmentKind`, `Settings.stepGoal`, `HomeUiState.steps/stepGoal/timeline`.
- Open risk stated: if Google Fit or the phone's step counter does not write to Health Connect, the count reads 0; the checklist covers how to check.
