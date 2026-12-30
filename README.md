<p align="center">
  <img src="docs/branding/logo.png" alt="DumbBo logo" width="96">
</p>

<h1 align="center">DumbBo</h1>

<p align="center">
  A calm, purpose-only Android launcher and widget set.<br>
  Black and white, monospace, thin lines, light or dark. Your phone shows what you need and little else.
</p>

<p align="center">
  <a href="https://github.com/Karan1114Anand/DumbBo/releases/latest"><img alt="release" src="https://img.shields.io/github/v/release/Karan1114Anand/DumbBo?style=flat-square&color=black"></a>
  <img alt="license" src="https://img.shields.io/badge/license-MIT-black?style=flat-square">
  <img alt="platform" src="https://img.shields.io/badge/platform-Android-black?style=flat-square">
  <img alt="min android" src="https://img.shields.io/badge/Android-15%2B-black?style=flat-square">
</p>

<p align="center">
  <a href="https://github.com/Karan1114Anand/DumbBo/releases/latest"><img alt="Download APK" src="https://img.shields.io/badge/Download-APK-black?style=for-the-badge&logo=android&logoColor=white"></a>
</p>

<p align="center">
  <img src="docs/images/hero.svg" alt="DumbBo home, Walkman and Moments pages" width="100%">
</p>

> The pictures in this guide are drawings of the screens, not photographs of a phone.

---

## Contents

1. [Install](#1-install)
2. [The tour](#2-the-tour)
3. [Modes: Simple, Normal, Awake, Sleep](#3-modes)
4. [Moments: photos for a few close friends](#4-moments)
5. [Widgets](#5-widgets)
6. [Safety and privacy](#6-safety-and-privacy)
7. [Permissions](#7-permissions)
8. [Use it your way](#8-use-it-your-way)
9. [Build from source](#9-build-from-source)
10. [Roadmap](#10-roadmap)

---

## 1. Install

<p align="center"><img src="docs/images/install.svg" alt="Four install steps" width="100%"></p>

1. Open the [latest release](https://github.com/Karan1114Anand/DumbBo/releases/latest) on your phone and download the `.apk` file.
2. Check the file against the SHA-256 listed in the release notes (`sha256sum DumbBo-*.apk` on a computer, or any hash app on the phone).
3. Open the file. Android will ask you to allow installs from this source (Chrome, Files, or whichever app you used). Turn that on for that app only.
4. Install, open DumbBo and follow the setup. Choose Launcher mode or Moments only.

Every push to `main` builds a new APK, published as the `latest` release. All builds use the same signing key, so a new build installs over the old one and keeps your data.

You do not have to use DumbBo as your launcher. Pick **Moments only** during setup to keep your usual launcher and use DumbBo for widgets and Moments.

---

## 2. The tour

DumbBo has three pages. Swipe sideways to move between them.

<table>
<tr>
<td align="center" width="33%"><img src="docs/images/home.svg" alt="Home page" width="100%"><br><b>Home</b></td>
<td align="center" width="33%"><img src="docs/images/walkman.svg" alt="Walkman page" width="100%"><br><b>Walkman</b></td>
<td align="center" width="33%"><img src="docs/images/moments.svg" alt="Moments page" width="100%"><br><b>Moments</b></td>
</tr>
</table>

### Home

| Piece | What it does |
|---|---|
| **Clock and day timeline** | Clock, date and a bar for the day with a NOW marker. The fill is solid in Awake and dashed in Sleep. |
| **Step dots** | Ten dots toward your goal (10,000 by default), read from Health Connect. |
| **Mood and photo boxes** | A mood face that fades as your mood drops, and a rotating photo of your choice. The photo frame follows the picture's shape, portrait or landscape. |
| **Icon row** | Habits, the Walkman, Moments and Google search, one tap each. |
| **Habits** | Daily habits with dots, streaks, and optional reminders that also show on the timeline. Open them from the icon row. |
| **All apps** | Swipe up (or tap ALL APPS) for a plain text list. In Simple mode it shows only the apps you allowed. |
| **Mode pills** | Switch Simple/Normal and Awake/Sleep. |
| **Dock** | Phone, WhatsApp, your chosen payment app, and the camera. Press and hold one and drag it onto another to swap their places. |

Choose the **Light** or **Dark** theme in Settings.

### Walkman

A pocket cassette player for Spotify. The album art is printed on the cassette behind the door, with the reels turning through it. Play, pause, skip, jump 15 seconds, and **drag the progress bar to any point in the song**. Tap the cassette to open Spotify.

### Mood and water

A short mood check-in with 13 mood words and a history view. A Pikachu popup asks gently. Water reminders arrive only in your waking hours. Everything stays on the phone.

---

## 3. Modes

<p align="center"><img src="docs/images/modes.svg" alt="Simple, Normal, Awake and Sleep" width="100%"></p>

- **Simple** shows only your allowed apps, in the app list and in search. Other apps are hidden, never disabled or blocked.
- **Normal** starts after a 10-second countdown you can cancel. DumbBo stays on screen and lists every app. One tap returns you to Simple.
- **Awake / Sleep** is about the time of day. Sleep leaves only Alarm and Phone reachable.
- A bedtime and wake schedule switches Awake and Sleep for you, but you can switch by hand at any hour. Your choice holds until the next scheduled change.

---

## 4. Moments

A quiet "here is what I am doing right now" for a few close friends. A **Moment** is two photos: a selfie and a rear-camera shot, sent together.

<p align="center"><img src="docs/images/moments-flow.svg" alt="How a Moment travels" width="100%"></p>

**Post a Moment.** Open the Moments page, press POST, and the app takes the selfie and then the rear photo about a second apart. Check the preview, pick who sees it, and send. You can post any time. An optional daily nudge picks one random moment in your waking day to remind you. It can be switched off.

**Look back.** Small previews show each friend's Moment, and VIEW next to "Your last" opens the newest one you sent. A preview does not count as seen.

**Add friends.** Sign in, search for someone by their exact username, email or phone number, and send a request. They become your friend when they accept. You can have up to 25 friends, make groups with them, and hide yourself from search. There is no contact upload.

**Choose the audience.** All friends, a Close list, one saved Custom list, or a group.

**Life of a Moment.**
- It stays for 24 hours after a friend sees it.
- A newer Moment replaces it for friends who already saw the old one.
- A Moment a friend has not seen stays for up to 7 days.
- **Unsend** removes it from everyone or from the friends you pick.

**Moments only mode.** Do not want a different launcher? Choose Moments only. DumbBo then has no Home role, no modes and no launcher features. You get the Moments app and the widgets, nothing else.

**Server setup.** Moments needs a small free Supabase project. The steps are in [`supabase/README.md`](supabase/README.md). Without it, the rest of DumbBo works as normal and Moments stays off.

---

## 5. Widgets

<p align="center"><img src="docs/images/widgets.svg" alt="Available widgets" width="100%"></p>

Add them from your launcher's widget picker, whether or not DumbBo is your launcher. They share DumbBo's look and theme.

| Widget | Shows |
|---|---|
| Clock + timeline | Time, date and the day bar, with habit reminder dots |
| Steps | Step dots and `STEPS: x / 10,000` |
| Mood | Your latest mood face |
| Photo | The rotating photo box |
| Walkman | The cassette with the current track. Tap to open Spotify |
| Moments | An instant camera with your friends' latest polaroid. Tap to open Moments |

Widgets are redrawn from data on the phone. They update when DumbBo opens and on a gentle schedule, so a minute or a song can lag a little.

---

## 6. Safety and privacy

<p align="center"><img src="docs/images/safety.svg" alt="What stays on the phone and what leaves" width="100%"></p>

- **Local first.** Habits, mood, steps, settings and your allowed list stay on the phone.
- **Moments are end-to-end encrypted.** Each photo is locked on your phone with a fresh key (AES-256-GCM). That key is wrapped separately for every chosen friend using their public key (X25519). The server stores unreadable bytes and never holds a key. Your private key lives in the Android Keystore.
- **Photos are cleaned.** Location and other EXIF data are stripped, and images are resized before sending.
- **Least privilege.** No Accessibility service, no device-owner mode, no location, no contacts, no call or SMS access. The camera runs only while you are taking a Moment.
- **Hidden, not blocked.** DumbBo never disables an app. If you remove DumbBo, everything returns to normal.
- **You are never locked out.** Normal mode and your phone's Home stay reachable.
- **Not a security product.** DumbBo is a habit tool for people who want fewer distractions. It does not stop a determined person from opening an app.

- **Accounts.** Moments needs a sign-in (email or Google). The server keeps your username, name, email, phone (if you add it), friends and groups. Passwords are stored by Supabase Auth only as a bcrypt hash.
- **Usage counts.** DumbBo reports a random install id, the app version and how many Moments were sent and received each day, even when signed out. No names or content.

Known limit: after you unsend a Moment, the server's cache can keep serving the *encrypted* file for up to about an hour. Nobody can read it without a friend's key.

---

## 7. Permissions

DumbBo asks only when a feature needs it. Every one can be refused, and the feature that needs it simply stays off.

| Permission | Why |
|---|---|
| Notifications | Habit, mood, water and Moments reminders |
| Health Connect (read steps) | The step count and step dots |
| Camera | Taking a Moment |
| Internet | Moments only |
| Run at boot | Re-arm reminders after a restart |
| Default Home app (optional) | Only if you use DumbBo as your launcher |

---

## 8. Use it your way

| If you want | Choose |
|---|---|
| A full calm launcher | Launcher mode and set DumbBo as Home |
| Keep your launcher, add widgets and Moments | **Moments only** mode, then add widgets |
| Only a few widgets | Skip the Home prompt and place the widgets you like |

You can switch mode later in Settings.

---

## 9. Build from source

Needs JDK 21 and the Android SDK (platform 37).

```
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

To enable Moments in your own build, add your Supabase details to `local.properties` (never commit this file):

```
SUPABASE_URL=https://<your-project>.supabase.co
SUPABASE_ANON_KEY=<your publishable key>
```

For GitHub builds, add the same two values as repository secrets named `SUPABASE_URL` and `SUPABASE_ANON_KEY`.

Run the unit tests with `./gradlew testDebugUnitTest`.

Release builds are signed with the key in the `CI_KEYSTORE` environment variable (see `app/build.gradle.kts`). The key is not in the repository.

**Releases.** The workflow in `.github/workflows/` builds on every push to `main` except docs-only changes, and replaces the `latest` release. The version is `0.1.<run number>`, so each build upgrades the one before.

---

## 10. Roadmap

- **Notification filter (planned).** In Simple mode, let through only allowed apps, OTP and bank messages. Not built yet. When it ships, onboarding will say so and ask for notification access.
- Smaller items are tracked in the design notes.

## Docs

- Test checklists for each feature: `docs/testing/`
- Moments server setup: `supabase/README.md`

---

## Tech stack

Kotlin, Jetpack Compose (Material 3), DataStore, WorkManager, CameraX, Health Connect, Supabase (Moments storage only). Min SDK 35, target SDK 37.

## Project structure

```
app/src/main/java/com/dumbbo/
  app/      receivers, schedulers, notification listener
  data/     stores, repositories, Moments backend client
  domain/   plain Kotlin logic (modes, habits, mood, crypto)
  ui/       Compose screens and widgets
docs/       screen drawings, branding, test checklists
supabase/   schema and setup for the Moments backend
```

## Security

See [SECURITY.md](SECURITY.md) for how to report a problem. The Supabase key used by the app is the public anon key, protected by row-level rules in `supabase/schema.sql`.

## License

MIT, see [LICENSE](LICENSE).
