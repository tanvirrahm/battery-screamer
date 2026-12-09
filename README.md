# Battery Screamer

An Android app (made for Lenovo tablets, works on any Android 8+) that **screams** when the battery drops below a limit you set (default 10%) and the charger isn't plugged in.

## Install

1. On the tablet, open **Releases** → latest build → download `BatteryScreamer.apk`
   (direct link: `https://github.com/tanvirrahm/battery-screamer/releases/latest/download/BatteryScreamer.apk`).
2. Open the file. If Android blocks it, allow **Install unknown apps** for your browser / Files app.
3. Open **Battery Screamer**, allow notifications, tap **Turn alarm on**.
4. Tap **Let it run in background** so Lenovo's battery saver doesn't kill it.

## How it works

- A foreground service listens for battery changes (keeps running with the screen off, restarts after reboot).
- Below the limit and unplugged → a synthesized scream loops on the **alarm** stream at max volume, plus vibration.
- Plug in → it stops. **Stop (5 min)** in the notification snoozes it.

## Build

GitHub Actions builds the APK on every push to `main` (`.github/workflows/build.yml`).
Locally: open in Android Studio and run, or `gradle assembleDebug` with Gradle 8.9 + JDK 17.
