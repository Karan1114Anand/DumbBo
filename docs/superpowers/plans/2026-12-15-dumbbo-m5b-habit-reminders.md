# M5b: Habit reminders + habit dots on the timeline — Plan

> Agentic workers: superpowers:subagent-driven-development, token-lean (sonnet implementers, ONE sonnet review per milestone at the end, opus never). Never commit/push. Never touch the phone. Never delete/modify outside the project. One Gradle run at a time, `nice -n 10 ./gradlew --max-workers=4 ...` (owner: CPU < 70%).

**Goal:** optional per-habit reminder time (editor), a quiet notification at that time on scheduled days if the habit is not yet done; small dots on the day timeline at each reminder time. **Spec:** design spec §habits ("optional reminders", timeline dots mark habit reminders).

## Global Constraints
- Notifications only through the existing POST_NOTIFICATIONS permission (channel `habits`, IMPORTANCE_LOW/quiet). Alarms: inexact (`AlarmManager.setAndAllowWhileIdle`) — NO SCHEDULE_EXACT_ALARM. Only new permission allowed: `RECEIVE_BOOT_COMPLETED` (re-arm after reboot). No INTERNET etc. Data stays on phone.
- Reminder never fires for habits already done today or on unscheduled weekdays; never fires outside waking hours (wake→bedtime from settings): if the chosen time is outside, fire at wake time? Ruling: allowed only inside waking hours; the editor rejects times outside.
- Black & white UI, >= 48dp targets, no clipping at fontScale 2.0.
## Review Focus
1. Reminder at 23:59 / over midnight; DST day; time zone change; device reboot; habit deleted/renamed/time cleared (alarm cancelled); two habits same time (distinct notification ids).
2. Receiver must not crash when the habit no longer exists or store read fails.
3. Done-today race: reminder checks the store at fire time.

### Task 1: model + planner + timeline dots (pure)
Files: `domain/Habit.kt` (+`reminderMinute: Int? = null`, minutes since local midnight 0..1439), `domain/HabitCodec.kt` (optional 5th field, absent/invalid -> null), `domain/ReminderPlanner.kt`, `domain/TimelineGeometry.kt` (reminder dot fractions), tests.
Interfaces: `object ReminderPlanner { fun nextTrigger(h: Habit, now: ZonedDateTime, schedule: SleepSchedule): ZonedDateTime? /* next scheduled weekday at reminderMinute inside waking hours, DST-safe; null if none */; fun shouldFire(h: Habit?, today: Long): Boolean /* exists, reminder set, scheduled today, not done */; fun insideWaking(minute: Int, s: SleepSchedule): Boolean }`; `TimelineGeometry.reminderDots(habits: List<Habit>, day: LocalDate, zone: ZoneId): List<Float> /* fractions 0..1 of the real day; only habits scheduled on that weekday with a reminder */`.
Tests: next trigger today vs tomorrow, skips unscheduled weekday, DST spring-forward/fall-back day, wake>bedtime wrap (overnight waking window), reminder 23:59, done-today -> shouldFire false, codec round trip + old lines, dots for two habits sorted/deduped.
### Task 2: scheduler + receiver + boot
Files: `app/HabitReminderScheduler.kt`, `app/HabitReminderReceiver.kt`, `app/BootReceiver.kt`, manifest (receivers, RECEIVE_BOOT_COMPLETED), `DumbBoApp` wiring; re-arm on: app start/resume, habit changes (HomeViewModel after successful writes), boot, timezone/time change (`ACTION_TIMEZONE_CHANGED`, `ACTION_TIME_CHANGED`). One alarm per habit (PendingIntent request code = stable hash of id, FLAG_IMMUTABLE), receiver reads the store fresh, posts notification "Habit: <name>" (tap opens DumbBo) if `shouldFire`, then schedules the next trigger. Wrap everything in try/catch (never crash), goAsync with timeout.
Tests: pure parts only (request-code mapping stable/unique for 12 ids, plan-diff helper `toCancel/toSchedule`).
### Task 3: editor UI + timeline dots
Files: `ui/habits/HabitEditorScreen.kt` (REMINDER row: OFF or `HH:MM`, steppers -15/+15 min and hour buttons, >= 48dp; rejects outside waking hours with a message), `ui/home/DayTimeline.kt` (+ small dots above the bar at reminder fractions, like the mockup's dots), VM `onSetHabitReminder(id, minute?)`.
Tests: stepper clamp/wrap helper, message mapping, VM set reminder ok/rejected.
### Task 4: verify, APK `dist/DumbBo-m5b.apk`, checklist `docs/testing/m5b-checklist.md`, one sonnet review of the whole diff.
