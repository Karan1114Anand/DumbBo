# DumbBo

A calm, purpose-only Android launcher. It turns your phone into a quiet, monochrome home screen that shows a short list of useful apps and a few gentle wellbeing tools. Everything else is hidden, not blocked. It is built for one person's daily use and sideloaded, not published on the Play Store.

## Download

**[Download the latest APK](https://github.com/Karan1114Anand/DumbBo/releases/download/latest/DumbBo.apk)**

Every push to `main` builds a new APK. It is published as the `latest` release with a version of `0.1.<build number>`. Each build uses the same signing key, so you can install a new one over the old one and keep your data.

1. Open the link above on your phone and download `DumbBo.apk`.
2. Allow "Install unknown apps" for your browser if Android asks.
3. Open DumbBo and follow the onboarding. Set it as your default Home app when prompted.

Requires Android 15 or newer.

## What it does

- **Simple and Normal modes.** Simple mode shows only your allowed apps, in the UI and in search. Normal mode switches after a cancelable 10-second countdown. The Home button then opens your original launcher. One tap brings you back to Simple.
- **Awake and Sleep.** Sleep mode leaves only Alarm and Phone reachable. It switches manually or on a bedtime and wake schedule.
- **Notification filter.** In Simple mode only allowed apps' notifications get through, plus OTP and bank SMS. Everything else is cleared.
- **Daily dashboard.** A step count from Health Connect and a timeline of your day.
- **Walkman.** A now-playing control for Spotify.
- **Habits.** Daily habits with progress and reminders.
- **Mood check-ins.** A short mood log with a history view, and a Pikachu popup prompt.
- **Water reminders.** Gentle nudges during your waking hours.
- **Local first.** Mood, habits and steps stay on the phone, with no cloud account.

DumbBo is not a kiosk or a security product. It does not use Accessibility services or device-owner mode, and you are never locked out of your phone or of Normal mode.

## Permissions

| Permission | Why |
|---|---|
| Notifications | Habit, mood and water reminders |
| Notification access | Filter notifications by mode |
| Health Connect (read steps) | Show your step count |
| Run at boot | Restore reminders after a restart |

## Build from source

Needs JDK 21 and the Android SDK (platform 37).

```
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Releases and versions

The workflow in `.github/workflows/` builds on every push to `main`, except for changes that only touch docs or `*.md` files. It replaces the `latest` release with the new APK. The version name is `0.1.<run number>` and the version code is the run number, so each build upgrades the one before it.

## Docs

- Design and requirements: `docs/superpowers/specs/2026-12-14-dumbbo-design.md`
- Test checklists: `docs/testing/`
