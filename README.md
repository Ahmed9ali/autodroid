# AutoDroid – MacroDroid-style automation (Kotlin + Compose)

## Build
1. Open the `AutoDroid` folder in Android Studio (Koala or newer, JDK 17).
2. Sync Gradle, run on a device (Android 8.0+).

## First run
Home tab → red banner → enable **AutoDroid** in Accessibility settings.
(Android 13+ sideloaded: App info → ⋮ → "Allow restricted settings" first.)
Allow notifications when asked (needed for the "recording" notification).

## Screens
- **Home**: tiles – Add Macro, Record Macro, Templates, My Macros, Import, Export all.
- **Macros**: cards with enable switch, trigger row (red) and action summary (blue). Long-press for Run/Duplicate/JSON/Delete.
- **Editor**: Triggers (red) / Actions (blue) / Constraints (green), ● record, ▶ run, ↕ reorder,
  long-press an action for Configure / Test action / Test from here / Label / Add above / Cut / Copy / Paste / Delete / Disable.

## Recording = video + steps
Press ● → grant screen capture → you land on Home with a floating bar (■ Stop, ◀ Back, ⌂ Home).
While you work, the screen is saved as an MP4 and your touches are logged with timestamps.
Every action keeps a thumbnail from the video at that moment; tap it to replay the clip from there.
Settings → "Capture exact touches": ON = x,y taps / long clicks / swipe gestures (MacroDroid style);
OFF = smart steps (click by text/id, input text, scroll).

## Triggers & constraints
Triggers: Day/Time (daily), Application launched. Constraints: time-of-day range, app in foreground.
