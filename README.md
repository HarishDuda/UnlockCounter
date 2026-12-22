# Unlock Counter

An Android app with a Home screen widget that counts how many times you unlock your phone each day.

## Features

- **Unlock count today** in a progress ring, with a daily goal (turns orange near it, red past it)
- **Live updates** on every unlock (a quiet ongoing notification keeps it running)
- **Screen time** today, compared with this time yesterday and the week average
- **Stats:** vs yesterday, week average, busiest hour, how often you unlock, longest break, screen time per unlock
- **7-day chart** with the goal line
- **Apps opened first** after unlocking
- **Reminders** when you unlock a lot in one hour (with a test button)
- **Day start time** you choose (e.g. 4 AM)
- **Resizable widget:** small (ring), wide (ring + 4 stats), large (ring, chart, 6 stats, apps)
- **Material You** colours from your wallpaper (Android 12+) and dark mode

Everything is worked out on the phone from Android's own usage log. Nothing leaves the device.

## Requirements

- Android 9 (API 28) or later
- **Usage access** permission (the app opens the setting for you)
- Notifications permission (Android 13+) for live updates and reminders

## Build

```bash
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Install it with:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Then open the app, allow Usage access, and add the widget: long-press your Home screen → Widgets → Unlock Counter.
