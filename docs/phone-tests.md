# Tests on your phone

## Alerts

The alerts pass on an Android 17 emulator. A real phone adds things an emulator can't show, such as its own battery saving and Do Not Disturb. These take a day of normal use. Until they pass, keep Huckleberry's alerts on too.

1. **Test alert.** In Settings, tap **Send a test alert**, then lock the phone. Can you hear it, or feel it, the way you want to? If not, change the sound in Android's settings under **Apps > Nodkin > Notifications > Nap and bedtime alerts**.
2. **A real alert.** After a nap ends, note the alert time on Home. Leave the phone locked, still and unplugged. The alert should arrive within a minute of that time.
3. **Restart, then unlock.** With an alert due, restart the phone and unlock it. The alert should still arrive.
4. **Restart, stay locked.** The same, but leave it locked. The alert should still arrive. It has no Start nap button until you unlock.
5. **Swipe the app away.** With an alert due, clear Nodkin from recent apps. The alert should still arrive.
6. **Edit twice.** Change the last nap's wake time twice. Home should show one new alert time, and one alert should arrive.
7. **Update.** Install a newer version. Every nap should still be there, and a due alert should still arrive.

8. **Start from the alert.** With the app closed, tap **Start nap** on an alert. The alert should go and "Baby is asleep" should appear.
9. **The bedtime alert.** On an evening with a bedtime on Home, leave the phone locked. The alert should come 30 minutes before the middle of the range, also during quiet hours. Swipe the app away first, then tap **Start night sleep**. "Baby is asleep" should appear, and Home should call it a night.
10. **Correct the wake-up.** After a bedtime alert arrives, move the last wake-up by 10 minutes in the app. The alert should change its times without a sound.
11. **Stop from the notification.** With the app still closed, tap **Stop** on "Baby is asleep". It should go, and Home should show the nap.

**Do Not Disturb** can silence alerts. If you want them through, allow Nodkin under **Settings > Modes > Do Not Disturb > Apps**.

**Force stop** in Android's settings cancels alerts until you open Nodkin again. No app can avoid that. Swiping the app away is fine.

## Calendar

1. **Open it in the afternoon.** Is the morning wake-up near the top, where you want it?
2. **Open it during a night feed.** It should say Today, on the page that began yesterday morning, at the current time.
3. **Turn Nights off, then swipe the app away and open it again.** Everything should be showing.
4. **With TalkBack on, touch Naps, Nights and Feeds.** Each should say whether it is on or off.

## Feeds

One real night tells more than any emulator.

1. **In the dark, one-handed.** Start a side, switch, and tap Done. Was anything hard to reach or read?
2. **From the lock screen.** Lock the phone during a feed. Switch and Done should be on the notification.
3. **Next feed.** Does Home answer "which side was last?" at a glance?
4. **Leave one running.** After an hour, "Still feeding?" should appear without a sound. Pick how long it really was.
5. **Bottle.** Log one. The next bottle should start at the same amount.

If the lock screen says "Timer running" with no side, the phone is set to hide private notifications. Android's settings under **Notifications > Notifications on lock screen** change that.
