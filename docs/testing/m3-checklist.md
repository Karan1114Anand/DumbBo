# Milestone 3 phone checklist: timeline and steps

APK: `dist/DumbBo-m3.apk` (already installed over M1 on your phone; nothing else changed on the phone).
Tick each line. Write down anything odd, with the step number.

1. **Cream background.** Open DumbBo from the app drawer. Home is cream (Paper theme), never a black flash. If you have a fresh install, onboarding is cream too. (AMOLED users may see a brief cream flash at cold start; tell me if it bothers you.)
2. **Timeline bar.** Under the date there is a bar. Hatched = sleep hours, solid black = waking time already gone, empty outline = waking time left. A `NOW` pill sits under the current time. Compare it with the clock and with your Settings bedtime/wake.
3. **NOW readable.** The NOW tick is visible both when it sits on the solid part and on the empty part.
4. **Steps line says `STEPS: TAP TO ALLOW`.** Tap it. The Health Connect permission screen opens. Allow "Steps".
5. **Count appears.** The line becomes `STEPS: n / 10,000` and dots fill (12 dots, one per ~833 steps at the default goal). Compare n with Google Fit or your phone's own step counter. If it stays 0 while your phone counts steps, your step app is not writing to Health Connect (open Health Connect, App permissions / Data and access, and check which app provides Steps). Tell me what you see.
6. **Live update.** Walk 30 steps, wait up to one minute, return to Home: count and dots go up.
7. **Step goal.** Long-press the clock, open Settings, find STEP GOAL, press + and -. It moves in steps of 500 between 1,000 and 50,000. Back on Home, the dots and the `/ goal` number follow.
8. **Revoked permission.** In system Settings, remove DumbBo's Steps permission in Health Connect. Home still works and shows `STEPS: TAP TO ALLOW` again after a minute or when you come back.
9. **Privacy screen.** (Optional) In Health Connect, open DumbBo's permission page and tap its privacy policy link. A plain screen says DumbBo reads your steps and they stay on the phone, with BACK.
10. **Onboarding step.** (Needs a fresh install or cleared data, so only if you are fine resetting DumbBo.) The last permission step is Health Connect; Skip works.
11. **Themes.** Toggle AMOLED in Settings: timeline, dots, NOW pill all stay readable.
12. **Large font.** Phone Settings, Display, Font size: largest. Home must not clip the steps label or the NOW pill. (The NOW pill has a fixed size; tell me if "NOW" is cut off.)
13. **No lock-out.** Even with Health Connect missing or denied, ALL APPS, the mode switch and Settings still work.

Known and expected: no Walkman page content, no habits, no mini cassette yet (milestones 4 and 5).
