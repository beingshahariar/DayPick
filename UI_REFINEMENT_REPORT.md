# Day Pick — UI Refinement Report

> Historical development report. This is not the current v1.0.9 release assessment. See [current project status](PROJECT_STATUS.md).

**Version:** 1.0.1 (`versionCode = 3`)  
**Developer:** Shahariar Shakib (https://github.com/beingshahariar)  

---

## 1. Unified Calendar Popup Architecture (`CalendarPopup.kt` + `Motion.kt`)
- **Single Shared Component:** Replaced separate popup/banner layouts with one shared `CalendarPopup` composable driven by `PopupMotionController` (`Hidden → Entering → Visible → Exiting → Hidden`).
- **Mode A (Agenda):** Used by Quick Settings Tile, manual popup preview, and shortcuts. Displays compact date header, date arrows, horizontal `DateStrip`, today/selected highlights, item counts, `Today` & `Pin` controls, scrollable agenda, `"Next · <Day>"` preview, and `+ Event`, `+ Task`, `Calendar`, `Close` actions.
- **Mode B (Reminder):** Used by all automatic reminders (`event`, `advance5`, `snooze`, `test`) and notification taps (`PopupActivity.reminderIntent`). Displays the triggering event's date, `DateStrip`, highlighted triggering card with status (`REMINDER · X MIN LEFT`, `5-MIN REMINDER · 5 MIN LEFT`, `SNOOZED · X MIN LEFT`, `TEST REMINDER`), and `Snooze`, `Pin`/`Unpin`, `Dismiss` actions.
- **Universal Motion Rule:** Every custom calendar popup starts offscreen below the bottom (`offsetFraction = 1f` using measured window height), slides up (`350 ms` default, `FastOutSlowInEasing`), stays visible while interactive/pinned, and slides down (`280 ms` default, `FastOutLinearInEasing`) before `finishAndRemoveTask()` or `WindowManager.removeViewImmediate()` is called.

## 2. Adjustable Popup Height & Functional Drag-to-Resize
- **Default Height:** Changed from `69%` to `50%` of usable screen height (`options.heightFraction()`).
- **Settings > Popup Appearance:** Added height slider (`35%`–`85%`), presets (`40%`, `50%`, `60%`, `75%`), `Reset` button, live height preview, and `Remember last height` toggle.
- **Drag Handle:** Top handle supports dragging upward to expand (up to `90%`), dragging downward to shrink (down to `34%`), and swiping past threshold to dismiss cleanly.

## 3. Application-Wide Motion & Animation Profiles
- **Main Navigation (`MainActivity.kt`):** Direction-aware horizontal slide + fade transitions between `Today`, `Calendar`, `Tasks`, `Routine`, and `Settings` (`280 ms` forward / `240 ms` back).
- **Date & Month Switching (`MainActivity.kt`, `CalendarPopup.kt`):** Direction-aware horizontal slide + fade (`260 ms` date, `300 ms` month).
- **Settings Navigation (`SettingsUi.kt`):** Shared-axis-style slide + fade (`300 ms` open, `240 ms` back).
- **Settings > Animations & Motion:** Added `Smooth`, `Fast`, `Relaxed`, and `Reduced Motion` profiles with a live interactive preview card, respecting system `ANIMATOR_DURATION_SCALE`.

## 4. Material You & Compact Layout Polish
- Fixed malformed `"Next ? Tuesday"` label → `"Next · Tuesday, Dec 15"`.
- Hid raw calendar account email addresses on compact event cards (`Entry.compactSource()`), keeping full source info in `EntryDetails`.
- Quick Settings Tile (`ScheduleTile.kt`) now displays the actual upcoming event title as primary label and compact day + time (e.g., `Tue 11:11 AM`, `Today 2:00 PM`) as subtitle, with a toggle in Settings > Quick Settings Tile.
