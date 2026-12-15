# AutoDroid – MacroDroid-style automation (Kotlin + Compose)

## Build
1. Open the `AutoDroid` folder in Android Studio (Koala or newer, JDK 17).
2. Let Gradle sync, then Run on a device (Android 8.0+).

## First run
Open the app → "Open accessibility settings" → enable **AutoDroid**.
(On Android 13+ sideloaded apps: App info → ⋮ → "Allow restricted settings" first.)

## Using it
- **+ New script** → **● Record**: you're sent Home, a floating bar appears. Use any app normally;
  clicks, long-presses, typing and scrolls are captured. Use ◀ Back / ⌂ Home on the bar for those
  (they can't be detected otherwise). Tap **■ Stop** to save the steps into the script.
- **+ Step**: add steps by hand (tap, swipe, click by text/id, type, open app, wait for text, etc.).
- **Templates**: prerecorded starter scripts. **Insert steps from another script**: reuse recorded blocks.
- **Copy as JSON / Import JSON**: share scripts via clipboard.
- **Run**: repeats N times (0 = forever). Stop with the floating "■ Stop run" button.
