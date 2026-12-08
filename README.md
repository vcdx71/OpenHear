# OpenHear

A fast, local-first Android and Wear OS replacement for the ReSound Smart 3D hearing aid app — no vendor account, no cloud, no analytics, no 140 MB bloat.

## Modules

- **`:protocol`** — Pure-JVM Kotlin GN Hearing BLE protocol implementation (`0xFEFE`, generations 1–5.1, ECDH P-256 boot bond, AES-128-CTR + CBC-MAC MIC, read-only safety lock on unknown versions, SoundWriteGuard, receiver CRC-8 check, button gesture & compensation engine, battery estimator, proximity math). Adapted from [`jooray/i-hear-you`](https://github.com/jooray/i-hear-you) (MIT License).
- **`:shared-sync`** — `kotlinx.serialization` data models and Wear Data Layer contracts shared between phone and watch.
- **`:app`** — Native Android phone app (Kotlin + Jetpack Compose Material 3, Glance home screen widget, 3 Quick Settings tiles, persistent notification controls, Live Listen & ambient dB meter, SQLite battery/wear/drop insights, smart GPS/Wi-Fi/schedule scenes, Home Assistant & Tasker integrations).
- **`:wear`** — Native Wear OS companion app (Wear Compose Material 3 `1.7.2`, rotary-crown volume `Stepper`, `TransformingLazyColumn` pages, Glance Wear `Remote Compose` widget for `SMALL` and `LARGE` containers, Watch Face Complications for battery and active program).

## First-Time Pairing

GN hearing aids allow **one trusted control app at a time** on `0xFEFE`:

1. Ensure both hearing aids are paired in Android Bluetooth Settings.
2. Force-stop **ReSound Smart 3D** (keep it installed only if you need cloud audiologist Remote Assist or firmware DFU updates — OpenHear intentionally blocks DFU and fitting writes).
3. Open **OpenHear → Setup → Hearing Aid Pairing**. Your OS-bonded hearing aids appear automatically.
4. Tap **Pair** on one aid. When prompted, place it in the charger for ~3 seconds and take it out. OpenHear detects the reboot and seals the per-aid session key in Android Keystore.
5. Repeat for the other ear.

You can also enable **Interactive Demo Mode** under **Setup** (or directly from the Now screen) to preview every phone and watch control immediately.

## Build & Install

Requires **JDK 17** and Android SDK (`compileSdk = 37`).

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
./gradlew :protocol:test :shared-sync:test :wear:testDebugUnitTest :app:assembleDebug :wear:assembleDebug

# Install phone APK
adb -s <phone-serial> install -r app/build/outputs/apk/debug/app-debug.apk

# Install Wear OS companion APK (same applicationId for Wear Data Layer sync)
adb -s <watch-serial> install -r wear/build/outputs/apk/debug/wear-debug.apk
```

## Tasker / Automation Intents

Enable **External Tasker / Intent API** in **Setup → Home Assistant & Tasker**, then send explicit broadcasts to package `com.openhear.app`:

- `com.openhear.app.ACTION_TOGGLE_MUTE` / `ACTION_MUTE` / `ACTION_UNMUTE`
- `com.openhear.app.ACTION_VOLUME_UP` / `ACTION_VOLUME_DOWN`
- `com.openhear.app.ACTION_SET_VOLUME` (`--ei step 9`, range `1..13`)
- `com.openhear.app.ACTION_SET_PROGRAM` (`--ei index 0`)
- `com.openhear.app.ACTION_NEXT_PROGRAM`
- `com.openhear.app.ACTION_APPLY_SCENE` (`--es name "Quiet Office"`)
- `com.openhear.app.ACTION_TOGGLE_PRESET` (`--es preset SPEECH_CLARITY`)
- `com.openhear.app.ACTION_SET_EQ` (`--ei bass -2 --ei middle 3 --ei treble 4`)
- `com.openhear.app.ACTION_RESET_SOUND`
- `com.openhear.app.ACTION_TOGGLE_LIVE_LISTEN`
- `com.openhear.app.ACTION_RECONNECT`

## License

MIT — see [LICENSE](LICENSE) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
