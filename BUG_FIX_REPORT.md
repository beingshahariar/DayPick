# Day Pick — Bug Fix Report

> Historical development report. This is not the current v1.0.9 release assessment. See [current project status](PROJECT_STATUS.md).

## Master Refinement Fixes (v1.0.1, `versionCode = 3`)

### 1. Black Rectangle Over Reminder Overlay
- **Root Cause:** `ReminderOverlay.kt` previously applied `WindowManager.LayoutParams.FLAG_SECURE` to the `TYPE_APPLICATION_OVERLAY` window and used a separate `LinearLayout` banner. `FLAG_SECURE` caused Android to render a solid black rectangle in screenshots over the overlay region.
- **Fix:** Replaced the `LinearLayout` banner with a transparent `ComposeView` (`Color.TRANSPARENT`, `PixelFormat.TRANSLUCENT`, `OverlayLifecycleOwner`) hosting the shared `CalendarPopup` in `PopupMode.Reminder` without `FLAG_SECURE`.
- **Status:** FIXED (verified in code & build; physical-device screenshot verification **PENDING**).

### 2. Sudden Popup Appearance & Disappearance / Unanimated Navigation & Date Switching
- **Root Cause:** `PopupActivity` used `animateFloatAsState` without a unified `Hidden → Entering → Visible → Exiting → Hidden` state machine anchored to pre-measured `maxHeightPx`, while `ReminderOverlay` used a top-down banner, and `MainActivity`/`MonthScreen`/`SettingsScreen` switched screens without `AnimatedContent`.
- **Fix:** Implemented `PopupMotionController` (`Animatable(1f)` in `Motion.kt`), unified `CalendarPopup`, direction-aware `AnimatedContent` in `MainActivity`, `MonthScreen`, `CalendarPopup`, and `SettingsScreen`.
- **Status:** FIXED (verified in unit tests, lint, and `DeviceFlowsTest`; physical-device 60/90/120Hz visual verification **PENDING**).

### 3. Snoozed Reminders Using Wrong / Separate Presentation
- **Root Cause:** `Reminders.deliver()` previously opened `ReminderOverlay` as a small floating banner and `PopupActivity.intent()` opened Agenda mode rather than Reminder mode.
- **Fix:** `Reminders.deliver()` and `PopupActivity.reminderIntent()` now both launch the shared `CalendarPopup` in `PopupMode.Reminder`, preserving the triggering event identity, date bar, highlighted card, `SNOOZED · X MIN LEFT` status, and identical `Snooze`, `Pin`, and `Dismiss` actions.
- **Status:** FIXED (verified in unit tests & code; physical-device snooze flow **PENDING**).

### 4. Test & Silent Reminders Remaining in Notification Panel
- **Root Cause:** `Reminders.deliver()` posted an `overlay-records` notification even when `ReminderOverlay` was shown, and never cancelled it when the popup dismissed.
- **Fix:** Added `"keepNotification"` (default `false`) and `"autoClearTest"` (default `true`). When the custom popup is shown and retention is OFF (or for auto-cleared test reminders), no leftover silent notification is posted, `onPopupDismissed()` cancels any matching notification tag, and fallback test notifications set `setTimeoutAfter(30_000L)`.
- **Status:** FIXED (verified in unit tests & code; physical-device notification shade check **PENDING**).

### 5. Missing Automatic 5-Minute Advance Reminder
- **Root Cause:** `AlarmPlan.records()` only scheduled `entry.offsets` without an automatic 5-minute advance offset.
- **Fix:** Added `advance5` (default `true`) and `followCalendar` (default `true`) in `Model.kt` and `effectiveOffsets()` / `records()` in `AlarmPlan.kt`. Adds a `5`-minute reminder to all eligible timed, non-all-day items, deduplicates if `5` already exists, and removes only `advance5` records when disabled.
- **Status:** FIXED (verified in `AuditRegressionTest`).

### 6. Quick Settings Tile Showing App Name & Truncated Subtitle
- **Root Cause:** `ScheduleTile.kt` hardcoded `R.string.app_name` as the tile label and formatted `Tomorrow · 11:11 AM`.
- **Fix:** Updated `ScheduleTile.kt` to display `next.title` as `label` and compact `"Today 2:00 PM"` / `"Tue 11:11 AM"` as `subtitle` (with `tileDisplay` preference in Settings and `TileService.requestListeningState` on schedule reconciliation).
- **Status:** FIXED (verified in code; physical-device Quick Settings shade check **PENDING**).

### 7. Malformed `"Next ? Tuesday"` Label & Exposed Email on Compact Cards
- **Root Cause:** `PopupActivity.kt` had literal `'Next ?'` in `DateTimeFormatter.ofPattern`, and `EntryCard` always rendered raw `entry.source`.
- **Fix:** Replaced `'Next ?'` with `'Next ·'` in `CalendarPopup.kt` and added `Entry.compactSource()` to hide email addresses on compact cards while preserving full source in `EntryDetails`.
- **Status:** FIXED (verified in `AuditRegressionTest` and `CalendarPopup.kt`).
