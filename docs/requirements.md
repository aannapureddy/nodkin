# Nodkin requirements

Copied from the project prompt. The baby's birth date and all real sleep records are removed on purpose.
Approved changes to these requirements are in the table in [plan.md](plan.md). Where the two differ, the plan wins.

## Role and goal

You are a senior Android developer. Build a private baby nap tracker called “Nodkin” (working name) for one parent on one phone. A tired parent must be able to use it one-handed in the dark. Target: Android only, installed directly as an APK, not through Google Play. The baby was born full term, so age counts from the birth date. The parent enters this during setup; do not hard-code it.

Create an original app. Do not copy any existing app’s name, logo, artwork, wording, screen layouts or code.

## Plan first

Start in planning mode. Do not write app code or create anything on GitHub until I approve the plan. The plan should cover:

- Assumptions and blocking questions, including the phone model and Android version.
- Architecture, data model, file structure and main libraries, with reasons.
- Work and tests for each build stage.
- Main risks, especially alarm reliability, and how to test them on the real phone.
- Anything in this prompt that is unclear, contradictory or unwise, with a suggested change.

## GitHub repository

After I approve the plan, create a new repository in my GitHub account.

- **Before creating it:** confirm which GitHub account is signed in, and tell me the account and repository name. Use `nodkin`. If that name is taken, ask me; never reuse, overwrite or delete an existing repository.
- **Visibility:** private. Never make it public.
- **If you lack access:** stop and give me the exact steps to sign in or create the repository myself. Never ask me to paste a password or token into chat.
- **First commit:** README with setup, build and install steps; an Android `.gitignore`; the approved plan in `docs/plan.md`; and this prompt’s requirements in `docs/requirements.md`, with the baby’s birth date removed.
- **Never commit:** the Huckleberry export, any real baby data, signing keys, passwords or tokens. Add ignore rules for `*.csv`, `*.jks`, `*.keystore` and `local.properties` before the first commit, and check staged files before every commit.
- **Test data:** commit a small invented CSV in the same format, with an explicit exception to the ignore rule. Keep the real export in an ignored `private-fixtures/` folder. Tests that need it should skip with a clear message when it is absent.
- **Workflow:** keep `main` working. Use one branch and pull request per build stage, with small, clear commits. Wait for my approval before merging.
- **Automatic checks:** run unit tests, lint and a debug build on every pull request using GitHub Actions. Keep the release signing key out of the repository.

## Technical choices

- Native Android: Kotlin, Jetpack Compose and Room. Native code gives direct access to alarms, ongoing notifications and widgets.
- Ask for the phone model and Android version, then set the minimum version to suit.
- No account, server, ads or analytics. The app works fully offline.
- Put prediction code in a pure Kotlin module with no interface or database dependencies.
- Sign every build with the same key, so updates install without losing data. Explain how to back up that key.
- Check current official documentation for every library before using it. If you must deviate from this list, say why first.

## Data

- **Baby:** name, date of birth, due date (optional), usual wake time (optional), usual bedtime (optional).
- **Sleep:** id, start, end (empty while running), type (nap or night), place, mood on waking, notes, created, updated.
- **Settings:** alert lead time (default 15 minutes), alerts on or off, quiet hours, manual wake windows, 12- or 24-hour clock.
- **Prediction log:** time made, predicted start, actual start, inputs used.

Store times in UTC with the original time zone. Allow only one running sleep. Reject overlaps and an end before its start, with a plain explanation and a way to fix it.

## Screens

1. **Home:** time awake or asleep, one large start/stop button, next nap as a range, and today’s naps.
2. **Timer:** elapsed time, adjustable start time, stop, and discard with confirmation.
3. **Calendar:** day timeline and week view. Tap a nap to edit it; tap a gap, or "Add a past nap" (since 0.17.0), to add one. Each day runs from one morning to the next (since 0.9.0; before that, midnight to midnight). Sleeps are split between days for display only.
4. **Reports:** daily sleep, nap count, average nap length, and predicted versus actual start, over 7, 14 and 30 days.
5. **Settings:** baby profile, alerts, manual windows, Huckleberry import, export, backup restore and delete all data.

Default to a dark theme with large touch targets, readable contrast and screen-reader labels.

## Timer

Save the start time immediately and calculate elapsed time from it. Never rely on a running background counter. After a force-close or restart, the timer must still be correct. If a nap runs past 4 hours, or past 14 for a sleep labeled night or begun between 20:00 and 05:59 (since 0.19.0), ask whether it is still going; never stop it automatically.

## Prediction rules

1. Calculate age in completed calendar months, from the due date if the baby was born before 37 weeks, otherwise from the birth date.
2. Under 2 months, log only and show “Too early to predict; follow sleepy cues.”
3. Use these wake windows in minutes, as shortest / start / longest: 2 months 45/75/105; 3 months 60/90/120; 4–5 months 90/120/150; 6 months 120/150/180; 7–9 months 150/180/210; 10–12 months 180/210/240. From 7 days before a birthday that changes the window to 7 days after it, move each number in a straight line from the old value to the new one (since 0.15.0). From 13 months, require a manual window. Keep these in one config file.
4. Take awake periods from the last 14 days. Use only daytime periods, meaning the baby woke between 06:00 and 19:59 (configurable), so night feeds do not skew the result. If a usual bedtime is set, also group them by position: before the first nap, between naps, before bedtime. Otherwise keep one daytime group. Exclude periods under 20 minutes or more than 1.5 times the longest value.
5. Let n be the number of periods in the matching group and M their median. Personal weight = n / (n + 5). Window = weight × M + (1 − weight) × start value.
6. If the last nap was under 30 minutes, multiply the window by 0.9. This is an assumption, so make it configurable.
7. Keep the result between the shortest and longest values. Round to the nearest whole minute, with halves rounded up. A manual window replaces steps 3–7.
8. Predicted start = last wake time + window. Display it as a range of 15 minutes either side. Since 0.13.0 the range is as wide as recent estimates needed: at each morning wake-up (since 0.19.0, without one, at the first wake-up from 06:00 on), take the misses from the last 14 days, pick the one 80% of the way up, round it up to 5 minutes and keep it between 15 and 45. With fewer than 20 scored naps it stays at 15. Once shown, a range stays the same until the next morning, even if older sleeps are edited or imported. The predicted start and the alert don't depend on it.
9. If the predicted start is within 90 minutes of usual bedtime, or later, show bedtime instead of another nap. Skip this rule if no usual bedtime is known. After a waking between 20:00 and 05:59, make no nap prediction and send no alert. Since 0.16.0 the usual bedtime can be learned from recent nights, and evening wake-ups before the night has begun are estimated too: see “Tonight's bedtime” in the roadmap.
10. Recalculate after any sleep is started, stopped, added, edited or deleted. Give a one-line reason, such as “Based on 5 recent naps and age.”

To plan the rest of the day, repeat these rules using the median length of recent naps, or 60 minutes if there are fewer than 3. Every planned nap after the next one is labeled "Rough guess" (since 0.17.0).

## Notifications

- Schedule one local alert at predicted start minus the lead time. Example text: “Nap likely around 12:20.”
- Cancel and replace it on every recalculation. Cancel it when a sleep starts. Never leave duplicates.
- If the alert time has passed but the nap has not, alert once immediately. If both have passed, show it in the app only.
- Hold back nap alerts during quiet hours.
- Since 0.18.0, also schedule one alert before the estimated bedtime, 30 minutes by default, with its own switch. Quiet hours don't hold it back. When bedtime is next there is no nap alert.
- **Android:** request notification permission. Use an exact alarm that can fire in Doze, and check the exact-alarm permission first. If denied, use an inexact alarm and tell the user it may be late. Android clears alarms at shutdown, so reschedule after a restart. See the [Android alarm guide](https://developer.android.com/training/scheduling/alarms).
- **Running timer:** show an ongoing notification with elapsed time and a Stop button.
- Add a “Send test alert” button in Settings.

## Huckleberry import

Let the parent bring in past sleeps from a Huckleberry CSV export. Offer it during setup and in Settings.

- **Opening the file:** use Android’s system file picker, starting in Downloads where possible. Also accept a CSV shared to the app from Files, email or messages. Do not request broad storage permission. Accept any file name.
- **Columns:** Type, Start, End, Duration, Start Condition, Start Location, End Condition, Notes, Logged By. Match by header name, not position. Handle quoted fields, commas and line breaks in notes, blank cells and a byte-order mark.
- **Rows:** import only Type = Sleep. Count and skip Diaper, Pump and unknown types. Feeds were skipped too until version 0.7.0, which imports them.
- **Times:** the format is `YYYY-MM-DD HH:MM` with no time zone. Default to the phone’s zone and let the parent change it before importing. Calculate length from Start and End; Duration can differ by a minute. Use Duration only to resolve times repeated when clocks change.
- **Nap or night:** the file does not say. Label sleeps starting between 20:00 and 05:59 as night and the rest as nap. If a usual bedtime is set, night starts 30 minutes before it instead of at 20:00 (since 0.10.0). Both stay editable.
- **Problem rows:** list any sleep with a missing or invalid time, or an end before its start. If one sleep falls entirely inside another, keep the longer one and list the other. For partial overlaps, ask.
- **Preview:** before saving, show the date range, sleeps to import, rows skipped by type, duplicates and problems.
- **Saving:** save everything or nothing. Skip sleeps whose start and end already exist, so importing twice is safe. Offer “Undo this import.”
- **Afterwards:** recalculate the next nap. Never send alerts for past times. Do not treat days with no logged sleep as long awake periods.
- **Wrong file:** explain in plain words that it is not a Huckleberry export, and change nothing.

## Safety and privacy

- Describe predictions as estimates. Include “Your baby’s sleepy cues come first.”
- Do not diagnose, give medical advice or label a baby’s sleep as abnormal.
- Link to the [American Academy of Pediatrics safe sleep guide](https://www.healthychildren.org/English/ages-stages/baby/sleep/Pages/a-Parents-Guide-to-Safe-Sleep.aspx) in Settings.
- Keep all data on the phone unless the parent exports it. Export CSV and a full JSON backup.

## Not in version 1

Diaper logs, AI chat, sleep-training plans, payments and phone-to-phone sharing. Use unique ids and updated times so sharing can be added later.

Feeding logs were on this list. They were added later: see the [roadmap](roadmap.md).

## Build order

1. Repository and project setup, data storage, nap log and timer.
2. Calendar and editing.
3. Huckleberry import, then the prediction module, both with tests.
4. Notifications.
5. Reports, export and backup restore.
6. Lock screen timer and home screen widget, if time allows.

After each stage, give me an installable build or the exact steps to run it, a short list of what works, and any known problems. Wait for my feedback before continuing.

## Acceptance tests

- A nap started, then force-closed and reopened 10 minutes later, shows 10 minutes elapsed.
- At 10 weeks with no history, waking at 10:00 predicts 11:15 and alerts at 11:00. At 6 months, it predicts 12:30 and alerts at 12:15.
- At 6 months, with 5 matching periods at a median of 130 minutes, it predicts 12:20 and alerts at 12:05.
- The same case after a 25-minute nap predicts 12:06 and alerts at 11:51.
- Changing that wake time to 10:20 moves the alert by 20 minutes and leaves only one scheduled.
- After a phone restart, the pending alert still fires. Installing an update keeps all data.
- Sleeps across midnight, time zone changes and daylight saving changes keep the correct duration.
- Exporting, deleting all data and importing restores every record.
- After 14 days, Reports shows the median prediction error beside that of the age-only schedule.

## Tests with the real export

These run against a real Huckleberry export and compare it with fixed expected values: row counts, imported sleeps, the one problem row, first and last times, a sleep across midnight, one prediction, a repeat import, undo, and a replay of past predictions.

The export, birth date and expected values are private. They live in `private-fixtures/`, which git ignores. Without that folder the tests skip and say why.

If a result differs, report the difference and its cause. Do not change the expected values to make a test pass.
