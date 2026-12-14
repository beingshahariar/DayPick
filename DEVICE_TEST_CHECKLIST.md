# Day Pick physical-device checklist

Use Android 16 or a newer Android version. Use the published release under test (currently v1.0.9), package `com.daypick.app`. Begin with an empty test calendar if you want to create calendar events. The built-in test reminders and local tasks do not require editing your synced calendar.

## Install and grant access

| Step | What to do | Expected behavior |
|---|---|---|
| Install | Download the [published signed APK](https://github.com/beingshahariar/DayPick/releases/latest), copy it to the phone if necessary, and open it in Files. If upgrading, install over the existing Day Pick installation before opening it. | Android installs Day Pick. The launcher label is Day Pick and the calendar icon opens the Today dashboard. Existing Day Pick tasks and preferences survive an upgrade signed with the same key. |
| Calendar | Open Settings → Calendar sources. First deny calendar access and open the Calendar and popup. Return and grant access. Toggle a calendar off and on. | The app stays usable with denied access and still shows local tasks. Granting access adds the device calendars. A disabled source disappears from the agenda and its obsolete alarms are removed during reconciliation. |
| Notifications | Open Settings → Notifications and grant Android notification access. Run **Test Reminder Now**. | A Day Pick test notification appears according to the channel and system settings. Denial leaves the app usable. |
| Exact alarms | Under Notifications, open **Exact alarms** and enable **Allow setting alarms and reminders** if available. Schedule a 30-second test. Repeat with access disabled. | With access, the test is eligible for exact scheduling. Without it, Day Pick schedules an inexact reminder and Android can deliver it later. |
| Floating reminders | Enable **Floating reminders**, grant overlay access, and test the popup over the home screen and another app. Revoke access and repeat. | A permitted popup enters from the bottom. Touches outside the banner still reach the underlying app where Android permits them. Denied, revoked, or restricted overlay access falls back to a native notification when allowed. |

## Check the Quick Settings tile and calendar sheet

| Step | What to do | Expected behavior |
|---|---|---|
| Add the tile | Settings → Shortcuts → **Add Quick Settings Tile**. If it is absent, expand Quick Settings, choose Edit, and add Day Pick manually. | The Day Pick tile uses a calendar icon and shows a next-event subtitle or an empty or access message. |
| Tap and close | Tap the tile from Home and while another app is open. Tap rapidly, then close with Close, Android Back, and by touching outside when enabled. | The shade collapses into one Day Pick sheet. Closing returns you to the prior screen. |
| Tile configuration | Long-press the tile. Lock the phone and try opening it from the shade if the device allows it. | Long press opens Day Pick settings. The device asks for unlock before the sheet opens over a locked screen. |
| Navigate | Try Previous, Next, horizontal swipes, a date on the strip, and Today. Cross a month boundary, December 31, and February 29 in a leap year. Rotate while viewing a date. | The header and agenda agree with the selected date. Today returns to the current date. Check selection and pin retention after rotation. |
| Agenda actions | Open an event’s details, use **+ Task**, and try **+ Event** and **Calendar** with a compatible calendar app installed. Swipe downward and reverse the drag before release. | The selected event opens, a local task saves, and compatible calendar actions hand off to the device calendar. A cancelled drag returns the popup to its resting position; an intentional downward swipe dismisses it. |
| Larger UI | Increase Android font/display size, rotate, and repeat with Android animations disabled and with Day Pick reduced motion. | Check that all labels and actions remain reachable, the sheet remains dismissible, and no blank or stuck window is left behind. Record the device settings if anything clips. |

## Time the popup and reminders

1. Open Settings → Popup behavior. Enable auto-dismiss, select **3 seconds**, and tap **Preview calendar popup**. Repeat for **4** and **5 seconds**, then **10**, **15**, **30**, and **Manual**. Expect automatic dismissal after the chosen idle interval when the sheet is visible and ready. Manual waits for a close action.
2. Repeat a 5-second test while holding a finger on the sheet, scrolling the agenda, navigating dates, pinning, and switching apps. Expect direct interaction and backgrounding to pause or reset the timer. Pin keeps the sheet open until unpinned or closed.
3. For timing evidence, use a screen recording with a stopwatch. Record the time from settled entrance to the first exit movement, and then from exit movement to window removal. Include battery mode, refresh rate, and system animation settings. Compare repeated measurements on the same device.
4. In Settings → Notifications, run the **10**, **30**, and **60 second** tests. Use **Snooze**, **Dismiss**, and **View event**. Expect one snoozed copy per reminder action. Android controls native heads-up presentation and duration.
5. With floating reminders enabled, swipe the popup downward. Trigger a second test while the first overlay is visible. Expect the first overlay to retain its window and the second to use the native fallback when notification access is available.
6. Create a disposable calendar event and configure reminders such as 60, 30, and 5 minutes. Try changing its time and removing one reminder, then delete the event after testing. Expect the app to use the source offsets and suppress obsolete reminders.

## Focused reminder and full-agenda regression (v1.0.9)

- Create overlapping disposable timed events and an upcoming event. Open Quick Settings: all selected-day entries remain visible; only ongoing timed items receive the ongoing highlight.
- Trigger advance, snoozed and exact start reminders. Each popup should show only its triggering occurrence, not unrelated ongoing events.
- Open reminder and snooze previews with real ongoing events present. Only the sample reminder card should appear.
- Verify the focused card is visible without scrolling past unrelated items; Snooze, Pin and Dismiss still act on the triggering item.
- Check the unified date header, saved popup height, bottom coverage, gestures, timer reset and downward exit. Repeat with actual scheduled reminders.
- Verify upcoming → ongoing → past transitions across start/end boundaries, overlapping events, other dates and midnight. Allow for the UI's periodic time refresh. Keep manual task completion distinct from elapsed scheduled time.

## Appearance, persistence, and reliability

| Step | What to do | Expected behavior |
|---|---|---|
| Wallpaper | Enable Dynamic color and select Tonal Spot. Change Android’s wallpaper, return to Day Pick, and open the tile sheet. | The app and popup reflect the system’s updated palette once Android applies it. |
| Appearance | Try System, Light, Dark, AMOLED, custom seed, all nine palettes, corners, and text scale. Close and reopen the app. | Appearance changes affect real surfaces and persist. Text and action controls remain legible. |
| Tasks and routines | Create, edit, complete, and delete a local task. Create a weekday routine with a reminder, then disable it. Restart the app. | Local edits persist and enabled occurrences appear on the selected weekdays. Removed, disabled, and completed items stop generating obsolete reminders. |
| Background | Schedule a test, leave Day Pick, then repeat after removing it from Recents. | A reminder can arrive in the background. Removing a task from Recents is different from force-stopping it. |
| Screen off and Doze | Schedule a test, lock the screen, then repeat after idle time or in Battery Saver. | Notifications follow Android timing and lock-screen privacy. Floating banners do not appear over a locked screen. |
| Reboot | Create a local task with a reminder due several minutes in the future. Reboot, unlock, and wait past the scheduled time. | Day Pick rebuilds its eligible alarms after Android allows scheduled work. Compare delivery time against the scheduled time. |
| Force-stop recovery | Schedule a future reminder, force-stop Day Pick from Android app settings, then open it again before the due time. | Android can cancel delivery while force-stopped. After you open Day Pick, it reconciles future reminders. |
| Offline | Load a synced test calendar once, then enable airplane mode and relaunch. Check local items and a test reminder. | Local tasks and routines continue working. Android Calendar Provider entries already on the device remain available. |
| Night and clock changes | In an isolated test environment, cross midnight and try a device timezone change. | Today and the tile subtitle update when the UI is refreshed. Local routines use the current device timezone. |

## Issue report

- Android version and build
- Device model
- Day Pick version and, if available, version code
- Feature and permission states
- Steps to reproduce
- Expected behavior
- Actual behavior and local timestamp
- Redacted screenshot or screen recording
- Relevant error lines and whether Battery Saver, screen lock, reduced motion, or airplane mode was active

Use a short, app-scoped ADB capture while reproducing. Replace `PID` with the app PID printed by the first command. For a crash, retain only the stack pertaining to `com.daypick.app` and redact titles, notes, account names, places, private file paths, and tokens before sharing.

```powershell
adb shell pidof com.daypick.app
adb logcat --pid=PID -d -t 200 -v threadtime > day-pick-log.txt
adb shell dumpsys gfxinfo com.daypick.app > day-pick-frames.txt
```

Avoid sending a full system bug report or all-device alarm and notification dumps. For a crash where the app pid has already exited, use `adb logcat -b crash -d -t 100` locally, then copy only the relevant redacted excerpt.
