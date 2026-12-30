# Roadmap

Nodkin began as a nap tracker. Feeds came next, because remembering which side was last was the main reason to keep a second app.

| Version | What it adds | State |
|---|---|---|
| 0.1 to 0.5 | Nap log and timer, estimates, alerts, import, reports, backup | Done |
| 0.5.1 | Huckleberry import offered during setup | Done |
| 0.6.0 | Feeds: last 3 sides, timer, bottles, notification, backup | Done |
| 0.7.0 | Feed history: Huckleberry import, calendar lane, spreadsheet export | Done |
| 0.8.0 | Seven-day feed report | Done |
| 0.9.0 | Calendar days start at the morning wake-up | Done |
| 0.10.0 | Naps and night sleep shown separately; night starts around the usual bedtime | Done |
| 0.11.0 | A past feed can be saved with only a side | Done |
| 0.12.0 | Setup offers import, restore or skip after the baby's details | Done |
| 0.13.0 | The nap range is as wide as its record says it should be | Done |
| 0.14.0 | Night wakings: shown, added, changed and removed | Done |
| 0.15.0 | Estimates move gradually into the next age over two weeks | Done |
| 0.15.1 | "Still asleep?" waits 14 hours for anything labeled night. Home leads with the side that ended last | Done |
| 0.16.0 | Tonight's likely bedtime, learned from recent nights or set by the parent | Done |
| 0.17.0 | "Add a past nap" in Calendar; later planned naps are rough guesses | Done |
| 0.18.0 | One alert before bedtime | Done |
| 0.19.0 | Asks for a sleep that may be missing, corrects a bedtime alert on screen, and settles the range each day even without a logged night | Done |
| Later | Live Update and a Home screen widget | Ask first |

## How calendar days work

`CalendarPages` in `core/sleep` decides where each day starts and stops. Only the calendar uses it. Stored times, reports, exports and estimates keep to the clock.

- A day starts at the last full hour at least 30 minutes before the morning wake-up. Without a wake-up it uses the usual wake time, or 6 AM.
- It ends where the next day starts, so every moment is on exactly one page.
- Today lasts 24 hours, or until tomorrow's page would start if that is later. After midnight, Today is still the page that began yesterday morning.
- A sleep counts in one day's total. The end of the night, drawn at the top of a page, counts on the page before.

## How naps and nights are told apart

- A new or imported sleep is labelled night if it starts from 30 minutes before the usual bedtime, or before 6 AM. Without a bedtime, night starts at 8 PM.
- The parent's choice always wins. Saved sleeps are never relabelled, even when the bedtime changes.
- Estimates and alerts keep to 8 PM. When bedtime makes a label differ from that, the sleep also stores what the clock alone says (`clockType`), and `typeForEstimates` uses it. If the parent picks a label, estimates use the pick, as they always have.
- What is hidden in the calendar is kept in memory only, so everything shows again after the app is closed.
- Reports keep to midnight, so a day's night sleep there comes from two nights. The calendar adds up one whole night.

## Tonight's bedtime

- `Evenings` finds each night's bedtime: sleeps less than 20 minutes apart are joined, and the first one that starts from 6 PM to 2:59 AM with 2 hours asleep is the night. The usual bedtime is the median of the 14 days before, from 3 nights on. A bedtime the parent sets always wins.
- If the baby would be ready to sleep more than 90 minutes before the usual bedtime, a nap comes next and the estimate stays at the usual bedtime. Otherwise bedtime comes next, when the baby would be ready, within 30 minutes of the usual one.
- The estimate is hidden once a sleep starts within 90 minutes of the usual bedtime or later, and comes back if that sleep is under an hour. It is hidden too after two hours asleep since 6 PM, even if that runs on from a late nap. From 3 AM on there is none until the morning.
- Four hours after the estimate it disappears, so a night that wasn't logged doesn't leave "any time now" on screen the next morning. Home then says that a sleep may be missing and offers to add it, as it does 12 hours after any last wake-up (`Outlook.sleepMayBeMissing`). From 6 AM the day's plan starts again and stops before the next bedtime, which isn't drawn until a sleep is logged.
- The learned bedtime never labels a sleep, and doesn't group the awake periods that nap estimates learn from. Only one the parent set does.
- Wake-ups that bedtime follows aren't scored in the nap record.

## The bedtime alert

- `BedtimeAlerts` works like `NapAlerts`: one alarm, what it will say saved where it can be read before the first unlock, set again after a restart. They share a notification channel, so they share a sound.
- It follows the estimate shown on Home, even while a nap comes next: a missed last nap still gets its bedtime alert. It takes a nap alert that is still showing off the screen.
- Once sent, only a wake-up later than that allows another. Correcting an earlier one or adding a past nap changes the alert on screen instead, without a sound, or removes it if the new bedtime has passed. One that was dismissed stays away. One sent while the phone's clock was wrong doesn't count.
- None if the last logged wake-up would be 12 hours or more before it, because "Awake since" would be wrong.
- "Start night sleep" always records a night, for estimates too.

## The day's plan and past naps

- Each planned nap builds on the ones before it, so only the next one is "Likely". The rest say "Rough guess", drawn and spoken.
- "Add a past nap" offers half an hour in the middle of the longest daytime stretch with nothing logged on the day shown. The parent changes the times before saving. It never offers a time outside the day shown or over a sleep. With little room, as in split screen, the button is a "+" over the corner of the day.

## Growing into the next age

- The age table has steps. Around a birthday that changes the window, each number moves in a straight line from 7 days before to 7 days after, so the typical window never jumps overnight. An estimate still can, a little, when older long periods start to count.
- `WakeWindows.on(date, baby)` is the only way estimates, learning and scoring read the table, so they can't disagree. Only the final estimate is rounded.
- The first estimate at 2 months and the switch to a manual window at 13 months don't ease. A manual window always wins.

## Wakings at night

- A waking is the gap between two night sleeps in the same night. It is worked out from them and never stored, so imported nights show them too. After 6 hours awake it is another night.
- For dates and totals, a night with wakings is treated as one sleep from its first moment to its last. It counts on the page where it begins, so what is drawn and what is added up can't disagree.
- After a long trip, two nights can begin on one calendar page. Each is then listed on its own, never added together.
- The last wake-up isn't a waking: the parent tapped "Up for the day", or no night sleep follows. A feed during a sleep doesn't make one.
- Adding a waking splits a sleep. The later part keeps the id, the mood and "Up for the day", because the estimate and alert that morning point to it. Notes stay with the first part.
- An added waking is marked on the later part (`wakingAdded`), and estimates join it back first (`Wakings.asLogged`). So writing one down later can't move an estimate, an alert or a planned nap. Correcting or removing one that was logged as it happened changes the record, and estimates follow it.
- Removing one joins the two sleeps and keeps both notes. Undo puts both back exactly, unless the night has changed since.
- Estimates learn as they always have: only from time awake that begins between 6 AM and 8 PM, or after "Up for the day."
- Never a score, target, average or "good night" label.

## Rules for feeds

- **Answer one question first:** which side was last, for how long, and how long ago that feed started.
- **Never** suggest a side, remind, set a target, show an average or say what is normal.
- **Never guess.** If the order wasn't recorded, say so.
- **Never end a feed automatically.** After an hour on one side, ask once, silently.
- **Naps come first.** No feed change can move a nap estimate or its alert. `FeedsLeaveNapsAloneTest` holds the app to that.

## How feeds are built

- `core/feed` has the rules, with no Android code: timing, wrong side, last sides, overlaps and units.
- A running feed keeps every timed stretch. A finished one keeps only the minutes per side and the last side.
- Bottle amounts keep the unit they were entered in, so 3.5 oz never turns into 3.49.
- `FeedRepository` is the only way to change feeds. It refreshes the feed notification and nothing else.
- An imported feed that used both sides has no last side, because the file doesn't say.
- Importing a file again adds only what is missing, even after edits. A feed logged in both apps keeps Nodkin's version: breast feeds that overlap, or bottles within 5 minutes.
- A past feed needs a side or minutes, not both. Without minutes they are stored as empty, never zero, and the feed is a moment: it can't overlap another. It counts as a feed and a side, and reports note how many had no minutes.
- A backup with feeds is marked format 2, 3 if a usual bedtime changed a sleep's label, 4 if a feed has no minutes, or 5 if a waking was added by hand. Older versions refuse what they can't read rather than change it. Older backups still open.
