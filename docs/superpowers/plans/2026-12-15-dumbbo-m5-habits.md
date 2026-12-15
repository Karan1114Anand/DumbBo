# M5: Habits — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:subagent-driven-development. Never commit/push (owner is sole contributor); snapshots + `diff -ruN` for reviews; ONE Gradle run at a time; never touch the phone (controller does installs/screenshots); never delete or modify anything outside the project folder.

**Goal:** Page 1 shows a HABITS list (name, 7 dots for the last 7 days ending today, streak "5d", "+" to add); tap a dot row to toggle today; tap a habit name to open an editor (rename, choose weekdays, move up/down, delete with confirmation, monthly grid).
**Spec:** `docs/superpowers/specs/2026-12-14-dumbbo-design.md` (Habits: add/edit/delete, mark done, streaks, monthly grid, optional reminders; mockup `Gemini_Generated_Image_5tf88w5tf88w5tf8.png`: HABITS header with "+", rows `Study ●●●●●○○ 5d`).
**Scope ruling:** reminders and habit dots on the timeline are deferred to M5b (they need alarms/notifications); M5 = core + editor + monthly grid. Data stays on the phone.

## Global Constraints
- Style: black & white (`LocalPalette`), mono font, 1dp outlines, no gradients/shadows; tap targets >= 48dp; nothing clips at fontScale 2.0 / 280dp; habits section lives INSIDE the scrolling weight(1f) column of page 1 above the fixed mini cassette (never overlapping it).
- No new permissions; allowBackup stays false; storage = existing DataStore (Preferences), a single string key encoded by a pure codec (no new dependency). Days are `Long` epoch days from the app Clock/zone (DST-safe, via `LocalDate.toEpochDay`).
- Limits: name 1..30 chars (trimmed, control chars removed), max 12 habits; duplicate names allowed but ids unique.

## Review Focus
1. Midnight rollover while Home is open (today changes; dots shift; toggling "today" uses the new day).
2. Corrupt/old/empty stored string never crashes (falls back to empty list, keeps readable lines).
3. Names containing the codec separators (`|`, `,`, newline) round-trip.
4. Toggling twice returns to the original; toggling a future day is impossible; streak counts today if done, else yesterday-ending run (not broken until a full day is missed).
5. Delete requires confirmation; add with empty name is rejected; the 13th habit is refused with a message.

### Task 1: Habit model + HabitMath (pure)
**Files:** Create `domain/Habit.kt`, `domain/HabitMath.kt`; tests `HabitMathTest.kt`.
**Interfaces:** `data class Habit(val id: String, val name: String, val doneDays: Set<Long>)`; `object HabitMath { fun streak(h: Habit, today: Long): Int; fun lastSevenDots(h: Habit, today: Long): List<Boolean> /* oldest..today, size 7 */; fun toggle(h: Habit, day: Long, today: Long): Habit /* ignores day > today */; fun monthGrid(h: Habit, year: Int, month: Int): List<MonthCell> }` with `data class MonthCell(val dayOfMonth: Int, val done: Boolean, val isFuture: Boolean)` needing `today`: `monthGrid(h, year, month, today)`; `fun sanitizeName(raw: String): String?` (trim, drop control chars, null if empty, cut to 30).
**Tests:** streak today done=n; today not done but yesterday run counts; gap resets to 0; dots order; toggle twice identity; toggle future ignored; monthGrid sizes 28/29/30/31, leap Feb, future cells flagged; sanitizeName cases.
- [ ] tests RED → implement → GREEN.

### Task 2: HabitCodec + HabitRepository
**Files:** Create `domain/HabitCodec.kt`, `data/HabitRepository.kt`; modify `data/SettingsRepository.kt` or DumbBoApp for DataStore access (follow the existing pattern); tests `HabitCodecTest.kt`.
**Interfaces:** `object HabitCodec { fun encode(list: List<Habit>): String; fun decode(s: String?): List<Habit> }` (one line per habit, fields percent-escaped so names with separators round-trip; unknown/corrupt lines skipped); `interface HabitStore { val habits: Flow<List<Habit>>; suspend fun save(list: List<Habit>) }`; `class DataStoreHabitStore(...)`.
**Tests:** round-trip incl. `|`, `,`, newline, `%`, unicode, emoji; empty list; null/garbage/partial lines; 12 habits; large doneDays set (1000 days).
- [ ] RED → implement → GREEN.


### Task 2b (owner request: habits must be customizable): schedule + order
**Owner said:** "the habits thing should be customizable." **Ruling (cost if wrong: small model change):** customizable = name (done), which weekdays the habit applies to, and the order of habits; reminders arrive in M5b; delete/add already planned.
**Files:** modify `domain/Habit.kt`, `domain/HabitMath.kt`, `domain/HabitCodec.kt`; tests extend `HabitMathTest.kt`, `HabitCodecTest.kt`.
**Interfaces:** `Habit(id, name, doneDays, weekdays: Int = 0b1111111)` where bit 0 = Monday .. bit 6 = Sunday (`java.time.DayOfWeek.ordinal`); `HabitMath.isScheduled(h, day: Long): Boolean`; streak ignores unscheduled days (they neither add nor break), dots for unscheduled days are a third state: `enum class DotState { DONE, MISSED, OFF }` (`lastSevenDots` returns `List<DotState>`; update callers), `MonthCell` gains `scheduled: Boolean`; marking an unscheduled day done is allowed (counts as bonus, sets DONE); a habit with weekdays == 0 is rejected by the editor (at least one day). Codec: new optional 4th field `weekdays` (decimal int); old lines without it decode as all days; invalid/out-of-range -> all days.
**Tests:** streak across an unscheduled Sunday; dots OFF state; weekdays=0b0000001 Monday-only streak; codec round-trip with weekdays; old 3-field line decodes to 127; garbage weekdays -> 127.
- [ ] RED → implement → GREEN.

### Task 3: HomeViewModel habits state + actions
**Files:** modify `ui/home/HomeViewModel.kt`, `app/DumbBoApp.kt`, `MainActivity.kt` (wiring); tests extend `HomeViewModelTest.kt`.
**Interfaces:** `HomeUiState.habits: List<HabitRow>` with `HabitRow(id, name, dots: List<DotState>, streak: Int)`; add `onMoveHabit(id, delta: Int)` (reorder, clamped), `onSetHabitWeekdays(id, mask)` (rejects 0); VM `fun onToggleHabitToday(id)`, `onAddHabit(name): AddResult {Added, EmptyName, TooMany}`, `onRenameHabit(id, name)`, `onDeleteHabit(id)`, `fun habitGrid(id, year, month)`. `today` comes from the VM clock and refreshes at midnight (reuse the steps midnight logic).
**Tests:** toggle updates dots/streak; add empty rejected; 13th refused; delete removes; midnight rollover changes dots; store failure doesn't crash.
- [ ] RED → implement → GREEN.

### Task 4: HabitsSection on page 1
**Files:** create `ui/habits/HabitsSection.kt`; modify `ui/home/HomeScreen.kt` (inside the scroll column under StepsRow).
**Behavior:** header row `HABITS` left, `+` button right (>= 48dp) ; each row min 48dp: name (1 line, ellipsis) left, 7 dots (filled/outlined, like the steps dots) with a tap target covering the dots to toggle today, streak `5d` right; long-press or tap on name opens editor (`onOpenHabit(id)`); empty state: `NO HABITS YET - TAP +`. Black & white, thin outlines; `clearAndSetSemantics` per row (name, "done today"/"not done today", streak).
- [ ] build + suite green; screenshot by controller.

### Task 5: Habit editor + add dialog + monthly grid
**Files:** create `ui/habits/HabitEditorScreen.kt`; modify `MainActivity.kt` (new screen state like All Apps/Settings; Back returns; mediaOnScreen false while open).
**Behavior:** screen with name field (sanitizeName), 7 weekday toggle buttons M T W T F S S (>= 48dp, at least one must stay on), MOVE UP / MOVE DOWN buttons, month grid (7 columns, prev/next month buttons, filled/outlined/dashed-future cells, tap a past/today cell to toggle), DELETE button with an in-app confirm (`DELETE "<name>"? YES / NO`), SAVE/back. "+" opens the same screen in add mode. Add rejects empty names/13th habit with a visible message. >= 48dp targets; scrolls at large fonts.
- [ ] build + suite green; controller screenshot.

### Task 6: Verification, APK, checklist
Fresh clean build, full suite counts, manifest check, `dist/DumbBo-m5.apk`, `docs/testing/m5-checklist.md`, final whole-milestone review (opus), install on the phone (`adb install -r` only).
