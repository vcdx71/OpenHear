# OpenHear

A fast, local-first Android and Wear OS replacement for the **ReSound Smart 3D** hearing aid app — no vendor account, no cloud telemetry, no ads, and ~4.5 MB minified instead of ~143 MB.

> **Current versions:** Phone `:app` **`v1.5.13`** (`versionCode 30`, ~4.6 MB release APK) · Watch `:wear` **`v1.4.2`** (`versionCode 8`, ~3.8 MB release APK)  
> **Hardware verified:** ReSound `SN960S-DRWC` (Tier 9 / Top, GN Protocol `5.1`, `sec v2`, `MIC=true`, LE Audio / BASS `0x184F`) on Android 17 (API 37) and Wear OS.

---

## Highlights & Feature Guide

### 1. Now (Home Dashboard)
- **Live dual-ear status cards**: exact Bluetooth SIG Battery Service (`BAS 0x180F` / `0x2A19`) percentage with coarse GN (`1–10`) fallback, estimated remaining wear hours (computed from local discharge curve), charger/full/active `hiState`, RSSI, and active streaming state.
- **Volume Deck**: linked or split Left/Right controls, instant mute/unmute, and a toggle between:
  - **13-step standard** attenuation (`1..13`, matching ReSound Smart 3D)
  - **255-step fine** raw mic attenuation (`1..255` continuous slider with `±4` micro-step buttons)
- **Quick Media & Phone Call Audio Routing**: side-by-side **Media** and **Calls** toggle pills directly below the ear status cards to switch audio between your hearing aids and phone speaker/earpiece. Uses an optional **Shizuku (UID 2000)** bridge (`IAudioService` strategy routing + `Settings.Secure` sync + auto-reconcile on BLE reconnect) for instant 1-tap toggles, falling back cleanly to Android's native Hearing Devices settings when Shizuku isn't active.
- **Programs & Pinned Scenes**: 1-tap switching across hardware program slots (`P1..Pn`) with custom display names/icons, plus pinned scene shortcuts.
- **Streaming controls**: active stream volume and mix-in controls (*Stream Focus* / *Hear Surroundings*) when streaming.
- **Aid Detail Sheet** (tap either ear card): manufacturer, model, firmware, hardware revision, serial, GN protocol version, feature tier, hex-formatted `PRODUCT_ID` (`H13`), GATT service UUID list, **CRC-8 RIE receiver wire health** (`H37` power rating & tube length), **per-ear program override chips** (`P1..Pn`), single-ear **Chirp**, **RSSI read**, **Reconnect**, and **Forget GN Bond**.

### 2. Sound Studio & Unlocked Pro DSP
- **3-band EQ** (`Bass`, `Middle`, `Treble`, `-6..+6 dB`) and quick **Focus Presets** (*Speech Clarity*, *Noise Filter*, *Hear Everyone*, etc.) with automatic before-state restoration.
- **Pro DSP Mode** (toggleable chip in Sound Studio — unlocks clinic-level `handle 36` parameters hidden by Smart 3D):
  - **Impulse Noise Reduction** (`8..11`: Off / Mild / Moderate / Strong) — independent of your audiologist's MPO safety limiter.
  - **7-step Noise Reduction** (`12..18`, plus `20` Auto if fitted), exposing intermediate `V. mild` (`13`) and `Mod−` (`15`).
  - **Unbundled Directionality ("Mic beam", `4..7`) & Speech Band (`0..3`)** — Smart 3D normally locks these into a single *Speech focus* row (and hides *Speech band* completely on beamformer programs like P2).
  - **Dynamic Noise Reduction (DNR)** (`56..58`, plus optional `Off` `55` in Pro mode).
  - **Wind Noise Reduction** (`51..54`: Off / Mild / Moderate / Strong).

  | Smart 3D "Speech focus" | Mic beam (`4..7`) | Speech band (`0..3`) |
  | --- | --- | --- |
  | **Auto** | Dynamic (`7`) | Medium (`1`) |
  | **Wide** | Wide (`6`) | Mild (`2`) *(or Low `3`)* |
  | **Medium** | Medium (`5`) | Medium (`1`) |
  | **Narrow** | Narrow (`4`) | High (`0`) |

- **Per-ear scope selector** (`Both` / `Left` / `Right`): apply EQ, presets, Sound Enhancer filters, tinnitus tweaks, or reset asymmetrically to a single ear.
- **Experimental Crossover & 10-Band Offsets**: edit low/mid and mid/high crossover nibbles (`0..7`) and the 10 raw per-band bytes (`-6..+6` guard) in `H28` with live raw hex readouts for `H28` and `H36`.
- **Tinnitus Sound Generator (TSG)**: variation, nature sound, high-pass, and low-pass controls — automatically hidden across phone, watch, scene capture, and Aid Details whenever the active program does not have tinnitus relief enabled in fitting (`handle 19` bit 0).
- **Hardware Capability Filtering (`AidCapabilities`)**: controls and tabs unsupported by the connected hearing aids stay hidden automatically — including Tinnitus (when `H19` is off), Auracast (when `0x184F` BASS is absent), Ear Tap Controls (when `H66` exposes no call/program tap bits), In-Ear Chime / confirmation beep (on non-melody or read-only protocols), Buttons / Sound tabs (on legacy protocols), Receiver alerts (on non-RIE aids), and split-ear controls (on single-ear fittings).
- **Audiologist Fitting Snapshot**: on first connect (and whenever `LAST_FITTED_ID` `H26` changes after a clinic visit), OpenHear saves the raw clinic `H28` + `H36` blobs locally so **Reset** cleanly restores your exact prescription baseline.
- **Ambient dB SPL Meter & Live Listen**: real-time room loudness meter with filter suggestions, plus phone-as-remote-mic audio forwarding.

### 3. Scenes & Auto-Apply on Connect
- **Scene snapshots**: save any combination of Program, L/R volumes, 3-band EQ, **Pro 10-band / crossover**, active preset, and **Sound Enhancer filters** (with captured filter preview in the Save/Edit dialog and card subtitles such as `INR Off`).
- **Single-write batched Sound Enhancer apply**: folds all enhancer positions into one verified `STANDARD_FEATURES` (`H35`/`H36`) write + read-back per ear instead of sequential writes/beeps.
- **Live Active Scene detection**: tracks the applied scene and auto-detects matching scenes straight from live RAM bytes after app restarts. Ignores volume drift so nudging volume keeps the active scene highlighted.
- **Auto-apply startup scene on connect** *(solves ReSound resetting live `H28`/`H36` RAM tweaks on charger power-cycle)*:
  - Dedicated **Auto-apply on connect** card at the top of **Scenes** + quick switch inside the **Save / Edit Scene** dialog.
  - **Smart charger / reboot detection** (`Only after charger / reboot`, ON by default): triggers silently after a `2.5 s` dual-ear debounce when an aid exits the charger (`hiState`), drops with GATT `19` (remote power-off), was offline ≥ 2 min, or its live `H28`/`H36` bytes match the saved clinic fitting baseline — while **skipping brief mid-day BLE drops** (e.g. `status 8`) so manual volume/program changes stay intact.
  - **Per-ear catch-up**: if only one aid reboots or reconnects late, only the non-matching aid is written.
  - Toggle `Only after charger / reboot` OFF to enforce the startup scene on every reconnect.
- **Smart Automation Rules**: optional GPS geofence (custom radius), Wi-Fi SSID matching, and time-of-day / day-of-week schedules evaluated every 60 s with a 10-minute cooldown.

### 4. Android 16 / 17 Native Live Update Pill (Camera Island)
Implemented with the official Android 16+ / 17 public Live Updates API (`POST_PROMOTED_NOTIFICATIONS`, `Notification.ProgressStyle`, `setShortCriticalText`, and API 37 `Notification.Action` style/emphasis hints):
- **Phone-only (`FLAG_LOCAL_ONLY`)**: stays on your phone's status bar / camera cutout / lock screen without bridging a duplicate Live Activity to Wear OS. One-off alerts (low battery, receiver warning, frequent BLE drops) still bridge to the watch.
- **Silent default-importance channel** (`openhear_live_update`): zero sound/vibration while meeting Android's promotion requirements (`FLAG_PROMOTED_ONGOING`). Waits until real volume/program loads before promoting so the chip never flashes stale defaults.
- **Pop-out header & progress bar**: displays `OpenHear · <Active Scene or Program>`, L/R battery %, program name, live mic volume (or active Auracast broadcast), and a live volume progress bar with mute / volume-up end icons.
- **Customizable in Setup → Live Update Pill**:
  - **Camera pill readout**: `Battery %` (`94%`), `Volume` (`V9`), `Program` (`P1`), or `Scene` (first 6 chars) — switches to `MUTE` automatically when muted.
  - **Favorite scenes for pill**: multi-select numbered chips (falls back to pinned scenes if empty).
  - **5 pop-out button layouts**:
    - **`Picker + Vol`** *(default)*: `[Scenes]` `[−]` `[+]` — tapping `[Scenes]` opens a lightweight translucent floating overlay (`QuickSceneActivity`) directly under the camera without leaving your current app (favorite scenes, all-scenes expand, hardware programs, quick **Media** / **Calls** audio routing toggles, mute, and volume bar).
    - **`3 Scene Pills`**: displays your first 3 chosen favorite scenes directly inside the expanded pill (`STYLE_TEXT_ONLY`), highlighting the active one with `EMPHASIS_PRIMARY`.
    - **`Cycle + Vol`**: `[★ Next favorite]` `[−]` `[+]` — rotates strictly through your chosen favorite scenes.
    - **`Prog + Vol`**: `[Next program]` `[−]` `[+]`.
    - **`Mute + Vol`**: `[Mute / Unmute]` `[−]` `[+]` (highlights when muted).
  - **Replace system hearing-aid pill** *(opt-in)*: uses your user-granted `NotificationListenerService` (`MediaBridgeService`) to auto-snooze Android SystemUI's duplicate `HearingDeviceNotificationStartable` capsule while OpenHear's Live Update is actively promoted (if OpenHear's pill is disabled, the system pill returns automatically).

### 5. Tools (`Finder` · `Auracast` · `Insights` · `Buttons`)
- **Finder**:
  - Live 1 Hz dual-ear RSSI proximity radar gauges with distance hints, closer/farther trend chips, and optional phone-speaker Geiger audio ticks.
  - **In-Ear Chime (`H22`)**: `Chirp L`, `Chirp Both`, and `Chirp R` trigger safe confirmation tones (`05 00`) directly from the hearing aid speakers.
  - **Last Seen Locations**: records timestamp, last battery %, and last-known GPS coordinates on disconnect with 1-tap `geo:` Map launch.
- **Auracast Broadcast Hub** *(pure public Android API — no Shizuku or root required)*:
  - **BLE Extended Advertising scanner**: listens with `setLegacy(false)` and `PHY_LE_ALL_SUPPORTED` (`LE 1M / 2M / Coded`) only while the tab is visible. Decodes `0x1852` (24-bit Broadcast ID), `0x1856` (Public Broadcast encryption, `SQ` / `HQ 48 kHz` quality flags, and Generic Audio LTV metadata: Program Info, ISO 639-3 language, audio contexts), and AD type `0x30` (Broadcast Name). Merges split aux packets and prunes stale entries.
  - **1-tap native join**: builds an official Bluetooth SIG `BLUETOOTH:UUID:184F;...;;` Broadcast Audio URI and sends `ACTION_VIEW` to Android's exported `AudioStreamConfirmDialogActivity`, letting Android's `BassClientService` add the broadcast to **both** hearing aids simultaneously.
  - **Saved venue broadcast codes**: prompts for up to 16 UTF-8 bytes on encrypted broadcasts with local password storage and management.
  - **Native Android 17 shortcuts & URI paste**: `Picker & QR` (`android.settings.BLUETOOTH_AUDIO_STREAMS_SETTINGS`), `Share Audio` (`com.android.settings.BLUETOOTH_AUDIO_SHARING_SETTINGS`), and manual `BLUETOOTH:UUID:184F;...;;` paste with live decoded preview.
  - **BASS Capability Detection (`0x184F`)**: detects Auracast receiver support locally from discovered GATT services without reading restricted LE Audio characteristics (which Android 17 / Bluetooth APEX reserves for `BLUETOOTH_PRIVILEGED`).
  - **Demo Preview**: populated with 3 sample transmitters (*Gate B12*, encrypted *Gym TV 4*, *Main Auditorium*) when Demo Mode is enabled.
- **Insights**: local SQLite telemetry (`TelemetryDb`) with 24-hour wear time, dual-ear battery discharge chart, time-by-program breakdown, BLE drop counts, and connection event log.
- **Buttons**: remap physical hearing aid short/long/double button presses to media play/pause/next/prev, phone volume, mute, favorite scene cycling, presets, Live Listen, or a custom webhook. `ButtonEngine` + `Compensation` automatically undo the aid's built-in volume/program change when remapped.

### 6. Wear OS Companion App (`:wear`)
- Built with **Wear Compose Material 3 `1.7.2`** (`AppScaffold`, `HorizontalPagerScaffold`, `TransformingLazyColumn`, `AmbientMode`, guarded `ScrollIndicator`):
  - **Page 0 — Volume**: zero-overlap safe-inset layout (`LevelIndicator` left bezel arc, horizontal `[ − ]  9  [ + ]` dial, active scene color dot, `Mute` & `Both` / `L` / `R` / `Stream` buttons clearly spaced between `TimeText` and pager dots) with **rotary-crown volume control** (`requestFocusOnHierarchyActive` + `onRotaryScrollEvent`, haptic detents, `140 ms` debounced writes).
  - **Page 1 — Scenes & Programs**: saved scenes first (showing each scene's real icon and accent color, with active scene highlighted by a checkmark), followed by hardware program switcher below, plus *Take Back Control* if another app takes over.
  - **Page 2 — Audio & Sound**: quick **Media audio** and **Phone calls** audio routing switches (synced with the phone's Shizuku bridge), stream mix-in toggles, quick focus presets, 3-band EQ cards, Sound Enhancer cycler, tinnitus quick mute, and `EdgeButton` sound reset.
  - **Page 3 — Find Aids & Status**: live 1 Hz RSSI proximity cards with distance-scaled haptic pulses, **Chirp Aids** button (`H22`), firmware/link info, tap-to-reconnect, and sync `EdgeButton`.
- **2 Glance Wear `Remote Compose` Widgets / Tiles** (supporting `SMALL` `448×168` px, `LARGE` `464×288` px, and `TILE_COMPAT` round tile-carousel containers with instant interactive actions):
  - **Audio & Scenes**: all-in-one 1-tap **Media audio** and **Phone calls** hearing-aid routing toggles plus direct 1-tap **Scenes** (with each scene's real colored icon badge, automatic `Next` cycling for 4+ scenes, and hardware-program fallback).
  - **OpenHear Controls**: dual-ear battery readout, mute, `−`/`+` volume controls, and Next Program.
- **Watch Face Complications**:
  - **Aid Battery** (`SHORT_TEXT`, `LONG_TEXT`, `RANGED_VALUE`)
  - **Aid Program** (`SHORT_TEXT`, `LONG_TEXT`)
  - **Aid Scene** (`SHORT_TEXT`, `LONG_TEXT`, `SMALL_IMAGE`, `MONOCHROMATIC_IMAGE`) — renders a `96×96` anti-aliased colored circular badge matching the active scene's real color and icon (with monochrome ambient AOD fallback) and **tap-cycles through your chosen favorite scenes** (shared with phone **Setup → Live Update Pill**), with optimistic instant updates and `1/N` position tags.
- Syncs with `:app` over the **Wearable Data Layer** (both modules share `applicationId = "com.openhear.app"`).

### 7. Appearance, Widgets, Quick Settings & Diagnostics
- **Theming & Appearance** (`Setup → Appearance`):
  - **Theme Mode**: `System` · `Light` (warm alabaster) · `Dark` (neutral charcoal) · `OLED` (pure black), syncing system status/navigation bar contrast automatically.
  - **Color Palette**: Android 12+ `Wallpaper` (Material You dynamic color) plus 6 curated two-tone palettes — **Graphite** *(default)*, **Ocean**, **Sage**, **Copper**, **Crimson**, and **Slate** — with audiology-standard Left (Blue) / Right (Coral-Red) side accents and tabular numerals (`tnum`).
  - **Surface Style**: `Tonal` (borderless soft cards), `Outlined` (crisp hairline borders), or `Minimal` (flat open layout with hairline dividers).
- **Home Screen Widget** (Jetpack Glance Material 3): L/R battery, active program, mute, and volume buttons.
- **5 Quick Settings Tiles**: Mute toggle, Cycle Program, Speech Focus toggle, **Aid Media Audio** routing toggle, and **Aid Phone Calls** routing toggle.
- **Home Assistant Webhook**: optional automatic JSON POST publishing `active_scene`, `active_scene_id`, `active_program`, `volume_step`, `all_muted`, L/R battery/charging/linked/RSSI, and `stream_label` (plus ear-button events) with Bearer token support and *Test Publish*. Discrete state changes publish with a **2 s** trailing debounce; RSSI-only updates stay throttled to 2 minutes.
- **Settings Backup & Restore** (`Setup → Backup & Restore`): portable JSON export/import via Android's Storage Access Framework (zero storage permissions needed) covering all app preferences, theme/appearance, custom program names/icons, Live Update pill config, startup scene, saved scenes (including Pro 10-band / enhancer / automation rules), and button remappings. Includes an opt-out toggle for sensitive webhooks & saved Auracast broadcast codes, a pre-restore preview dialog with **Replace** vs **Merge** scene modes, full schema/range sanitization, and live Wear OS / widget / pill sync after restore. Hardware-sealed Android Keystore BLE bonds are intentionally never exported.
- **Collapsible Diagnostics** (`Setup → Diagnostics`): interactive Demo Mode, live BLE log with 1-tap copy, and Read-Only GN Handle Inspector (single handle read, 1-tap `Known 36..72`, cancellable `1..33` / `35..74` scans with automatic session refresh and reconnect recovery).

---

## Architecture & Tech Stack

```text
OpenHear/
├── protocol/      # Pure-JVM Kotlin: GN BLE 0xFEFE, crypto, DSP guards, Auracast/BASS parsers
├── shared-sync/   # Pure-JVM Kotlin: kotlinx-serialization models & Wear Data Layer contract
├── app/           # Android phone app (minSdk 31, targetSdk 36, compileSdk 37)
└── wear/          # Wear OS companion app (minSdk 30, targetSdk 36, compileSdk 37)
```

| Component | Version |
| --- | --- |
| Gradle / AGP / Kotlin | `9.4.1` / `9.2.1` (built-in Kotlin) / `2.3.20` |
| Compose BOM | `2026.03.01` |
| Glance AppWidget | `1.2.0` |
| Wear Compose M3 | `1.7.2` |
| Glance Wear / Remote Compose | `1.0.0-alpha24` / `1.0.0-alpha25` |
| Wear Complications | `1.3.0` |
| Play Services Wearable / Location | `20.0.1` / `21.4.0` |
| JUnit / Robolectric | `4.13.2` / `4.18.1` |

---

## GN Hearing BLE Protocol (`0xFEFE`) & Safety Boundaries

- **Interoperability**: adapted from [`jooray/i-hear-you`](https://github.com/jooray/i-hear-you) (MIT License). Supports ECDH P-256 one-time boot bonding, hardware-backed Android Keystore session key storage (`BondStore`), and AES-128-CTR + CBC-MAC MIC session framing.
- **Read-only lock on unknown versions**: any unrecognized GN protocol version is locked strictly read-only.
- **Write validation (`SoundWriteGuard`)**: every gain (`H27`/`H28`) and standard feature (`H35`/`H36`) write is validated byte-by-byte against allowed ranges and verified by read-back.
- **Intentionally blocked handles**:
  - `H49` (`START_DFU`) — firmware updates are never initiated.
  - `H53` (`PUSH_BUTTON`) — notify-only.
  - `H73` (`AURACAST_CONTROL`) — control-point (unreadable / write-only).
  - `H74` (`START_FITTING_AUTH_WINDOW`) — clinic fitting lock is never triggered.
- **Kept read-only until bitfields are confirmed**: `H23` (LED) and `H70` (automatic streaming).
- **GN v5.1 handle ceiling**: full `1..120` sweep on `SN960S-DRWC` confirmed zero readable handles above `H74`.
- **What stays in ReSound Smart 3D**: cloud audiologist *ReSound Assist* video/remote fittings, firmware DFU updates, and selfie *Check My Fit*. Keep Smart 3D force-stopped during everyday OpenHear use so it doesn't compete for `0xFEFE`.

> **Privacy note on raw dumps:** Handle `H30` (48-byte undocumented record), `H68` (bonded BT address), and `H69` (bonded serial) may contain device-unique identifiers or pairing material. Do not post those raw values publicly (`Read Known 36..72` intentionally omits `H68`/`H69`).

---

## First-Time Pairing

GN hearing aids allow **one trusted control app at a time** on `0xFEFE`:

1. Pair both hearing aids in **Android Bluetooth Settings** first.
2. Force-stop **ReSound Smart 3D** (shortcut button available in **Setup → Hearing Aid Pairing → Smart 3D Info**).
3. Open **OpenHear → Setup → Hearing Aid Pairing** — OS-bonded aids appear automatically.
4. Tap **Pair** on one aid. When prompted, place it in the charger for ~3 seconds and remove it. OpenHear completes the ECDH P-256 boot bond and seals the key in Android Keystore.
5. Repeat for the other ear.

> **Important when upgrading:** Always install updates with **`adb install -r`**. **Never** run `adb uninstall com.openhear.app` unless you intentionally want to wipe your sealed Keystore session keys and saved audiologist fitting snapshots.

---

## Build, Test & Release

Requires **JDK 17** and Android SDK (`compileSdk = 37`). On macOS with newer default Java (e.g. Zulu 27), explicitly point `JAVA_HOME` at OpenJDK 17.

### Installing Prebuilt Releases (GitHub Releases / Obtainium)

Every tagged release (`v*`) is built, tested, and signed automatically by [`.github/workflows/release.yml`](.github/workflows/release.yml) with a persistent release signing key so upgrades install in-place without wiping Android Keystore hearing aid bonds:

- **Release assets**: `OpenHear-phone-v<ver>.apk`, `OpenHear-wear-v<ver>.apk`, and `SHA256SUMS.txt`.
- **Obtainium**: point Obtainium at this GitHub repository and filter APK asset names by `OpenHear-phone-` (phone) or `OpenHear-wear-` (watch).
- **Release signing certificate (SHA-256)**: `2C:F1:F2:C3:B6:77:02:29:61:44:AF:7D:8C:C7:38:66:12:3C:E1:31:6C:A5:85:AA:D4:D5:91:03:5D:1F:B5:F8`
- **Cutting a new release**: add a `## vX.Y.Z` entry to [CHANGELOG.md](CHANGELOG.md) (pulled automatically into the GitHub Release **What's New** section, with fallback to `README.md` / git commits), bump `versionName` / `versionCode` in `app/build.gradle.kts` (and `wear/build.gradle.kts` when Wear changes), push to `main`, then push a matching tag:
  ```bash
  git tag -a v1.5.13 -m "OpenHear v1.5.13"
  git push origin v1.5.13
  ```

### Building Locally

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
export ANDROID_HOME=~/Library/Android/sdk

# Run all 67 unit tests (AudioRoutingPolicyTest: 15, ProtocolTest: 12, GattPolicyTest: 6, SettingsBackupTest: 5, AuracastTest: 4, HandleInspectorTest: 4, OpenHearAudioScenesWidgetTest: 4, CapabilitiesTest: 3, FavoriteSceneCaptureTest: 3, SceneComplicationTest: 3, SyncContractTest: 3, TelemetryDbTest: 3, OpenHearWearWidgetTest: 2)
./gradlew test

# Build R8-minified release APKs (~4.5 MB phone, ~3.6 MB watch)
# Uses OPENHEAR_KEYSTORE_* env vars when set; otherwise falls back to local debug keystore
./gradlew :app:assembleRelease :wear:assembleRelease

# Stage locally (gitignored)
mkdir -p dist
cp app/build/outputs/apk/release/app-release.apk dist/OpenHear-phone.apk
cp wear/build/outputs/apk/release/wear-release.apk dist/OpenHear-wear.apk

# In-place install (preserves Keystore bonds & fitting snapshots; --user 0 avoids Work Profile duplication)
adb -s <phone-serial> install --user 0 -r dist/OpenHear-phone.apk
adb -s <watch-serial> install -r dist/OpenHear-wear.apk
```

*Note: On Android 16/17, ensure **Show live updates** is allowed for OpenHear (`Setup → Live Update Pill`). For physical button media controls and optional duplicate system-pill snoozing, grant Notification Access to **OpenHear Media Bridge**.*

---

## Tasker / ADB Automation Intents

Enable **External Tasker / Intent API** in **Setup → Home Assistant & Tasker**, then send explicit broadcasts to package `com.openhear.app` (e.g. `adb shell am broadcast -p com.openhear.app -a <action>`):

| Action (`com.openhear.app.*`) | Extras | Description |
| --- | --- | --- |
| `ACTION_TOGGLE_MUTE` | — | Toggle mute on all connected aids |
| `ACTION_MUTE` / `ACTION_UNMUTE` | — | Explicit mute / unmute |
| `ACTION_VOLUME_UP` / `ACTION_VOLUME_DOWN` | — | Step mic volume `+1` / `-1` |
| `ACTION_SET_VOLUME` | `--ei step <1..13>` | Jump mic volume to exact step |
| `ACTION_SET_PROGRAM` | `--ei index <0..3>` | Switch all aids to program index |
| `ACTION_NEXT_PROGRAM` | — | Cycle to next available program |
| `ACTION_APPLY_SCENE` | `--es name "<scene>"` or `--es id "<id>"` | Apply a saved scene |
| `ACTION_CYCLE_SCENE` | — | Rotate through chosen Live Update / pinned scenes |
| `ACTION_TOGGLE_PRESET` | `--es preset SPEECH_CLARITY` | Toggle a quick focus preset on active program |
| `ACTION_SET_EQ` | `--ei bass <-6..6> --ei middle <-6..6> --ei treble <-6..6>` | Set 3-band EQ on active program |
| `ACTION_RESET_SOUND` | — | Restore saved audiologist fitting snapshot on active program |
| `ACTION_CHIRP` | `--es side left\|right\|both` `--ei repeat <1..5>` | Play in-ear confirmation chime (`H22`) |
| `ACTION_TOGGLE_LIVE_LISTEN` | — | Toggle remote microphone forwarding |
| `ACTION_RECONNECT` | — | Force immediate BLE reconnect |

---

## Permissions & Privacy

OpenHear has **no analytics, no crash reporters, no accounts, and no vendor cloud servers**.

- `BLUETOOTH_CONNECT` / `BLUETOOTH_SCAN` (`neverForLocation`) — GN `0xFEFE` control, `BAS`/`DIS`/`BASS` reads, and Auracast Extended Advertising scanning.
- `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_CONNECTED_DEVICE` / `RECEIVE_BOOT_COMPLETED` — keep BLE session, Wear OS sync, and startup-scene auto-apply alive across reboots and upgrades.
- `POST_NOTIFICATIONS` / `POST_PROMOTED_NOTIFICATIONS` — persistent controls, alerts, and Android 16/17 camera-cutout Live Update pill.
- `ACCESS_COARSE_LOCATION` / `ACCESS_FINE_LOCATION` / `ACCESS_WIFI_STATE` / `ACCESS_NETWORK_STATE` — optional last-seen disconnect coordinates, geofence scenes, and Wi-Fi SSID triggers.
- `RECORD_AUDIO` / `MODIFY_AUDIO_SETTINGS` — optional ambient dB SPL meter and Live Listen remote mic.
- `INTERNET` — used **only** if you explicitly configure a Home Assistant or button webhook URL.
- `BIND_NOTIFICATION_LISTENER_SERVICE` (`MediaBridgeService`) — optional; improves media-button remapping and enables opt-in snoozing of the duplicate SystemUI hearing-aid Live Update pill.

---

## Troubleshooting

- **Settings revert after charging**: expected ReSound firmware behavior — live `H28`/`H36` changes live in RAM and reset on power cycle. Configure your preferred scene with **Auto-apply on connect** in **Scenes**.
- **Occasional `status 8` (supervision timeout) drops**: other audio companion apps (e.g. Sony Sound Connect) sometimes probe GATT connections on LE Audio devices during reconnects. OpenHear automatically reconnects with backoff and preserves your live tweaks during brief drops.
- **`TAKEN_OVER` ("Another app active")**: occurs when Smart 3D authenticates against `0xFEFE` (two frame-counter desyncs within 60 s outside a raw handle scan). Force-stop Smart 3D and tap **Take Back Control**.
- **Build fails with Java version error**: verify `java -version` / `JAVA_HOME` points to **JDK 17** (Gradle 9.4.1 / AGP 9.2.1 fails on JDK 27).

---

## Version History

- **Phone `v1.5.13`** — Added **Use current aid settings** inside **Scenes → Edit Scene** (with live summary preview, inline values on each included-setting checkbox, **Undo / Re-capture** before saving, non-CROS lead preference, and immediate Live Update pill / Wear OS sync on save) so existing scenes can be updated in place with tweaked EQ/Pro bands/presets/filters/volume without losing their name, triggers, startup link, or pins (`FavoriteSceneCaptureTest`; 67/67 unit tests passing).
- **Phone `v1.5.12`** — Upgraded Diagnostics' **Read-only Handle Inspector** with a **Left / Right ear picker**, independent per-ear result maps, **`75..127`** and **`1..127`** safe read-only scans (strictly verified `0x04` read opcode with safety blocklist enforced on single reads too), **`1.8 s`** per-handle read timeout to avoid mid-scan drops, **Save Baseline & Diff** with byte-offset change ranges (`@[bytes ...]`), an inline **Errors** filter, formatted dump/diff clipboard copy, and `HandleInspectorTest` (64/64 unit tests passing).
- **Phone `v1.5.11`** — Hardened reconnect and stalled-ACL recovery when Android's LE Audio / BLE link comes up half-encrypted (`GATT_AUTH_FAIL 137` / `GATT_INSUFFICIENT_ENCRYPTION 15`) or ATT-unresponsive: fixed `kickReconnect` / Refresh / `ACTION_ACL_CONNECTED` / `LE_AUDIO_CONNECTION_STATE_CHANGED` to wake immediately out of backoff sleep instead of waiting up to 30 s, eliminated false `"missing characteristic 8b51a2ca-…"` errors when timed-out DIS reads reset GATT, failed fast on link-encryption errors in `GnSession`, flushed stale GATT caches via `BluetoothGatt.refresh()`, added a **Bluetooth link stalled** banner on **Now** with 1-tap per-device Shizuku **Reset Link** (`disconnectAllEnabledProfiles` / `connectAllEnabledProfiles` without toggling global Bluetooth), and added guarded idle-only auto-recovery with a 10-minute cooldown (60/60 unit tests passing).
- **Phone `v1.5.10`** — Fixed hearing-aid controls silently failing on Android 17 / updated Bluetooth APEX devices (e.g. Samsung Galaxy S25 Ultra) where Android restricts BASS (`0x184F`) and other LE Audio GATT services to `BLUETOOTH_PRIVILEGED`, causing `BluetoothGatt.readCharacteristic(0x2BC8)` to leak `mDeviceBusy = true` on `SecurityException` and wedge all subsequent GATT reads/writes (`prior command is not finished` / `write rejected (201)`): guarded restricted LE Audio services in `GattPolicy`, switched Auracast capability detection to local service discovery only, added `BluetoothGatt` busy-lock self-healing reconnect + API 33+ `writeDescriptor` status checking, preserved the active Live Update pill across `onStartCommand()` resumes, and added `GattPolicyTest` (57/57 unit tests passing).
- **Phone `v1.5.9`** — Fixed mid-call hearing-aid route hijacks caused by a momentary BLE supervision timeout (`0x08`) + reconnect by locking `LE_AUDIO` / `HEARING_AID` `connectionPolicy = CONNECTION_POLICY_FORBIDDEN` on both binaural ears via Shizuku (`BLUETOOTH_PRIVILEGED`) whenever suppressed (preventing `BluetoothActiveDeviceManager` from auto-activating the hearing aids and triggering `AudioModeSession.overrideRequestedRoute`), with restart-safe policy restoration, Car Bluetooth disconnect recovery, and GN `0xFEFE` BLE control kept live (54/54 unit tests passing).
- **Phone `v1.5.8`** — Fixed **Media OFF** (with **Calls ON**) being bypassed by camera and WebRTC apps (such as UniFi Protect and Home Assistant) that enter `MODE_IN_COMMUNICATION` and call `setCommunicationDevice(ble_headset)` while playing `USAGE_MEDIA` audio: OpenHear now suppresses the hearing aids' active LE Audio / ASHA slot by default whenever Media is off, reactivates it immediately only for genuine cellular calls, Telecom VoIP calls (`ITelecomService`), or non-media `USAGE_VOICE_COMMUNICATION` calls (`AudioPlaybackCallback`), and re-suppresses after the call ends (53/53 unit tests passing).
- **Phone `v1.5.7` / Wear `v1.4.2`** — Enlarged buttons and restored crisp text labels across both Wear OS **Audio & Scenes** and **OpenHear Controls** widgets/tiles by eliminating double outer padding inside `WearWidgetDocument`'s host safe insets (`TILE_COMPAT` `176×125 dp` usable canvas), centering bold icon + label layouts, boosting OLED contrast, and expanding volume / Next Program targets (52/52 unit tests passing).
- **Phone `v1.5.6` / Wear `v1.4.1`** — Fixed Wear OS **Audio & Scenes** and **OpenHear Controls** widgets not appearing in the watch tile/widget picker or Pixel Watch companion app by declaring `BIND_TILE_PROVIDER` + `androidx.wear.tiles.PREVIEW` (`400×400` round-safe previews) alongside `BIND_WIDGET_PROVIDER`, fixing unprefixed `<wearwidget-provider>` XML metadata (`label`/`description`/`icon`), and supporting `CONTAINER_TYPE_TILE_COMPAT` round-tile layout with verified `WearWidgetProviderInfo` XML parser tests (52/52 unit tests passing).
- **Phone `v1.5.5`** — Fixed Phone calls, Google Meet video calls, mid-call BLE reconnects, and direct VoIP/Assist apps snapping back onto hearing aids on Android 17 by adding call-scoped `BluetoothLeAudio` / `BluetoothHearingAid` active-device suppression (`OnModeChangedListener`, `OnCommunicationDeviceChangedListener`, and `LE_AUDIO_ACTIVE_DEVICE_CHANGED` watchers) with automatic post-call restore and full Car Bluetooth / wired headset preservation (50/50 unit tests passing).
- **Phone `v1.5.4` / Wear `v1.4.0`** — Added the unified Wear OS **Audio & Scenes** Glance Wear Remote Compose widget (`SMALL` 3-tile `Media | Calls | Scene` strip and `LARGE` 2-row `Media` + `Calls` toggles over up to 3 direct 1-tap colored Scene tiles with optimistic updates, program fallback, picker preview PNGs, and `OpenHearAudioScenesWidgetTest`; 48/48 unit tests passing).
- **Phone `v1.5.3`** — Fixed binaural LE Audio CSIP routing and stuck Media toggles by using canonical 3-argument `AudioDeviceAttributes` across both Left and Right ears (avoiding AOSP `AudioDeviceInventory` `.equals()` removal leaks and CSIP lead-swap bypasses), auto-purging legacy stale non-default entries, serializing routing operations, and treating `Settings.Secure` as the authoritative state source (45/45 unit tests passing).
- **Phone `v1.5.2`** — Fixed pipe FD deadlock in Shizuku `settings get` readback by recycling the Binder `Parcel` before reading and using single-line reads, restoring instant bidirectional Media & Phone Call toggles.
- **Phone `v1.5.1`** — Fixed Media & Phone Call routing toggle readback on Android 14–17 by reading hidden `hearing_aid_*_routing` secure settings and live `IAudioService` strategy state through Shizuku instead of unprivileged `Settings.Secure.getInt` (42/42 unit tests passing).
- **Phone `v1.5.0` / Wear `v1.3.0`** — Added quick **Media audio** and **Phone calls** hearing-aid audio routing controls across the **Now** screen, **Live Update quick overlay**, **2 new Android Quick Settings tiles** (*Aid Media Audio* and *Aid Phone Calls*), and **Wear OS** (Page 2 *Audio & Sound*), powered by an optional **Shizuku** Binder bridge (`IAudioService` strategy routing + `Settings.Secure` sync + reconnect re-enforcement) with graceful fallback to Android Hearing Devices settings, a **Setup → Audio Routing** status card, and `AudioRoutingPolicyTest` (40/40 unit tests passing).
- **Phone `v1.4.2` / Wear `v1.2.1`** — Replaced the phone bottom bar with a floating pill navigation dock (animated active pills, adaptive Light/Dark/OLED/Wallpaper surface contrast, bottom edge fade scrim, and full scroll clearance across all tabs) and reordered Wear OS Page 1 so saved **Scenes** appear above hardware **Programs**.
- **Phone `v1.4.1`** — Added portable JSON **Settings Backup & Restore** (`Setup → Backup & Restore`) using Android's Storage Access Framework: backs up and restores app preferences, appearance/theme, custom program names & icons, Live Update pill settings, startup scene, saved scenes (including Pro DSP & automation rules), and button mappings; includes an optional toggle for webhooks & saved Auracast broadcast codes, pre-restore preview dialog with Replace vs Merge scenes, input/schema validation & sanitization, live Wear OS / pill / widget sync, and `SettingsBackupTest` (33/33 unit tests passing).
- **Phone `v1.4.0`** — Strict capability-based feature hiding (`AidCapabilities`: hides Tinnitus whenever `H19` bit 0 is off across phone, watch, scenes, and Aid Details; dynamically hides unsupported Auracast, Ear Tap, In-Ear Chime, Buttons, Sound, Receiver, and split-ear controls), full UI visual refresh (neutral charcoal/OLED/alabaster surfaces, tabular numerals, audiology L/R colors, borderless tonal layout, hairline dividers, collapsible Diagnostics, removed in-app license/attribution footer), new **Setup → Appearance** theming (`System`/`Light`/`Dark`/`OLED`, 6 curated color palettes + Material You Wallpaper, and `Tonal`/`Outlined`/`Minimal` surface styles), and `CapabilitiesTest` (28/28 unit tests passing).
- **Phone `v1.3.4`** — Collapsed rapid BLE burst drop cascades into single connection incidents in `TelemetryDb` with `TelemetryDbTest`.
- **Phone `v1.3.3`** — Added LE Audio reconnect settle delay in `GattClient` and filtered transient disconnect alerts.
- **Phone `v1.3.2`** — Added `active_scene` and `active_scene_id` to Home Assistant webhook payloads and upgraded `maybePublishHomeAssistant()` with a 2 s trailing debounce for discrete state changes.
- **Phone `v1.3.1` / Wear `v1.2.0`** — Redesigned Wear OS volume page (`LevelIndicator` + horizontal `[−]  9  [+]` dial, zero `TimeText`/pager overlap), added rotary-crown volume control with haptic detents and debounce, synced active scene + colors + `quickSceneIds` + `WearCommand.CYCLE_SCENE`, added colored tap-to-cycle **Aid Scene** watch face complication (`SceneIconRenderer`, `HearingAidSceneComplicationService`, `SceneComplicationReceiver`, `SceneComplicationTest`), and highlighted active scene icons/colors on Wear OS.
- **`v1.3.0`** — Pure public-API **Auracast Broadcast Hub** (`Tools → Auracast`), BLE Extended Advertising scanner (`0x1852`/`0x1856`/`0x30`), read-only `0x184F`/`0x2BC8` BASS receiver monitor, saved encrypted broadcast codes, native `BLUETOOTH:UUID:184F` join URIs, and `AuracastTest` suite.
- **`v1.2.4`** — Suppressed initial `"V1"` chip flash before volume loads, suppressed false `TAKEN_OVER` resets during raw handle scans, and added 1-tap `Read Known 36..72`.
- **`v1.2.3`** — Cancellable non-blocking range handle scanner with per-handle session refresh and reconnect auto-resume.
- **`v1.2.2`** — Marked Live Update and fallback ongoing notifications `FLAG_LOCAL_ONLY` so Wear OS does not bridge a duplicate watch Live Activity.
- **`v1.2.1`** — Active scene auto-detection & Live Update display, multi-select favorite scenes for pill, `3 Scene Pills` direct mode, `Scene` chip readout, `QuickSceneActivity` floating overlay, and `Active` scene card badges.
- **`v1.2.0`** — Native Android 16/17 camera-cutout **Live Update pill** (`POST_PROMOTED_NOTIFICATIONS`, `ProgressStyle`, icon-only pill buttons), `ACTION_CYCLE_SCENE`, and opt-in duplicate SystemUI pill snoozer.
- **`v1.1.1`** — **Auto-apply startup scene on connect** with smart charger/reboot detection, per-ear catch-up, single-write batched Sound Enhancer updates, and Pro 10-band scene capture.
- **`v1.1.0`** *(phone & Wear OS)* — Unlocked Pro DSP (`Impulse NR`, unbundled `Mic beam` + `Speech band`, fine `NR`, optional `DNR Off`), per-ear tuning, experimental crossover & 10-band editor, 255-step fine volume, in-ear `Chirp` (phone + watch + Tasker), per-ear program override, hex `PRODUCT_ID`, and read-only handle scanner.
- **`v1.0.0`** — Initial phone + Wear OS release with full GN `0xFEFE` bonding/control, Sound Studio, Scenes, Finder, Insights, Button Remapper, Glance widgets, Quick Settings tiles, Watch Face Complications, Home Assistant webhook, and Tasker intents.

---

## License & Attribution

MIT License — see [LICENSE](LICENSE) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).  
GN Hearing BLE protocol interoperability adapted from [`jooray/i-hear-you`](https://github.com/jooray/i-hear-you) (MIT).
