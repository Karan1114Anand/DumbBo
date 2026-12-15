# M6: Mood check-in, history, water reminder (Pikachu) — Plan

> Agentic workers: superpowers:subagent-driven-development, token-lean (sonnet implementers, ONE sonnet review at the end). Never commit/push. Never touch the phone. Never delete/modify outside the project. One Gradle run at a time, `nice -n 10 ./gradlew --max-workers=4 ...`.
**Goal:** hourly mood check-in (one-tap words, multi-select averages), mood history (daily/weekly/monthly), and a water reminder with the owner's Pikachu popup on Home. **Spec:** §Mood check-in, §Water reminder, §Waking hours.

## Global Constraints
- Approved word list with hidden (mood, energy) in −2..+2: good: happy (2,2), pumped (2,2→ use energy 2), calm (1,−1), content (2,0)... (implementer: define a table `MoodWord(name, mood, energy)` with sensible values: good words mood +1..+2, neutral okay/bored/tired mood 0 (energy: okay 0, bored −1, tired −2), bad tense/anxious/angry/sad/low/depressed mood −1..−2). Words editable later (not in M6). Order in UI: good, neutral, bad groups.
- Multi-select averages the selected words. Daily score = mean of check-ins; weekly = mean of daily scores; monthly = mean of daily scores in the month (NOT mean of weekly). Displayed as nearest word + small trend (up/flat/down vs previous period).
- Gentle suggestion if "depressed" or "low" is the daily-nearest word 3+ consecutive days: one non-clinical line "Been heavy lately? Maybe talk to someone you trust." shown at most once per day, dismissible.
- Check-ins and water reminders only inside waking hours (settings schedule). Interval: check-in hourly; water every `waterIntervalHours` (default 2; settings already has it).
- Pikachu = the owner's cutout `res/drawable-nodpi/pikachu.png` (coloured image, the only colour). Popup text: "Hey {name}, drink some water" (name from settings; fall back to "there"), buttons DONE / LATER (10 min snooze). When not on Home: quiet notification (channel `water`); the popup appears on the next Home visit if still pending. NOT a system overlay (no SYSTEM_ALERT_WINDOW): an in-Home Compose layer.
- Storage: own DataStore file "mood" via a pure codec (like habits). No new permissions beyond M5b's (POST_NOTIFICATIONS exists; reuse alarm scheduler pattern from M5b: inexact alarms, boot re-arm).
- Black & white UI, mono font, >= 48dp targets, nothing clips at fontScale 2.0.
## Review Focus
1. Check-in at the edge of waking hours (first at wake, none after bedtime; overnight waking window); multi-select of 0 words rejected; one check-in per hour dedupe when the user answers late.
2. Weekly/monthly math with missing days, one check-in only, month boundaries, DST.
3. Water popup pending state survives process death; DONE clears it and schedules the next; LATER snoozes 10 min; popup not shown during Sleep mode.

### Task 1: MoodWord + MoodMath (pure) — `domain/MoodWord.kt`, `domain/MoodMath.kt`, tests: word table complete (14 words, groups), average of selection, nearestWord(score), daily/weekly/monthly means (month = mean of daily means), trend, lowStreak(days) suggestion rule, empty inputs.
### Task 2: MoodStore — `domain/MoodCodec.kt` (CheckIn(epochMillis, words: List<String>) lines, percent-escaped, corrupt lines skipped), `data/MoodRepository.kt` (`MoodStore { checkIns: Flow<List<CheckIn>>; suspend add(c): Boolean; suspend prune(olderThan): Boolean }`, own DataStore "mood", atomic update, never throws), tests (round trip, corrupt, 5000 entries).
### Task 3: reminder engine for mood + water — `domain/CheckInPlanner.kt` (next hourly check-in time inside waking hours, DST-safe, overnight window; next water time; snooze +10 min but not past bedtime), `app/MoodWaterScheduler.kt` + receiver (notifications: channel `mood` "How are you feeling?" and `water`), re-arm on resume/boot/time change; pending flags in DataStore (`moodPending`, `waterPending`). Tests for planners.
### Task 4: HomeViewModel state — `HomeUiState.moodPrompt: Boolean`, `waterPopup: Boolean`, `suggestion: String?`; actions `onSubmitMood(words)`, `onWaterDone()`, `onWaterLater()`, `onDismissSuggestion()`; VM tests with fakes (virtual time).
### Task 5: UI — `ui/mood/MoodCheckInScreen.kt` (grouped word grid, multi-select toggles >= 48dp, SAVE), `ui/mood/PikachuPopup.kt` (Home layer: Pikachu image, text, DONE/LATER), entry point: a small `MOOD` text button on Page 1 header area and the notification tap; wiring in MainActivity.
### Task 6: history — `ui/mood/MoodHistoryScreen.kt`: tabs DAY / WEEK / MONTH, list of periods with nearest word + score bar (thin outline bars) + trend; the suggestion line. Reached from the check-in screen (`HISTORY`).
### Task 7: verify, APK `dist/DumbBo-m6.apk`, checklist `docs/testing/m6-checklist.md`, ONE sonnet review of the full diff, install if phone present.
