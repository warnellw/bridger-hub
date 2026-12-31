<h1>
  <img src="assets/logo.svg" width="44" height="44" align="absmiddle" alt="Bridger Hub logo" />
  &nbsp;Bridger Hub
</h1>

**[Live Product Page &amp; Interactive Preview](https://warnellw.github.io/bridger-hub/)** · **[Download Latest APK (v1.0.1)](https://github.com/warnellw/bridger-hub/releases/latest)**

**Bridger Hub** turns a dedicated Android phone paired with a Bluetooth Link2Cell cordless base station (such as a Panasonic `KX-TG` system) into a **24/7 smart countertop home-phone hub and Google Voice bridge**.

Built in pure Kotlin with **zero third-party or AndroidX dependencies** (`minSdk 34`, `compileSdk`/`targetSdk 37`).

---

## Features

### Cordless Handset → Google Voice Dialer Bridge
- **Telecom `ConnectionService` Interception:** Registers a `CAPABILITY_CALL_PROVIDER` PhoneAccount (`bridger_hub_account`) to intercept Bluetooth HFP outgoing calls from cordless handsets, cleanly tears down the dummy Telecom connection, and hands the number off to Google Voice.
- **Fast Wake & Unlock Trampoline:** Wakes the screen and dismisses non-secure lockscreens in parallel with the configurable HFP teardown delay (default `400ms`) so handsets connect without timing out.
- **Scoped Auto-Dial Accessibility Service:** Strictly scoped to `com.google.android.apps.googlevoice`, verifies the dialed number matches the target, dismisses an accidentally open navigation drawer if needed, and taps **Place call** once.
- **Custom Short Codes:** Map memorable short codes (e.g. `1`, `911`, speed dials) to full 10-digit phone numbers before handoff.

### Always-On AMOLED Hub Display (Screen Saver + 1-Tap Fullscreen)
- **Built-in Android Screen Saver (`DreamService`) & Manual Launch:** Automatically starts while charging and adapts dynamically between portrait and landscape layouts.
- **Live Weather & In-Hub Forecast:** Uses the keyless [Open-Meteo](https://open-meteo.com/) API (only when a ZIP or city is configured) to display current conditions, High/Low, and local sunrise/sunset. Tap the weather line for an in-Hub **Next 12 Hours + 4-Day Outlook** overlay without leaving the Screen Saver.
- **Voicemail & Missed Calls Kiosk:** Watches Google Voice notifications (`NotificationListenerService`) to display unread counts and caller previews. Tap either tile to inspect transcripts, formatted caller phone numbers (for easy handset redial), **Call Back**, **Dismiss**, or **Open Voice**.
- **OLED Burn-In Protection:**
  - Pure `#000000` AMOLED background with softer OLED-friendly typography.
  - 60-second pixel drift (`±24px` X / `±20px` Y) including a subtle border shift.
  - **15-minute automatic layout flip** (Left ↔ Right with mirrored text alignment in landscape; Top ↔ Bottom in portrait).
  - **Ambient Light Auto-Brightness** capped at `60%` max (`8%–60%`) to avoid daytime high-brightness wear.
- **Night Mode & Quiet Hours:** Supports automatic **Sunset – Sunrise** (from local weather data) or a **Custom** schedule, dims to `1%–50%` overnight, optionally pauses screen-edge & rear-LED flashing, and includes a **Blackout screen overnight** mode (pure `#000000`, tap anywhere to peek for 20 seconds).

### Alerts, Health Safeguards & Widget
- **Rear Camera Flash LED Voicemail Alert:** Uses API 33+ hardware torch strength dimming (45 levels on Pixel 6a) with configurable brightness, repeat interval, and Blink / Double / Slow Pulse / Fast Pulse patterns.
- **24/7 Appliance Health Alerts:** Displays an instant Hub banner if the charger is unplugged, battery drops ≤20%, Bluetooth HFP disconnects, or Wi-Fi goes offline, and plays a gentle chime if a critical outage persists for >2 minutes (silenced during Night Mode).
- **Home Screen Widget:** Resizable 4×2 Material 3 widget showing Bridge readiness, Bluetooth HFP device, Wi-Fi status, unread voicemails, and last bridged call.

---

## Project Structure

```text
app/src/main/java/com/local/bridgerhub/
├── BridgeConnectionService.kt      # Telecom ConnectionService for HFP dial interception
├── BridgeDreamService.kt           # Android Screen Saver (DreamService) host
├── BridgeState.kt                  # SharedPreferences state, night schedule, rotating log
├── BridgeStatusWidgetProvider.kt   # 4×2 Material 3 home screen widget
├── HandoffCoordinator.kt           # Short-code rewrite + parallel wake/Google Voice launch
├── HealthAlertMonitor.kt           # 24/7 BT/Wi-Fi/battery disconnect monitor & chime
├── HubDisplayActivity.kt           # Fullscreen manual Always-On Hub Display
├── HubDisplayController.kt         # Shared AMOLED Hub UI, overlays, burn-in & lux logic
├── HubDisplayHost.kt               # Dynamic portrait/landscape layout switcher
├── MainActivity.kt                 # 4-tab Material 3 UI (Home, Hub, Dialer, Setup)
├── PhoneAccountRegistrar.kt        # Registers CAPABILITY_CALL_PROVIDER PhoneAccount
├── ShortCodeStore.kt               # Persisted custom short code → number mappings
├── SystemStateReceiver.kt          # Boot & Bluetooth HFP broadcast receiver
├── SystemStatusMonitor.kt          # Live BT, Wi-Fi, battery & permission status capture
├── VoiceClickAccessibilityService.kt # Scoped Google Voice Place Call auto-tapper
├── VoicemailFlashController.kt     # Hardware-dimmed rear torch pulse controller
├── VoicemailNotificationListener.kt # Google Voice voicemail & missed call extractor
├── WakeTrampolineActivity.kt       # Translucent screen-wake & keyguard-dismiss trampoline
└── WeatherService.kt               # Keyless Open-Meteo weather, forecast & sun times
```

---

## Building & Installing

### Prerequisites
- **JDK 21**
- **Android SDK** (Platform `37`, Build-Tools `37.0.0`, Platform-Tools / `adb`)
- Create a `local.properties` file in the repository root pointing to your Android SDK:
  ```properties
  sdk.dir=/path/to/android-sdk
  ```

### Build & Install via Gradle
```bash
./gradlew installDebug
```

### Quick ADB Setup (Optional)
After installing on a USB-connected device, you can grant permissions and bind system services directly via `adb`:

```bash
adb shell pm grant com.local.bridgerhub android.permission.READ_PHONE_NUMBERS
adb shell pm grant com.local.bridgerhub android.permission.BLUETOOTH_CONNECT
adb shell appops set com.local.bridgerhub SYSTEM_ALERT_WINDOW allow
adb shell dumpsys deviceidle whitelist +com.local.bridgerhub
adb shell settings put secure enabled_accessibility_services com.local.bridgerhub/com.local.bridgerhub.VoiceClickAccessibilityService
adb shell settings put secure accessibility_enabled 1
adb shell cmd notification allow_listener com.local.bridgerhub/com.local.bridgerhub.VoicemailNotificationListener
adb shell settings put secure screensaver_enabled 1
adb shell settings put secure screensaver_activate_on_sleep 1
adb shell settings put secure screensaver_components com.local.bridgerhub/com.local.bridgerhub.BridgeDreamService
```

After launching **Bridger Hub** once so the PhoneAccount registers, enable it as the default outgoing account:

```bash
adb shell telecom set-phone-account-enabled com.local.bridgerhub/com.local.bridgerhub.BridgeConnectionService bridger_hub_account 0 true
adb shell telecom set-user-selected-outgoing-phone-account com.local.bridgerhub/com.local.bridgerhub.BridgeConnectionService bridger_hub_account 0
```
