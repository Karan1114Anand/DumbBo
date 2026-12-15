# DumbBo — Environment + Milestone 1 (Launcher) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A sideloadable APK that is a working Home launcher: dot-matrix clock home screen, All Apps list and search, Simple/Normal and Awake/Sleep modes, themes, onboarding and settings.

**Architecture:** Single Gradle module `app`, package `com.dumbbo`. Pure-Kotlin domain logic (mode resolution, app visibility, Home routing) is unit-tested with JUnit; Android-facing code (PackageManager, DataStore, Compose UI) is thin and wraps it. State lives in a `HomeViewModel` that combines settings, a one-second clock tick and installed apps.

**Tech Stack:** Kotlin, Jetpack Compose (Material3 used only as a base, fully restyled), DataStore (preferences), JUnit4 + kotlinx-coroutines-test, JDK 21, Gradle wrapper, minSdk 35.

**Spec:** `docs/superpowers/specs/2026-12-14-dumbbo-design.md`

## Global Constraints

- **Git: the assistant NEVER runs `git commit`, `git push` or `git add`.** No Co-Authored-By lines. Owner is sole contributor. Every "checkpoint" below means: run the verification, leave files uncommitted. Subagents receive this rule verbatim.
- minSdk 35; compileSdk/targetSdk = newest stable API level found in Task 0.
- JDK 21 (system Java 25 is unsupported). SDK lives in project-local `.sdk/`, gitignored.
- No Accessibility service. No overlay permission. No `QUERY_ALL_PACKAGES`; use a `<queries>` MAIN/LAUNCHER intent.
- UI: black and white only (images excepted), monospace, thin outlines, no gradients, no shadows. Themes: Paper (cream bg `#F4F1E8`, ink `#000000`) and AMOLED (bg `#000000`, ink `#FFFFFF`).
- Normal-mode countdown = 10 seconds, cancelable.
- Simple mode hides apps, it does not block them: intents/links must still open hidden apps.
- SMS app is never in the allowed list/UI.
- Sleep mode reachable apps: Alarm (clock) and Phone (dialer) only.
- Package `com.dumbbo`; applicationId `com.dumbbo.launcher`.
- **Normal mode = the normal phone** (owner's requirement): DumbBo shows none of its own screens; Home and any DumbBo launch are forwarded to the original launcher; every app is visible; Sleep/Awake restrictions do not apply; (from M2) no notification filtering. The only DumbBo surface is an ongoing notification with a "Back to Simple" action.
- My call: a manual Sleep/Awake override holds until the next scheduled transition.

## Review Focus

Each line is pinned by a test in the owning task.
1. Bedtime equals wake time, or schedule crosses midnight / DST change → never crash, defined result (Task 3).
2. Process dies during the 10 s countdown → on restart the app is in Simple, not stuck (Task 4).
3. Original launcher not chosen or uninstalled → Home press in Normal must not loop or blank; falls back to staying in DumbBo (Task 5).
4. Newly installed app after setup → hidden by default in Simple, appears in settings picker; uninstalled allowed app disappears without crash (Task 6).
5. Search with mixed case, diacritics, regex characters (`(`, `*`) and empty query; apps with duplicate labels (Task 8).

## File Structure

```
.gitignore                         .sdk/, build/, local.properties, dist/
scripts/env.sh                     exports JAVA_HOME, ANDROID_HOME, PATH
settings.gradle.kts, build.gradle.kts, gradle/libs.versions.toml
app/build.gradle.kts
app/src/main/AndroidManifest.xml
app/src/main/java/com/dumbbo/
  MainActivity.kt                  HOME activity, onNewIntent routing
  domain/Modes.kt                  FocusMode, Presence, SleepSchedule, ManualPresence
  domain/PresenceResolver.kt
  domain/FocusTransitions.kt
  domain/HomeRouter.kt
  domain/AppVisibility.kt          AppEntry + visibility + search
  domain/DefaultAllowed.kt         default allowed-app matcher
  data/SettingsRepository.kt       interface + DataStore impl
  data/InstalledApps.kt            PackageManager wrapper
  ui/theme/Theme.kt, Type.kt
  ui/home/DotMatrix.kt, HomeScreen.kt, HomeViewModel.kt
  ui/apps/AllAppsScreen.kt
  ui/settings/SettingsScreen.kt
  ui/onboarding/OnboardingScreen.kt, PermissionSteps.kt
app/src/test/java/com/dumbbo/...   mirrors domain/ and data/
docs/testing/m1-checklist.md
```

---

### Task 0: Environment (JDK 21, Android SDK, emulator)

**Files:**
- Create: `scripts/env.sh`, `.gitignore`

**Interfaces:**
- Produces: `source scripts/env.sh` puts `java` (21), `sdkmanager`, `adb`, `emulator` on PATH and sets `ANDROID_HOME`. Records chosen `COMPILE_SDK` in `scripts/env.sh` as an exported var.

- [ ] **Step 1:** Install a JDK 21 into `.sdk/jdk` (download Temurin 21 tarball; do not touch system Java). Check: `.sdk/jdk/bin/java -version` prints `21`.
- [ ] **Step 2:** Install Android command-line tools into `.sdk/cmdline-tools/latest` and accept licenses. Check: `sdkmanager --version` prints a version.
- [ ] **Step 3:** `sdkmanager --list` and pick the newest stable `platforms;android-N` (no "-ext" or preview). Install `platform-tools`, that platform, matching `build-tools`, `emulator`, and the `google_apis` x86_64 system image for it. Write `COMPILE_SDK=N` into `scripts/env.sh`. Tell the owner the API number found.
- [ ] **Step 4:** Create an AVD `dumbbo_test` from that image. Run `emulator -avd dumbbo_test -no-window -no-audio -gpu swiftshader_indirect` in background; wait for `adb shell getprop sys.boot_completed` = `1`. If KVM is unavailable (`ls /dev/kvm` fails), report it and stop: owner will test on the phone only.
- [ ] **Step 5:** Verify: `source scripts/env.sh && java -version && adb devices` shows `emulator-5554 device` (or reports no KVM). Do not commit.

**Acceptance:** JDK 21 + SDK + running emulator, all under `.sdk/`, system untouched.

---

### Task 1: Gradle scaffold and Home activity

**Files:**
- Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`, `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `MainActivity.kt`, `app/src/test/java/com/dumbbo/SanityTest.kt`

**Interfaces:**
- Produces: `./gradlew assembleDebug` and `./gradlew testDebugUnitTest` work; `MainActivity` is the HOME activity.

- [ ] **Step 1: Write failing test** `SanityTest.alwaysTrue()` asserting `assertEquals(4, 2 + 2)`. Run `./gradlew testDebugUnitTest` → FAIL (no project yet).
- [ ] **Step 2:** Generate the project: Gradle wrapper, version catalog with newest stable AGP/Kotlin/Compose BOM/DataStore/coroutines-test that work with JDK 21 and `COMPILE_SDK`. `namespace = "com.dumbbo"`, `minSdk = 35`. Manifest: `MainActivity` exported, `launchMode="singleTask"`, intent filters `MAIN` + `HOME` + `DEFAULT`; `<queries>` with a `MAIN`/`LAUNCHER` intent. `MainActivity` renders `Text("DumbBo")`.
- [ ] **Step 3:** `./gradlew testDebugUnitTest assembleDebug` → PASS, APK at `app/build/outputs/apk/debug/app-debug.apk`.
- [ ] **Step 4:** `adb install -r` on emulator; press Home via `adb shell input keyevent KEYCODE_HOME`; confirm a "Select Home app" chooser lists DumbBo (`adb shell cmd package resolve-activity -a android.intent.action.MAIN -c android.intent.category.HOME` mentions `com.dumbbo.launcher`).

**Acceptance:** build and test green; DumbBo resolvable as a Home app.

---

### Task 2: Theme and typography

**Files:**
- Create: `ui/theme/Theme.kt`, `ui/theme/Type.kt`, `app/src/test/.../ui/theme/PaletteTest.kt`

**Interfaces:**
- Produces: `enum class AppTheme { PAPER, AMOLED }`; `data class Palette(val background: Color, val ink: Color)`; `fun paletteFor(theme: AppTheme): Palette`; `@Composable fun DumbBoTheme(theme: AppTheme, content: @Composable () -> Unit)` exposing `LocalPalette`; `val MonoFont: FontFamily = FontFamily.Monospace`.

- [ ] **Step 1: Failing tests**: `paper_isCreamOnBlack` → `paletteFor(PAPER) == Palette(Color(0xFFF4F1E8), Color.Black)`; `amoled_isPureBlackAndWhite` → `Palette(Color.Black, Color.White)`.
- [ ] **Step 2:** Run → FAIL. **Step 3:** Implement per signatures; Material3 `colorScheme` built only from these two colours; disable ripple/elevation tint. **Step 4:** Run → PASS.

**Acceptance:** palette tests pass; no other colours defined anywhere.

---

### Task 3: Presence resolver (Awake/Sleep schedule + manual override)

**Files:**
- Create: `domain/Modes.kt`, `domain/PresenceResolver.kt`, `domain/PresenceResolverTest.kt`

**Interfaces:**
- Produces:
  - `enum class FocusMode { SIMPLE, NORMAL }`, `enum class Presence { AWAKE, SLEEP }`
  - `data class SleepSchedule(val bedtime: LocalTime, val wake: LocalTime)`
  - `data class ManualPresence(val presence: Presence, val setAt: ZonedDateTime)`
  - `object PresenceResolver { fun scheduled(s: SleepSchedule, now: ZonedDateTime): Presence; fun nextTransition(s: SleepSchedule, after: ZonedDateTime): ZonedDateTime; fun resolve(s: SleepSchedule, manual: ManualPresence?, now: ZonedDateTime): Presence }`

- [ ] **Step 1: Failing tests** (schedule 23:00 → 06:30, zone Asia/Kolkata unless stated):
  - `scheduled_atMidnight_isSleep`, `scheduled_at0630_isAwake`, `scheduled_at2259_isAwake`, `scheduled_at2300_isSleep`.
  - `sameDaySchedule_works`: with bedtime 01:00 and wake 09:00 (sleep window doesn't cross midnight): 03:00 is SLEEP, 10:00 is AWAKE, 00:30 is AWAKE.
  - `bedtimeEqualsWake_isAlwaysAwake` (Review Focus 1).
  - `manualSleepAt2000_holdsUntilNextTransition`: manual SLEEP set 20:00 → resolve at 22:59 = SLEEP; at 06:31 next day = AWAKE (override expired at wake).
  - `manualAwakeAt0100_holdsUntil0630`: set 01:00 AWAKE → 05:00 AWAKE; 06:31 follows schedule.
  - `dstZone_noCrash`: zone America/New_York across a DST date still returns a result and `nextTransition` is strictly after `after`.
- [ ] **Step 2:** Run → FAIL. **Step 3:** Implement. Override is valid while `now < nextTransition(s, manual.setAt)`. **Step 4:** Run → PASS.

**Acceptance:** all above pass.

---

### Task 4: Focus transitions (Simple ↔ Normal countdown)

**Files:**
- Create: `domain/FocusTransitions.kt`, `FocusTransitionsTest.kt`

**Interfaces:**
- Produces:
  - `sealed interface FocusState { data object Simple; data class Countdown(val endsAt: Instant); data object Normal }`
  - `object FocusTransitions { val COUNTDOWN: Duration = 10.seconds; fun requestNormal(s: FocusState, now: Instant): FocusState; fun cancel(s: FocusState): FocusState; fun tick(s: FocusState, now: Instant): FocusState; fun returnToSimple(s: FocusState): FocusState; fun restore(persisted: FocusState): FocusState }`

- [ ] **Step 1: Failing tests:** `requestNormal_fromSimple_startsCountdownEndingIn10s`; `tick_before10s_staysCountdown`; `tick_at10s_becomesNormal`; `cancel_returnsToSimple`; `requestNormal_whenAlreadyNormal_isNoop`; `returnToSimple_fromNormal_isSimple`; `restore_countdown_returnsSimple` (Review Focus 2); `restore_normal_staysNormal`.
- [ ] **Step 2:** FAIL. **Step 3:** Implement. **Step 4:** PASS.

**Acceptance:** all pass.

---

### Task 5: Home router

**Files:**
- Create: `domain/HomeRouter.kt`, `HomeRouterTest.kt`

**Interfaces:**
- Produces: `enum class HomeAction { STAY, FORWARD_TO_ORIGINAL }`; `object HomeRouter { fun onHomePressed(focus: FocusState, originalLauncher: String?, installedLaunchers: Set<String>): HomeAction }`.

- [ ] **Step 1: Failing tests:** `simple_stays`; `countdown_stays`; `normal_withInstalledOriginal_forwards`; `normal_withNullOriginal_stays`; `normal_withUninstalledOriginal_stays` (Review Focus 3).
- [ ] **Step 2:** FAIL. **Step 3:** Implement. **Step 4:** PASS.

**Acceptance:** all pass.

---

### Task 6: App model, visibility and defaults

**Files:**
- Create: `domain/AppVisibility.kt`, `domain/DefaultAllowed.kt`, `AppVisibilityTest.kt`, `DefaultAllowedTest.kt`

**Interfaces:**
- Produces:
  - `data class AppEntry(val packageName: String, val label: String, val activityName: String)`
  - `data class SleepEssentials(val alarm: Set<String>, val phone: Set<String>)`
  - `object AppVisibility { fun visible(all: List<AppEntry>, allowed: Set<String>, focus: FocusMode, presence: Presence, essentials: SleepEssentials, smsPackages: Set<String>): List<AppEntry> }`
  - `object DefaultAllowed { val KNOWN: Map<String, List<String>>; fun match(installed: List<AppEntry>, essentials: SleepEssentials): Set<String> }`  (KNOWN maps a role name to candidate package names: whatsapp `com.whatsapp`, spotify `com.spotify.music`, maps `com.google.android.apps.maps`, camera/gallery/calculator/files/Fit via common Google/AOSP packages, UPI: `com.google.android.apps.nbu.paisa.user`, `net.one97.paytm`, `com.phonepe.app`, `in.org.npci.upiapp`)

- [ ] **Step 1: Failing tests:**
  - `simpleAwake_showsOnlyAllowed`, `simpleAwake_excludesSms_evenIfAllowed`, `sleep_showsOnlyAlarmAndPhone`, `normal_showsAllApps_includingSms`, `normal_ignoresSleep_showsAllApps`, `sleep_withNoPhoneInstalled_returnsOnlyAlarm`, `sleep_withNoEssentialsInstalled_returnsEmpty`.
  - `newlyInstalledApp_notInAllowed_hidden`, `allowedButUninstalled_isIgnored` (Review Focus 4).
  - `defaults_matchesWhatsAppAndSpotifyWhenInstalled`, `defaults_ignoresUnknownApps`, `defaults_includesAlarmAndPhoneEssentials`.
- [ ] **Step 2:** FAIL. **Step 3:** Implement. Result sorted case-insensitively by label. **Step 4:** PASS.

**Acceptance:** all pass.

---

### Task 7: Settings repository

**Files:**
- Create: `data/SettingsRepository.kt`, `SettingsRepositoryTest.kt`

**Interfaces:**
- Produces: `data class Settings(val name: String, val theme: AppTheme, val schedule: SleepSchedule, val manualPresence: ManualPresence?, val allowedPackages: Set<String>, val originalLauncher: String?, val waterIntervalHours: Int, val onboardingDone: Boolean)`; `interface SettingsRepository { val settings: Flow<Settings>; suspend fun update(transform: (Settings) -> Settings) }`; `class DataStoreSettingsRepository(store: DataStore<Preferences>) : SettingsRepository`; `val DEFAULT_SETTINGS` (theme PAPER, schedule 23:00/06:30, water 2, onboardingDone false, empty allowed).

- [ ] **Step 1: Failing tests** (DataStore on a temp file, `runTest`): `emptyStore_returnsDefaults`; `update_persistsAndEmits`; `manualPresence_roundTrips`; `allowedPackages_roundTrips`.
- [ ] **Step 2:** FAIL. **Step 3:** Implement with typed preference keys; manual presence stored as presence + epoch millis + zone id. **Step 4:** PASS.

**Acceptance:** all pass.

---

### Task 8: Installed apps + search

**Files:**
- Create: `data/InstalledApps.kt`, `domain/AppSearch.kt`, `AppSearchTest.kt`

**Interfaces:**
- Produces: `class InstalledApps(context: Context) { fun launchable(): List<AppEntry>; fun launchers(): Set<String>; fun essentials(): SleepEssentials; fun smsPackages(): Set<String> }` (essentials/sms via `ACTION_DIAL`, `AlarmClock.ACTION_SHOW_ALARMS`, `ACTION_SENDTO smsto:` resolution; excludes own package); `object AppSearch { fun filter(apps: List<AppEntry>, query: String): List<AppEntry> }`.

- [ ] **Step 1: Failing tests** (`AppSearch` only; `InstalledApps` verified on emulator): `emptyQuery_returnsAll`; `caseInsensitive`; `diacriticsFolded_cafeMatchesCafé`; `regexCharsAreLiteral_parenAndStar` (no exception); `duplicateLabels_bothKeptStableOrder`; `noMatch_empty` (Review Focus 5).
- [ ] **Step 2:** FAIL. **Step 3:** Implement using `java.text.Normalizer` NFD and `contains`. **Step 4:** PASS.
- [ ] **Step 5:** Emulator check: temporary debug log of `launchable().size` > 0 and own package excluded (remove log afterwards).

**Acceptance:** tests pass; emulator returns the app list.

---

### Task 9: Dot-matrix clock

**Files:**
- Create: `ui/home/DotMatrix.kt`, `DotMatrixTest.kt`

**Interfaces:**
- Produces: `object DotFont { const val W = 5; const val H = 7; fun glyph(c: Char): List<String> }` (7 rows of 5 chars, `#`/`.`, for `0-9` and `:`); `@Composable fun DotMatrixText(text: String, dotSize: Dp, modifier: Modifier = Modifier)` drawing filled circles in `LocalPalette.ink`, unlit dots omitted.

- [ ] **Step 1: Failing tests:** `everyDigitGlyphIs7x5`; `colonGlyphIs7x5`; `unknownCharIsBlank`; `digitsAreDistinct` (all ten glyphs unique).
- [ ] **Step 2:** FAIL. **Step 3:** Implement. **Step 4:** PASS.

**Acceptance:** tests pass. Visual check in Task 10.

---

### Task 10: Home screen, All Apps, mode wiring

**Files:**
- Create: `ui/home/HomeViewModel.kt`, `HomeScreen.kt`, `ui/apps/AllAppsScreen.kt`; Modify: `MainActivity.kt`
- Test: `HomeViewModelTest.kt`

**Interfaces:**
- Consumes: Tasks 2–8.
- Produces: `data class HomeUiState(val now: ZonedDateTime, val focus: FocusState, val presence: Presence, val visibleApps: List<AppEntry>, val theme: AppTheme, val name: String)`; `class HomeViewModel(settings: SettingsRepository, installed: InstalledApps, clock: Clock)` with `val state: StateFlow<HomeUiState>`, `fun requestNormal()`, `fun cancelCountdown()`, `fun returnToSimple()`, `fun togglePresence()`, `fun onHomePressed(): HomeAction`.

- [ ] **Step 1: Failing tests** (fake settings + fake clock): `initialFocusIsSimple`; `requestNormal_thenAdvance10s_becomesNormal`; `togglePresence_setsManualOverride_andFlipsVisibleApps`; `sleepPresence_showsOnlyEssentials`; `onHomePressed_inNormal_withOriginal_returnsForward`.
- [ ] **Step 2:** FAIL. **Step 3:** Implement ViewModel; clock ticks each second. UI: horizontal pager (page 1 + empty placeholder page 2 with page dots), centered `DotMatrixText` time (`HH:mm`), date `EEE, d MMM` uppercase, dock (Phone, WhatsApp, UPI, Camera: first installed match per role, plain icons from app icons rendered in grayscale off; text labels), `ALL APPS →`, `SIMPLE / NORMAL` outlined pill (active side filled), `AWAKE / SLEEP` pill. Countdown shows `NORMAL IN 10…` with a CANCEL text button. All Apps: plain text list, search field at top, tap launches via `ACTION_MAIN` component intent. `MainActivity.onNewIntent` (HOME category) **and `onResume`** call `viewModel.onHomePressed()`; on `FORWARD_TO_ORIGINAL` the activity starts the original launcher's main activity and does not render DumbBo UI. While focus is Normal, post an ongoing notification (channel "Mode") with action "Back to Simple" that calls `returnToSimple()` via a `BroadcastReceiver`; cancel it when Simple resumes. Add `HomeViewModelTest.normal_ignoresSleep_visibleAppsAreAll` and `HomeViewModelTest.returnToSimple_viaReceiver_clearsNormal`.
- [ ] **Step 4:** Unit tests PASS. **Step 5:** Install on emulator, screenshot with `adb exec-out screencap -p`, check against the mockup (Paper). Confirm: hidden app absent from list but `adb shell am start -a android.intent.action.VIEW -d https://example.com` still opens the browser.

**Acceptance:** tests pass; emulator screenshot matches mockup layout (clock, date, dock, ALL APPS, pill); links open hidden apps; in Normal, pressing Home shows the original launcher (not DumbBo) and the "Back to Simple" notification returns to Simple.

---

### Task 11: Settings screen

**Files:**
- Create: `ui/settings/SettingsScreen.kt`

**Interfaces:**
- Consumes: `SettingsRepository.update`, `InstalledApps.launchable()/launchers()`.
- Produces: screen reachable by long-press on the clock (my call; keeps the home screen clean).

- [ ] **Step 1:** Build sections: Theme (Paper/AMOLED), Allowed apps (checklist of all launchable apps, defaults pre-ticked, SMS apps excluded), Sleep schedule (bedtime/wake time pickers), Original launcher (list from `launchers()` minus self, plus "none"), Water interval (stored only), Name.
- [ ] **Step 2:** Emulator: toggle AMOLED → UI turns black/white; untick an app → it disappears from All Apps; set bedtime to 1 minute ahead → Sleep activates and list shrinks to Alarm/Phone.

**Acceptance:** each setting persists across app restart (`adb shell am force-stop com.dumbbo.launcher` then reopen).

---

### Task 12: Onboarding and permission walkthrough

**Files:**
- Create: `ui/onboarding/PermissionSteps.kt`, `OnboardingScreen.kt`, `PermissionStepsTest.kt`

**Interfaces:**
- Produces: `enum class PermissionStep { HOME_ROLE, NOTIFICATIONS }`; `object PermissionPlan { fun remaining(granted: Set<PermissionStep>): List<PermissionStep> }` (later milestones append steps). Onboarding writes `name`, `schedule`, `waterIntervalHours`, `allowedPackages` (from `DefaultAllowed.match`) and `onboardingDone = true`.

- [ ] **Step 1: Failing tests:** `remaining_allGranted_empty`; `remaining_noneGranted_homeRoleFirst`; `remaining_skipsGranted`.
- [ ] **Step 2:** FAIL. **Step 3:** Implement. Screens, one question each: name → wake → bedtime → water interval → confirm apps → permissions (each with plain explanation and a button opening the right system screen; Home role via `RoleManager.createRequestRoleIntent(ROLE_HOME)`). **Step 4:** PASS.
- [ ] **Step 5:** Fresh install on emulator: onboarding appears, completes, lands on home; relaunch skips onboarding.

**Acceptance:** tests pass; first-run flow works end to end.

---

### Task 13: Milestone 1 verification and APK

**Files:**
- Create: `docs/testing/m1-checklist.md`; output `dist/DumbBo-m1.apk`

- [ ] **Step 1:** `./gradlew clean testDebugUnitTest assembleDebug` → all tests PASS, record the counts.
- [ ] **Step 2:** Copy APK to `dist/DumbBo-m1.apk`. Install on emulator, run the checklist (below), note results.
- [ ] **Step 3:** Write `docs/testing/m1-checklist.md` for the owner's phone: install via `adb install` or file transfer; set DumbBo as Home; onboarding; hide/show apps; Simple→Normal 10 s countdown + cancel; Home in Normal opens original launcher; Sleep toggle; both themes; a link from WhatsApp opens a hidden app.
- [ ] **Step 4:** Follow superpowers:verification-before-completion: state only what the commands showed. Stop and hand the APK to the owner. Do not commit.

**Acceptance:** tests green with evidence; APK present; checklist written; assistant stops for owner testing.

---

## Later milestones (outline; expanded to full TDD detail when started)

**M2 Notification filter**
- `NotificationFilterService` (NotificationListenerService) clears non-allowed notifications in Simple; pure `NotificationPolicy.shouldKeep(pkg, text, sender, mode, presence)` tested first.
- `OtpBankDetector` (sender-ID + keyword rules, owner-editable) tested with sample SMS strings.
- Sleep tightening (Alarm/Phone/OTP only); permission step NOTIFICATION_ACCESS.
- Acceptance: emulator `adb shell cmd notification post` from a blocked package is cleared, allowed package kept.

**M3 Dashboard and steps**
- Timeline composable + pure `TimelineGeometry` (sleep hatch, elapsed, NOW). Step dots (12) from `StepRepository` over Health Connect; permission step HEALTH_CONNECT. Habit and cassette placeholders.

**M4 Walkman**
- `MediaSessionRepository` (MediaSessionManager with listener component), pure `ReelAnimation` state (spin only when playing), Page 2 UI, controls (−15 s, prev, play/pause, next, +15 s), mini cassette tap → Page 2.

**M5 Habits**
- Room entities, pure `StreakCalculator` and `MonthGrid`, editor UI, optional reminders via exact alarms.

**M6 Mood and water**
- `MoodWord` table with hidden mood/energy values, pure `MoodAggregator` (daily mean, weekly = mean of days, monthly = mean of days), hourly scheduler in waking hours, simple/test check-in UI, gentle-support rule; Pikachu popup + notification fallback + 10 min snooze; battery-exemption permission step.

**M7 Moments**
- Supabase project (owner creates account/keys; keys never committed), anonymous auth, invite code/link and deep link, friend list, camera capture, 1 h expiring signed URLs + scheduled cleanup, Page 3 UI.

## Self-review

- Spec coverage for M1: modes (T3–T5, T10), allowed apps/hidden-not-blocked (T6, T10), themes/style (T2), clock/dock/pills/page dots (T9–T10), onboarding + permissions (T12), settings (T11), APK + stop (T13). Spec items intentionally deferred are listed in the outline above (steps, timeline, habits, cassette, Walkman, notifications, mood, water, Moments).
- Names consistent: `FocusState`, `FocusMode`, `Presence`, `SleepEssentials`, `HomeAction`, `Settings` used identically across tasks.
- Known approximation: `FocusState` is persisted only as Simple/Normal; countdown is never restored (Task 4).
