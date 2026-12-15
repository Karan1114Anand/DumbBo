# DumbBo — Product Requirements & Design

Status: DRAFT for approval. Items marked **[my call]** were decided by the assistant, not the owner, and are open to change.

## 1. Intent

An Android launcher (Kotlin, Jetpack Compose) that turns the owner's phone into a purpose-only phone: calm, monochrome, and focused on a short list of useful apps, with gentle wellbeing features (steps, habits, mood log, water reminders) and a small private "moments" feature for sharing a photo with friends for one hour.

The owner wants fewer distractions without being locked out of their own phone. Everything is built for one person's daily use, sideloaded, not published.

## 2. Goals / Non-goals / Anti-goals

**Goals**
- Simple mode shows only allowed apps in UI and search; everything else is hidden, not blocked.
- Calm, fast, offline-first daily dashboard.
- Mood, habits and steps tracked with no cloud dependency.
- An installable APK after each milestone.

**Non-goals**
- Not a security/kiosk product (no device-owner, no lock-task). Not on the Play Store.
- Not a medical or diagnostic tool.
- No Accessibility services.
- iOS and tablets out of scope.

**Anti-goals** (failure even if it "works")
- Locking the owner out of the phone or of Normal mode.
- Any data leaving the phone except Moments photos (opt-in, expiring).
- Colour, gradients or shadows in the UI, other than images and the Pikachu character **[my call]**.

## 3. Platform & constraints

- Kotlin + Jetpack Compose, single Gradle module **[my call]**. minSdk 35 (Android 15), targetSdk/compileSdk = newest stable at setup time (verify when installing the SDK). Owner said "two versions older than latest, up to latest".
- Local data: Room (SQLite). Background work: WorkManager plus exact alarms where timing matters.
- Steps: Health Connect. Spotify: MediaSessionManager via notification-listener access. No Accessibility.
- Environment today: only `adb` is installed. Needs a project-local Android SDK, JDK 21 (installed Java 25 is unsupported by Android Gradle Plugin), and Gradle wrapper. Phone model not yet known (owner: "an Android"); brand matters only for battery-optimisation steps.
- Git: owner is sole contributor. **The assistant never commits or pushes.** Work stays uncommitted for the owner to commit.

## 4. Approaches considered

1. **A. Soft-enforcement launcher (chosen [my call], owner did not object).** Default Home app; hides non-allowed apps from our UI and search; notification listener clears non-allowed notifications. Limit: a blocked app's banner can flash briefly; the owner could bypass via system settings. Matches "hidden, not blocked".
2. **B. Device-owner kiosk.** True blocking, but needs adb provisioning, breaks "links can open them", risky escape hatch, fragile across OEMs. Rejected.
3. **C. A now, B later.** Rejected; speculative.

Moments backend: **Supabase** (free tier, signed URLs that expire in 3600 s, row-level security, scheduled cleanup) over Firebase **[my call]**. Owner chose "small cloud backend".

## 5. Modes

Two independent axes → four combinations.

**Simple / Normal**
- Simple: UI and search show only allowed apps. Links/intents can still open hidden apps.
- Normal: entered via SIMPLE/NORMAL switch after a **10 s countdown** (cancelable). Home button launches the owner's original launcher (chosen in settings; we are the default Home and forward the intent). A one-tap control on the home screen / persistent notification returns to Simple.

**Awake / Sleep**
- Awake: all allowed apps.
- Sleep: only Alarm and Phone (calls) reachable; notification filter tightens to match.
- Switch: manual toggle (beside SIMPLE/NORMAL) **and** schedule (bedtime / wake time). A manual switch holds until the next scheduled change **[my call]**.
- Sleep overrides Simple's app list; Normal's 10 s exit still works from Sleep so the owner cannot be locked out **[my call]**.
- "Waking hours" = wake → bedtime window. Mood check-ins and water reminders only run inside it.

## 6. Allowed apps (editable in settings)
Phone, Contacts, WhatsApp, UPI apps, VITN, Vitals, Camera, Gallery, Spotify, Google Fit, browser, torch, alarm, calculator, file manager, Maps. SMS stays off the UI.

## 7. Notifications (Simple mode)
Allowed apps' notifications, plus OTP and bank SMS (detected by sender/pattern on the SMS app's notifications). All else cleared by a NotificationListenerService. Sleep mode: only Alarm and Phone, plus OTP/bank SMS **[my call: keep OTP in Sleep]**.

## 8. Screens

Visual reference: `Gemini_Generated_Image_5tf88w5tf88w5tf8.png` (layout only; ignore typos). Four phones: Page 1 and Page 2 in Paper and in AMOLED.

**Page 1 (home):** dot-matrix clock, date, day timeline with NOW marker, 12 step dots with "STEPS: n / 10,000", HABITS list (dots + streak, "+" to add), mini cassette (tap opens Page 2), dock (Phone, WhatsApp, UPI, Camera), "ALL APPS →" (plain text list), SIMPLE/NORMAL pill, page dots.
- Timeline content **[my call]**: 24 h bar; hatched = sleep window, solid = elapsed waking time, outlined = remaining; dots above mark habit reminders and check-ins; NOW marker.
- Add Awake/Sleep toggle next to SIMPLE/NORMAL.

**Page 2 (swipe): Walkman.** Reels spin only while playing; album art, title, artist/show, progress bar, −15 s, previous, play/pause, next, +15 s; steps row beneath. Spotify music and podcasts via MediaSession.

**Page 3 (swipe): Moments.** Friends list, take a photo, pick friends, see friends' photos from the last hour. Available in Simple and Normal **[my call: Sleep too, receive-only quiet]**.

**Other screens:** onboarding, settings, mood check-in, mood history (daily/weekly/monthly), habit editor + monthly grid.

## 9. Features

**Habits.** Add/edit/delete, mark done, streaks, monthly grid, optional reminders.

**Mood check-in.** Hourly in waking hours.
- Words with hidden mood (−2..+2) and energy values: happy, pumped, calm, content (good); okay, bored, tired (neutral); tense, anxious, angry, sad, low, depressed (bad). Owner approved the list; editable.
- *Simple mode*: tap one word. *Test mode*: 4–5 fixed-option questions combine into one word. No typing.
- Multi-select averages the selected words **[my call]**.
- Daily score = mean of check-ins; weekly = mean of daily scores; monthly = mean of daily scores in the month (not mean of weekly) **[my call]**. Displayed as the nearest word plus a small trend.
- If "depressed"/"low" repeats for several days: one gentle, non-clinical suggestion to talk to someone **[my call, owner agreed]**.

**Water reminder.** Remind only (no counting, no goal). Every N hours (default 2) in waking hours: an original line-art Pikachu with a backwards cap pops up on the home screen with "Hey {name}, drink some water", buttons "done" / "later" (10 min snooze). When not on the home screen: quiet notification; popup shows on next home visit. Pikachu is an original homage, not official art; coloured (an image) **[my call]**.

**Onboarding.** Name/nickname, wake time, bedtime, water interval, confirm allowed apps, guided permission walkthrough (one permission per screen, plain explanation). Also generates the owner's friend code for Moments.

**Moments (Milestone 7).** Anonymous account on Supabase; each user gets a code/link; friends connect via it. Photo is sent to chosen friends and expires after 1 hour (server-enforced signed URL + scheduled delete). Requires camera and network only. This is the sole feature where data leaves the phone.

## 10. Style
Black and white; only images in colour. Themes: Paper and AMOLED. Monospace, thin outlines, no gradients or shadows. Dot-matrix clock.

## 11. Permissions (guided)
Default Home role, notification access, Health Connect read steps, post notifications, exact alarms, battery-optimisation exemption (OEM-specific steps), camera (Moments), usage of queries for installed apps. No Accessibility. No overlay permission (popup lives in the launcher).

## 12. Milestones (APK after each; assistant stops for owner testing; owner commits)
1. Launcher, app list, search, Simple/Normal, Awake/Sleep, onboarding, themes.
2. Notification filter.
3. Dashboard, timeline, Health Connect steps.
4. Walkman.
5. Habits.
6. Mood check-ins and water reminder (Pikachu). **[my call: placement]**
7. Moments (backend).

## 13. Testing
TDD for logic: mode/schedule resolution, app filtering, OTP/bank detection, mood averages, streaks, timeline geometry. Compose previews/screenshots for UI; emulator and owner's phone for system integration. Verify before each "done".

## 14. Open items for the builder
- Which original launcher, Spotify package variants, and UPI app list on the owner's phone.
- Exact bank/OTP SMS patterns (start with sender-ID and keyword rules, owner-editable).
- Supabase project creation is an owner action (account, keys never committed).
