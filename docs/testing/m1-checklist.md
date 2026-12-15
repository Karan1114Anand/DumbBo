# DumbBo Milestone 1: phone test checklist

APK: `dist/DumbBo-m1.apk` (debug build, Tasks 0 to 12). Unit tests: 119 passing, 0 failing. **Nothing below has been run on a real screen by the assistant yet**, except a first look at the home screen on the OnePlus CPH2717 (Android 16) before onboarding existed.

## Install
- With USB debugging: `adb install -r dist/DumbBo-m1.apk`, then `adb shell am start -n com.dumbbo.launcher/com.dumbbo.MainActivity`.
- Without: copy the APK to the phone, open it, allow "install unknown apps" for that file manager.
- DumbBo has no app-drawer icon. Open it by becoming the Home app (step 2), or by the adb command above.
- Remove it any time: Settings > Apps > DumbBo > Uninstall, or `adb uninstall com.dumbbo.launcher`.

## Checks (tick each; note anything odd)

1. **Onboarding** (first launch): name is required; wake, bedtime, water interval steppers work and fit the screen; allowed-apps list is pre-ticked with your phone's real apps and shows no SMS app; quitting halfway and reopening restarts onboarding.
2. **Home permission**: "Make DumbBo your Home app" opens the system chooser; after choosing, the Home button opens DumbBo. Skipping also works.
3. **Notifications permission**: allow it. Then also try denying it once on a second run (clear app data) and confirm the app still works and the step explains the consequence.
4. **Home screen look**: dot-matrix clock and date, dock, ALL APPS, SIMPLE/NORMAL and AWAKE/SLEEP pills, two page dots. Compare against the mockup. Is the text monospace? Is the "0" readable? Does anything clip?
5. **Simple + Awake**: only your allowed apps in ALL APPS and in search. Tap one, it opens.
6. **Hidden, not blocked**: open a link from another app (for example a web link in WhatsApp) and confirm it opens in a hidden app, such as a browser you did not allow.
7. **Awake / Sleep**: toggle manually; in Sleep only Phone and the alarm clock appear. Set bedtime one minute ahead in Settings and watch it switch by itself. Set bedtime equal to wake and confirm the note appears.
8. **Normal mode**: tap NORMAL, a 10 second countdown shows, CANCEL works. Let it finish: with an original launcher chosen in Settings, Home now opens that launcher and a "Back to Simple" notification appears; tapping it returns you to Simple. Every app is visible in Normal.
9. **No lock-out**: in Normal with notifications blocked (Settings > Apps > DumbBo > Notifications off), Home must keep you on DumbBo with the SIMPLE switch visible.
10. **Settings** (long-press the clock): theme toggle (Paper/AMOLED) changes at once; allowed apps tick/untick; schedule steppers; original launcher choice including NONE; water interval; name. Force-stop the app and reopen: everything persisted.
11. **Taps**: do buttons show any ripple or colour flash? There should be none.
12. **Narrow/large text**: try Settings > Display > font size large; nothing should be cut off.

## Known gaps (not bugs in this milestone)
- No timeline, step dots, habits or cassette yet (milestones 3 to 5). Page 2 is empty until the Walkman.
- No notification filtering yet (milestone 2).
- Original-launcher choices are shown as package names.
- If the app is force-stopped while in Normal, it comes back in Simple.
