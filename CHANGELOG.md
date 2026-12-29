# Changelog

All notable changes to OpenHear are documented in this file.  
GitHub Releases automatically pull the matching `## vX.Y.Z` section into **What's New**.

## v1.5.13

- **Update existing scenes with live hearing aid settings**: added a **Use current aid settings** action inside **Scenes → Edit Scene** (with a live preview, per-category value labels, and an **Undo** button before tapping Save) so you can overwrite an existing scene's EQ, Pro bands, preset, Sound Enhancer filters, program, and L/R volumes in place while preserving its name, icon, color, automation triggers, startup-scene link, and Live Update / Wear OS pins. Also prefers a non-CROS aid when capturing live scene settings and immediately refreshes the Live Update pill & Wear OS upon saving.

## v1.5.12

- **Upgraded Read-only Handle Inspector (Diagnostics)**:
  - Added a **Left / Right ear selector** with independent per-ear result storage so scanning both aids never overwrites or mixes results.
  - Added **`75..127`** and **`1..127`** safe read-only range scans (using the verified `0x04` read opcode only, keeping `H49`, `H53`, `H73`, and `H74` blocked on both single reads and range scans) plus expanded **`Known 35..72`** and increased the per-handle read timeout (`950 ms` → `1.8 s`) with paced retries so mid-range handles aren't dropped mid-scan.
  - Added **Save Baseline** and **Diff** view with compact byte-offset highlighting (`@[bytes ...]`) for comparing Left vs Right, idle vs streaming, or before/after changes, an optional **Errors** toggle to inspect error/timeout/blocked handles inline, and one-tap **Copy** for formatted dumps and diffs.

## v1.5.11

- **Recover cleanly from stalled Android LE Audio / BLE ACL links & make Refresh wake instantly**:
  - Fixed a reconnect-loop race where tapping **Refresh** or receiving `ACTION_ACL_CONNECTED` / `LE_AUDIO_CONNECTION_STATE_CHANGED` was ignored while `superviseAid` slept in backoff (up to 30 s); OpenHear now wakes immediately from backoff on Refresh and on Bluetooth ACL / LE Audio / ASHA connect broadcasts.
  - Hardened `GattClient` and `GnSession` against half-encrypted or unresponsive Android ACL links (`GATT_AUTH_FAIL 137`, `GATT_INSUFFICIENT_ENCRYPTION 15`, and 6 s ATT read timeouts): checked `requireGatt()` before `characteristic(uuid)` (eliminating misleading `"missing characteristic 8b51a2ca-…"` errors when a timed-out read resets GATT), stopped swallowing dead-link errors in optional DIS/BAS reads, skipped redundant pre-auth DIS reads on reconnects, preserved coroutine cancellation in `readBusyRetry`, failed fast on link-encryption errors (`137`/`15`/`5`), and flushed stale GATT caches via `BluetoothGatt.refresh()`.
  - Added **Stalled Bluetooth Link** detection and targeted per-device recovery: surfaces an actionable **Bluetooth link stalled** banner on **Now** (with a 1-tap **Reset Link** button when Shizuku is active or a **Bluetooth** Settings shortcut otherwise) and, when Shizuku is active and no call or media is playing, automatically bounces only the stalled hearing aids via `IBluetooth.disconnectAllEnabledProfiles` / `connectAllEnabledProfiles` (10-minute cooldown, without toggling global Bluetooth or touching watches/other devices).

## v1.5.10

- **Fix Android 17 / Bluetooth APEX GATT busy-lock wedge (Samsung S25 Ultra & updated Bluetooth Mainline devices)**: Android's Bluetooth APEX (`GattUtil.LE_AUDIO_SERVICE_UUIDS`) restricts all 8 LE Audio GATT services — including BASS (`0x184F`) — to `BLUETOOTH_PRIVILEGED`. Attempting an unprivileged GATT read of `0x2BC8` (`BASS_RECEIVE_STATE`) throws `SecurityException` *after* `BluetoothGatt.readCharacteristic()` sets `mDeviceBusy = true`, and `BluetoothGatt` only resets `mDeviceBusy` on `RemoteException`, permanently wedging every subsequent volume, program, scene, EQ, and battery command (`prior command is not finished` / `write rejected (201)`) while both aids still appear connected. OpenHear now detects Auracast (`0x184F`) support strictly from the locally discovered service list, blocks unprivileged GATT I/O on restricted LE Audio service UUIDs in `GattPolicy`, checks `writeDescriptor()` return codes on API 33+, automatically resets and reconnects any `BluetoothGatt` instance whose busy lock wedges, and preserves the active Live Update pill notification across `onStartCommand()` resumes.

## v1.5.9

- **Fix mid-call hearing-aid hijack after a brief BLE drop/reconnect**: while hearing-aid audio is suppressed (both Media & Calls off, Media off outside a call, or Calls off during a call), OpenHear now also locks `BluetoothProfile.LE_AUDIO` / `HEARING_AID` `connectionPolicy = CONNECTION_POLICY_FORBIDDEN` across both binaural ears via Shizuku (`BLUETOOTH_PRIVILEGED`) and tracks locked profiles across restarts — preventing Android's `BluetoothActiveDeviceManager` from auto-activating the hearing aids and triggering `AudioModeSession.overrideRequestedRoute` when an ear momentarily drops (`0x08`) and reconnects mid-call, while keeping GN `0xFEFE` BLE control live and automatically re-allowing the hearing aids once Car Bluetooth or other earbuds disconnect.

## v1.5.8

- **Fix Media OFF being bypassed by camera / WebRTC apps (UniFi Protect, Home Assistant, etc.) when Calls are ON**: deactivate the hearing aids' Bluetooth LE Audio / ASHA active-device slot whenever **Media audio** is turned off during normal or non-call app sessions (so apps calling `MODE_IN_COMMUNICATION` + `setCommunicationDevice(ble_headset)` while playing `USAGE_MEDIA` streams cannot hijack audio back onto the hearing aids), and reactivate it immediately (`0 ms`) only when a genuine phone call (`MODE_RINGTONE` / `MODE_IN_CALL`), Telecom VoIP call (`ITelecomService.isInCall` / `isRinging` — Google Meet, WhatsApp, Teams, etc.), or non-media `USAGE_VOICE_COMMUNICATION` call starts — then re-suppress after the call ends, while keeping GN `0xFEFE` BLE control connected and leaving Car Bluetooth / wired headsets untouched.

## v1.5.7 (Wear v1.4.2)

- **Larger, legible Wear OS widget & tile buttons (`Wear v1.4.2`)**: removed duplicate outer padding inside `WearWidgetDocument` (which already applies Wear OS host safe insets around `TILE_COMPAT`, `LARGE`, and `SMALL` containers) and the redundant battery header on **Audio & Scenes**, tripling button height (~`60 dp` tall) with centered crisp icons, bold **Media / Calls** + **Aids / Phone** labels, larger colored **Scene** tiles, higher OLED contrast, and full-width chunky volume / Next Program buttons on **OpenHear Controls**.

## v1.5.6 (Wear v1.4.1)

- **Fix Wear OS widgets not appearing on Pixel Watch & Watch companion app (`Wear v1.4.1`)**:
  - Declared `androidx.wear.tiles.action.BIND_TILE_PROVIDER`, `androidx.wear.tiles.PREVIEW` (`400×400` round-safe tile previews), `android:icon`, and `android:description` alongside `BIND_WIDGET_PROVIDER` on both **Audio & Scenes** and **OpenHear Controls** (`GlanceWearWidgetService` natively bridges both), plus `<uses-library android:name="com.google.android.wearable" android:required="false" />`.
  - Fixed `<wearwidget-provider>` XML attributes (`label`, `description`, `icon`) to use unprefixed attribute names required by `WearWidgetProviderInfoXmlParser`.
  - Handled `ContainerInfo.CONTAINER_TYPE_TILE_COMPAT` with round-bezel safe padding and a top L/R battery readout so both widgets render full interactive controls in the Wear OS tile carousel as well as `SMALL` and `LARGE` widget slots.

## v1.5.5

- **Fix Phone calls / Google Meet / VoIP snapping back to hearing aids on Android 17**: added live `BluetoothLeAudio` / `BluetoothHearingAid` active-device suppression paired with `OnModeChangedListener`, `OnCommunicationDeviceChangedListener`, and `ACTION_LE_AUDIO_ACTIVE_DEVICE_CHANGED` watchers — deactivating the hearing aids' active LE Audio slot immediately when both Media & Calls are off or whenever a call, ringtone, Google Meet video call, or VoIP voice session is active while Calls are off (and restoring it automatically after the call ends if Media is on), while keeping GN `0xFEFE` BLE control connected and leaving Car Bluetooth, wired headsets, and other earbuds untouched.

## v1.5.4 (Wear v1.4.0)

- **Wear OS `Audio & Scenes` All-in-One Widget (`v1.4.0`)**: added a new Glance Wear Remote Compose widget combining 1-tap **Media audio** and **Phone calls** hearing-aid routing toggles with direct **Scene** buttons (using each scene's real colored badge icon) all on one widget — in both **`LARGE`** (`Media` + `Calls` on top, up to 3 direct 1-tap scenes or `Next` cycle on bottom, falling back to hardware programs if no scenes are saved) and **`SMALL`** (`Media` | `Calls` | `Scene` cycle bar) sizes, with instant optimistic state updates alongside the existing **OpenHear Controls** widget.

## v1.5.3

- **Fix binaural LE Audio CSIP routing & stuck Media toggle**: always pass canonical 3-argument `AudioDeviceAttributes` to `IAudioService` (working around Android's `AudioDeviceInventory` `.equals()` mismatch that left removed entries stuck), apply Media/Calls routing to **both** Left and Right CSIP ears so lead swaps never bypass a disabled channel, automatically purge legacy stale non-default entries on startup/enable, serialize routing updates, and treat `Settings.Secure` as the authoritative source of truth.

## v1.5.2

- **Fix Shizuku `settings get` pipe deadlock**: recycled the Binder `Parcel` (which held a duplicated write FD to stdout) and switched to single-line reads before draining the pipe, plus applied `IAudioService` routing before settings readback and cleared `busyChannel` unconditionally in `finally` so Media & Calls toggles stay instant and responsive in both directions.

## v1.5.1

- **Fix Media & Phone Call toggle state sync on Android 14–17**: read `hearing_aid_media_routing` and `hearing_aid_call_routing` via Shizuku's `settings` Binder IPC and live `IAudioService` strategy queries (`getNonDefaultDevicesForStrategy` / `getPreferredDevicesForStrategy`) instead of unprivileged `Settings.Secure.getInt` (which Android 14+ blocks on non-`@Readable` hidden keys), so toggling Media and Calls switches cleanly between **Hearing aids** and **Phone** in both directions across Now, the Live Update overlay, Quick Settings tiles, and Wear OS.

## v1.5.0

- **Quick Media & Phone Call Audio Routing Controls**: toggle whether **Media audio** and **Phone calls** route to your hearing aids or stay on your phone speaker/earpiece — right from the **Now** home screen, the **Live Update quick overlay**, **2 new Android Quick Settings tiles** (*Aid Media Audio* and *Aid Phone Calls*), and **Wear OS `v1.3.0`** (Page 2 *Audio & Sound*).
- **Optional Shizuku bridge for instant 1-tap toggles**: when Shizuku (UID 2000) is active and authorized, OpenHear updates Android's Hearing Device audio routing (`hearing_aid_media_routing` / `hearing_aid_call_routing`) and live `AudioService` routing strategies (`setDeviceAsNonDefaultForStrategy` / `setPreferredDevicesForStrategy` / call mic capture preset) in 1 tap, automatically re-enforcing disabled channels after BLE reconnects while leaving car Bluetooth and regular earbuds unaffected.
- **Graceful non-Shizuku fallback**: live routing state is always displayed with zero extra permissions; without Shizuku, tapping any Media/Calls toggle opens Android's native Hearing Devices settings screen directly. Manage bridge status and authorization in **Setup → Audio Routing**.

## v1.4.2

- **Floating Navigation Bar (Phone)**: replaced the docked bottom bar with an elevated floating pill dock centered above the system gesture bar, featuring animated active-tab pills, adaptive Light/Dark/OLED/Wallpaper contrast, tactile haptics, a subtle bottom edge fade scrim, and extra bottom scroll clearance across every screen.
- **Wear OS `v1.2.1` — Scenes before Programs**: reordered Page 1 so your saved **Scenes** appear first at the top, followed by hardware **Programs** underneath (falling back to Programs at the top when no scenes are saved).

## v1.4.1

- **Settings Backup & Restore** (`Setup → Backup & Restore`): export and restore all app preferences, theme & appearance choices, custom program names/icons, Live Update pill settings, startup scene config, saved scenes (including Pro 10-band EQ, enhancer filters & automation rules), and button mappings as a portable JSON file via Android's Storage Access Framework (no storage permissions required).
- **Sensitive data control**: optional toggle (*Include webhooks & broadcast codes*) strips Home Assistant URL/token, button webhook, and saved Auracast passwords before sharing; restoring a sanitized backup preserves your device's existing webhooks and codes.
- **Pre-restore preview & scene modes**: review backup version, date, appearance, and counts before applying, with **Replace** or **Merge** scene modes and full schema/range validation.
- **Instant cross-device sync**: restoring a backup immediately updates the Sound Studio UI, Live Update pill, Home Screen widget, and Wear OS companion.
- Android Keystore BLE bonds stay hardware-sealed on-device and are intentionally excluded from backups.

## v1.4.0

- **Capability-based feature hiding**: automatically hides controls unsupported by your connected hearing aids — including Tinnitus Sound Generator whenever `handle 19` bit 0 is off (across phone, watch, scene capture, and Aid Details), plus Auracast (`0x184F` BASS), Ear Tap Controls, In-Ear Chime, Buttons/Sound tabs, Receiver alerts, and split-ear controls when unavailable.
- **Appearance & Theming** (`Setup → Appearance`): choose `System`, `Light` (warm alabaster), `Dark` (neutral charcoal), or `OLED` (pure black), Android 12+ Material You `Wallpaper` color or 6 curated two-tone palettes (*Graphite*, *Ocean*, *Sage*, *Copper*, *Crimson*, *Slate*), and `Tonal`, `Outlined`, or `Minimal` surface styles.
- **Refreshed phone UI**: cleaner hardware-control hierarchy with tabular numerals, audiology-standard Left (blue) / Right (coral-red) indicators, hairline dividers, collapsible **Setup → Diagnostics**, and removal of in-app license/attribution footer clutter.
- **Signed GitHub Releases & CI**: automated unit tests, R8-minified builds, and persistent release-key signing for in-place upgrades and Obtainium support.

## v1.3.4

- Collapsed rapid BLE disconnect bursts into single connection incidents in `TelemetryDb` so insights and frequent-drop alerts reflect real link drops rather than duplicate callbacks.

## v1.3.3

- Added an LE Audio reconnect settle delay in `GattClient` and filtered transient disconnect alerts during routine handoffs.

## v1.3.2

- Added `active_scene` and `active_scene_id` to Home Assistant webhook payloads and added a 2-second trailing debounce for discrete state updates.

## v1.3.1 (Wear v1.2.0)

- Redesigned the Wear OS volume page (`LevelIndicator` arc + horizontal `[−] 9 [+]` dial with zero `TimeText`/pager overlap) and added rotary-crown volume control with haptic detents.
- Added the tap-to-cycle **Aid Scene** watch face complication with colored scene icons, shared favorite-scene ordering with the phone's Live Update pill, and active scene highlighting on Wear OS.

## v1.3.0

- Added the pure public-API **Auracast Broadcast Hub** (`Tools → Auracast`): BLE Extended Advertising scanner (`0x1852`/`0x1856`/`0x30`), read-only `0x184F`/`0x2BC8` BASS receiver monitor, saved encrypted broadcast codes, and 1-tap native `BLUETOOTH:UUID:184F` join URIs.
