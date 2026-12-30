# Nodkin: build plan

## Context

Nodkin is a private Android nap tracker for one parent on one phone: nap log, timer, day calendar, next-nap estimate, and an alert 15 minutes before. It replaces the paid prediction part of Huckleberry with an original design. The main risks are a missed alert and a prediction that looks more certain than it is.

This file will be committed as `docs/plan.md`, so it leaves out the birth date and all real sleep records.

**Approving this plan authorizes:** installing the build tools, creating the private repo, and building stage 1. I stop after stage 1 for your feedback.

## Already checked

- **GitHub:** signed in as `aannapureddy`, with permission to create repos. `aannapureddy/nodkin` doesn't exist yet.
- **Export:** found in Downloads. I ran your prediction and import rules on it in a throwaway script, and every count, prediction and error figure I checked matched your expected values. Undo, repeat import and midnight display still need the app.
- **This workspace:** an empty git repo with no remote. It becomes the `nodkin` repo.
- **This Mac:** no Java or Android tools.

## Needs your decision: changes I suggest to the prompt

Approving accepts all of these. Tell me any you don't want.

| # | Issue | Suggested change |
|---|---|---|
| 1 | **An acceptance test conflicts with the rules.** Moving the wake time from 10:00 to 10:20 after the 25-minute nap makes that nap 45 minutes, so the short-nap rule stops applying. The alert moves 34 minutes (11:51 to 12:25), not 20. | Run the 20-minute test on the case before it (12:20 to 12:40), where it holds. Add the 34-minute case as its own test. |
| 2 | "Remove the birth date" doesn't cover everything private. The prompt's test section also lists real sleep times. | Keep those expected values and the birth date in ignored `private-fixtures/`. `docs/requirements.md` says where they live. |
| 3 | The "still going?" question at 4 hours would also interrupt normal night sleep. | Ask at 4 hours for naps only, and at 14 hours for nights. Since 0.19.0 any sleep begun between 8 PM and 5:59 AM counts as one here. |
| 4 | "Alert once immediately" could repeat after every edit. | At most one immediate alert per waking. An import never triggers one. |
| 5 | "Hold back" during quiet hours could mean delay or drop. | Drop it, since a late nap alert is no use. Home still shows the estimate. Quiet hours start off. |
| 6 | With a bedtime set, the "before bedtime" group never affects a nap estimate, because rule 9 shows bedtime instead. | Use it only to keep those periods out of the other groups. |
| 7 | The range of 15 minutes either side can look like a promise. | Keep it, and have Reports show how often naps really began inside it. Since 0.13.0 its width comes from that record. |
| 8 | Alerts influence when naps start, so live accuracy will look better than it is. | Say so in one line in Reports. |
| 9 | Imported sleeps may overlap ones already logged in Nodkin. The prompt only covers overlaps inside the file. | Keep Nodkin's record by default, list the clash and let the parent choose. |
| 10 | Backup arrives in stage 5, after weeks of real use. | Move JSON backup and restore to stage 2. CSV export stays in stage 5. |
| 11 | Before 06:00, "up for the day" gives no estimate. | Add the "Up for the day" button you chose. Without a tap, the rules are unchanged. |

## Assumptions

- **Phone:** a Pixel; model and Android version still to confirm. Minimum is Android 13 (API 33), where both the notification permission and the install-time exact-alarm permission exist. **Please send the model and version before stage 4.**
- **Manual wake window:** one value for all naps in version 1.
- **Short-nap rule:** applies to the last sleep whatever its label. This is how the check above matched.
- **Day or night:** judged in the time zone where the sleep was recorded.

## Architecture

Two modules, so the logic can be tested without a phone:

```
core/   pure Kotlin: no Android, no database
        predict/  WakeWindows.kt (the one config file), Predictor, DayPlanner
        sleep/    SleepRules (overlaps, one running, end after start), DaySplitter
        huckleberry/  CsvReader, ImportPlanner (preview, duplicates, problems)
        report/   ReportMath
app/    data/     Room database, repository, backup
        alerts/   AlertScheduler, receivers, TimerNotification
        ui/       theme, home, timer, calendar, reports, settings, setup
        widget/   stage 6
docs/   plan.md, requirements.md, phone-tests.md
private-fixtures/   ignored: real export, birth date, expected values
```

**One path for every change.** Start, stop, add, edit, delete, import and restore all go through `SleepRepository`: validate, save in one transaction, recalculate, then replace the single alarm. That prevents stale or duplicate alerts.

### Data

| Table | Fields |
|---|---|
| Baby | name, birth date, due date?, born before 37 weeks?, usual wake?, usual bedtime? |
| Sleep | UUID, start and end (UTC), time zone for each, type, place, mood, notes, up-for-the-day flag, import id?, created, updated |
| Import | id, time, count (for undo) |
| Prediction log | waking it belongs to, time made, predicted start, age-only start, actual start, inputs, whether an alert was sent |
| Settings | lead time, alerts on/off, quiet hours, manual window, daytime hours, short-nap factor, clock format |

### Libraries

Versions are from the official release pages, read December 28, 2026. I'll recheck each when adding it.

| Library | Why |
|---|---|
| Android Gradle Plugin 9.5.3, JDK 17 | Newest version on the main release page |
| Kotlin 2.4.21 | 2.5.0 is weeks old; I'll move once the Room code generator is confirmed on it |
| Compose BOM 2026.12.00, Material 3 | Interface |
| Room 2.8.5 | Database, with tested migrations |
| DataStore 1.3.0 | Settings |
| Navigation 3 1.2.2 | The older Navigation library is in maintenance mode |
| kotlinx.serialization | JSON backup |
| Glance 1.2.0 | Widget, stage 6 only |

No dependency-injection, chart or CSV library: the app is small enough without them. The app won't request the internet permission, so Android itself keeps it offline. An automatic check enforces that.

## Design: working with the PM agent

Source: [Nodkin app screens](https://claude.ai/artifact/59Gjf1fy9eL9ZzFeB1BhJv). It has one screen so far, "Home, awake". I'll build from it:

- **Use as is:** near-black green background, amber for awake and the main action, teal for sleep. The Start button is 96 px tall at thumb height. The bar shows time awake against the likely nap window.
- **Font:** Atkinson Hyperlegible, bundled in the app because it works offline.
- **Add:** screen-reader labels, and layouts that survive large system text.

After approval I'll post the missing screens as a comment on the PM agent's doc:

- **Home states:** asleep, too early to predict, night waking with "Up for the day", bedtime next, nap overdue, no data yet.
- **Other screens:** Timer, Edit nap (with overlap error), Day, Week, Import preview, Reports, Settings, Setup.

I'll re-read the canvas before each stage. If a screen isn't ready, I'll build it from the same colors and type and adjust later. If a design conflicts with your rules, the rules win and I'll tell you.

## Build stages

One branch and pull request each. I wait for your approval to merge. Every stage ends with a signed APK, what works, and known problems.

### Setup (after approval)
1. Install JDK 17, the Android command-line tools and an emulator in your home folder. You accept Google's licences.
2. Create private `aannapureddy/nodkin` and connect this workspace.
3. First content commit to `main`: README, `.gitignore`, `docs/plan.md`, `docs/requirements.md`. I check staged files before every commit.
4. Create the signing key outside the repo, in `~/.nodkin/`, with its password in a private Gradle file. You back up both in your password manager. **If the key is lost, updates can't install over the app.**

### Stage 1: nap log and timer
- **Build:** GitHub Actions checks, database, baby setup, Home, Timer, add and edit nap, running-timer notification with Stop.
- **Test:** elapsed time after force-close and restart; one running sleep; overlap and end-before-start messages; durations across midnight, time zones and clock changes.

The timer notification moves here from stage 4 because it is part of the timer. Until stage 3, Home shows no estimate.

### Stage 2: calendar and backup
- **Build:** day timeline, week view, tap to edit, tap a gap to add, JSON backup and restore.
- **Test:** midnight sleeps display on both days but stay one record; back up, delete everything, restore, compare every record.

### Stage 3: import, then prediction
- **Build:** file picker and share target, preview, all-or-nothing save, undo; then the predictor, rest-of-day plan, manual window, "Up for the day" and prediction log.
- **Test:** every import rule on an invented CSV; every worked example; the full private-file test list, skipped with a clear message when the file is absent. If a result differs, I report it and don't change the expected value.

### Stage 4: alerts
- **Build:** the nap alert, permissions, quiet hours, restart handling, "Send test alert".
- **Test:** one alarm after any series of edits; the phone tests below.

### Stage 5: reports and CSV export
- **Build:** 7, 14 and 30-day reports, predicted versus actual beside age-only, CSV export, delete all data.
- **Test:** report figures against hand-worked examples; an exported CSV matches the records.

### Stage 6: lock screen and widget
- **Build:** the timer as an Android 16 Live Update where supported, and a home screen widget.
- **Decide first:** whether you still want it after using stages 1 to 5.

## Main risks

| Risk | Plan |
|---|---|
| **Alert is late or missing** | Use `USE_EXACT_ALARM`: Android grants it at install and the user can't revoke it. Google Play restricts it, but we aren't using Play. Still check, and fall back to an inexact alarm with a warning. |
| **Restart before the phone is unlocked** | Apps normally can't run until the first unlock. I'll keep only the next alert time in storage that is readable before unlock, so the alert still fires. |
| **"Force stop" in Android Settings** | This cancels alarms until the app is opened again, and no app can avoid it. Swiping the app away is fine. The README will explain. |
| **Do Not Disturb or silent mode** | Can mute the alert. "Send test alert" shows what you'd really hear. |
| **Timer notification swiped away** | Android 14+ allows this. The timer itself is unaffected, and opening the app brings the notification back. |
| **Tests wipe real data** | Automated device tests run only on the emulator. Test builds use a separate app id. |
| **Lost phone** | I'll turn off Google's automatic backup, since it uploads data by default and you want data kept on the phone. Your JSON backups are then the only copy, so Settings shows the last backup date. |
| **Google's new rules for apps outside Play** | Enforcement began in four countries in September 2026 and goes global in "2027 and beyond", with no US date given. Installing by USB with `adb` is exempt, so that is the main install method. A free limited-distribution account is the fallback. |

## Checking it works

**On every pull request:** unit tests, lint, debug build, and checks for the internet permission and private files.

**On the emulator, by me:** each acceptance test, including force-close, restart, deep sleep (Doze), time zone change and update-in-place.

**On your Pixel, by you (stage 4, steps in `docs/phone-tests.md`):**
1. "Send test alert" with the screen locked.
2. A real alert with the phone unplugged, still and locked for over an hour.
3. Restart with an alert pending, once unlocked and once left locked.
4. Swipe the app away, then wait for the alert.
5. Edit the last nap twice and confirm only one alert arrives.
6. Install an update and confirm the data is still there.

I'd keep logging in Huckleberry until stage 4 passes on your phone.

## Sources

- [Android alarms](https://developer.android.com/develop/background-work/services/alarms) and [exact-alarm changes](https://developer.android.com/about/versions/14/changes/schedule-exact-alarms)
- [Direct Boot](https://developer.android.com/privacy-and-security/direct-boot), [Auto Backup](https://developer.android.com/identity/data/autobackup), [Live Updates](https://developer.android.com/develop/ui/views/notifications/live-update), [Android 14 notification changes](https://developer.android.com/about/versions/14/behavior-changes-all)
- [Developer verification FAQ](https://developer.android.com/developer-verification/guides/faq) and [limited distribution](https://developer.android.com/developer-verification/guides/limited-distribution)
- [Gradle plugin](https://developer.android.com/build/releases/gradle-plugin), [Kotlin](https://kotlinlang.org/docs/releases.html), [Compose BOM](https://developer.android.com/develop/ui/compose/bom), [Room](https://developer.android.com/jetpack/androidx/releases/room), [DataStore](https://developer.android.com/jetpack/androidx/releases/datastore), [Navigation 3](https://developer.android.com/jetpack/androidx/releases/navigation3), [Glance](https://developer.android.com/jetpack/androidx/releases/glance)

The "Force stop" and Do Not Disturb rows are from general Android knowledge, not these pages. I'll confirm both on the emulator in stage 4.
