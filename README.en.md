[🇷🇺 Русский](README.md) | [🇬🇧 English](README.en.md)

# Bridge Personal — Open iPhone ↔ Galaxy Watch 7 Bridge

[![iOS 16+](https://img.shields.io/badge/iOS-16.0+-0A84FF?style=flat-square&logo=apple&logoColor=white)](ios/)
[![Wear OS 5](https://img.shields.io/badge/Wear%20OS-3.5%20%E2%80%93%205.0-30D158?style=flat-square&logo=android&logoColor=white)](wear/)
[![Release](https://img.shields.io/github/v/release/lam0wey/iphone-to-galaxy-watch-bridge?style=flat-square&color=38BDF8)](https://github.com/lam0wey/iphone-to-galaxy-watch-bridge/releases)
[![Build iOS](https://github.com/lam0wey/iphone-to-galaxy-watch-bridge/actions/workflows/build-ios.yml/badge.svg)](https://github.com/lam0wey/iphone-to-galaxy-watch-bridge/actions/workflows/build-ios.yml)
[![Build Wear OS](https://github.com/lam0wey/iphone-to-galaxy-watch-bridge/actions/workflows/build-wear.yml/badge.svg)](https://github.com/lam0wey/iphone-to-galaxy-watch-bridge/actions/workflows/build-wear.yml)

**Bridge Personal** is an open-source local bridge between **iPhone (iOS 16+)** and **Samsung Galaxy Watch 7 (Wear OS 5)** (as well as other Wear OS 3.5+ watches).  
Built as a transparent, privacy-first alternative to closed solutions: zero cloud servers, zero subscriptions, and full Windows-friendly CI builds via GitHub Actions (no Mac required).

---

## Why This Project
Smartwatches and smartphones from different ecosystems are artificially walled off: Apple Watch doesn't work with Android, and Wear OS 5 watches like Galaxy Watch 7 don't support iPhone out of the box.  
**Bridge Personal** connects both platforms directly over **Bluetooth Low Energy (ANCS, AMS, HID, L2CAP CoC)** and **local Wi-Fi** (for fast, offline original photo transfers).

---

## Screenshots

<table>
  <tr>
    <td align="center"><b>iPhone — Watch & L2CAP</b><br><img src="assets/screenshots/app-ios-watch.jpg" width="200" /></td>
    <td align="center"><b>iPhone — Watch Face Studio</b><br><img src="assets/screenshots/app-ios-watchface.jpg" width="200" /></td>
    <td align="center"><b>iPhone — Health & Analytics</b><br><img src="assets/screenshots/app-ios-health.jpg" width="200" /></td>
  </tr>
  <tr>
    <td align="center"><b>iPhone — ECG & Body Composition</b><br><img src="assets/screenshots/app-ios-bioactive.jpg" width="200" /></td>
    <td align="center"><b>iPhone — Offline Photo Transfer</b><br><img src="assets/screenshots/app-ios-photos.jpg" width="200" /></td>
    <td align="center"><b>iPhone — Controls & Backups</b><br><img src="assets/screenshots/app-ios-controls.jpg" width="200" /></td>
  </tr>
  <tr>
    <td align="center" colspan="3"><b>Galaxy Watch 7 — Bridge Watch</b><br><img src="assets/screenshots/app-watch-home.png" width="260" /></td>
  </tr>
</table>

---

## Key Features

### 📱 Calm Notifications, Calls & Media (ANCS + AMS)
* **Real-Time Native iOS Notifications:** Powered by Apple Notification Center Service (`ANCS`) — keeps working even when the iOS app is suspended, with vector icons for **35+ popular apps**.
* **Burst Throttling (Anti-Spam):** Rapid notifications from the same app/chat are grouped in a short window (first one vibrates, subsequent ones quietly update the card and counter).
* **1-Hour Quick Mute from Wrist:** Mute any `bundleId` for 1 hour directly from the watch notification screen, synced with iPhone via `expiresAt`.
* **Large 2FA OTP Preview:** Local parser detects one-time verification codes and displays them in a large monospace font on the watch (never saved to logs or history).
* **Smart Mute All & Per-App Whitelist:** Silence everything with one toggle (newly discovered apps are muted automatically) while keeping chosen exceptions.
* **Media Controls (AMS):** Now-playing track/artist display, play/pause, and next/previous track from your wrist.

### ⌚ System Watch Face (WFF v2), Studio, Tiles & Complications
* **Bridge Studio System Watch Face (`BridgeWatchFace-debug.apk`, WFF v2):** Runs natively on the Galaxy Watch 7 home screen with Always-On Display, 5 layouts (**Modular Pro**, **Numeric Duo**, **Minimal Clean**, **Analog Classic**, **Infograph HUD**), 8 accent colors, and 3 complication slots.
* **iPhone Watch Face Studio:** Pick style, theme (`OLED Black`, `Graphite`, `Deep Blue`, `Obsidian`), accent color, and activity rings on iPhone with live background sync to the system watch face over L2CAP (`PHOTO_IMAGE`).
* **4 Native Complications (`ComplicationDataSourceService`):** iPhone battery, Energy Score, daily water intake, and next alarm.
* **5 Wear OS Tiles** styled after **One UI 6 Watch × watchOS 11**: *Vitals*, *Readiness & Sleep*, *Cardio (VO2 Max)*, *Activity & Water* (with offline `+250 ml` button), and *Workouts*.
* **iOS Widgets (`WidgetKit`):** Home Screen and Lock Screen (`accessoryCircular` / `accessoryRectangular`) widgets with interactive `+250 ml` water logging via `AppIntent`.

### ❤️ Health, BioActive Sensors, Analytics & Automations
* **Unlimited Local History with Rollup + Apple Health:**
  * **0–30 days:** Full raw granularity (all sensor readings, sleep stages, workouts).
  * **31–180 days:** Daily aggregates (avg, min/max, totals).
  * **181+ days:** Weekly and monthly aggregates.
  * Optional sync to **Apple Health** (`HKDevice: Galaxy Watch 7`, deduplicated via `HKMetadataKeySyncIdentifier`).
* **Swift Charts Analytics on iOS:** **Energy Score (0–100)**, **Nocturnal Vitals**, **7-Day Trends**, **Resting HR (RHR)**, **HR Recovery (60s)**, **VO2 Max estimate**, **Sleep Debt**, and 4 sleep stages.
* **Samsung BioActive Sensors (Health Sensor SDK v1.4.1):** **ECG**, **Body Composition (BIA)**, **SpO2**, **HRV (RMSSD)**, **Skin Temperature**, **PPG Respiration**, **Sweat Loss**, and **EDA** — with on-watch guidance, `3-2-1` countdown, and remote start from iPhone.
* **Smart Automations & Battery Efficiency (Exynos W1000):**
  * **Battery Presets:** **Eco**, **Balanced**, and **Max Sensors** synced over L2CAP.
  * **Hardware Off-Body (`TYPE_LOW_LATENCY_OFFBODY_DETECT`):** Stops optical HR blinking and pauses sleep/sweat/workout tracking when the watch is taken off.
  * **Auto-Sleep + Bedtime Dim + Morning Brief** and **Auto-Workout** with auto-sweat and auto-pause.

### 🖼 Uncompressed Photos, Live Camera Viewfinder, Calendar, Weather & QR Wallet
* **Original Photos Offline:** Byte-for-byte **HEIC / JPEG / PNG** batch transfers with **SHA-256** verification and **strict filename ordering** over **Bluetooth L2CAP CoC** or **Wi-Fi Turbo** (local HTTP server on iPhone).
* **Live Camera Viewfinder + BLE HID:** Stream live JPEG camera preview from iPhone to the watch with shutter, 3s timer, and front/rear camera flip.
* **Pocket QR Wallet:** Add cards/tickets (`QR`, `Aztec`, `PDF417`, `Code128`, `EAN-13`) on iPhone, cached offline on the watch with automatic 100% screen brightness while viewing.
* **Calendar (`EventKit`) & Weather (Open-Meteo):** Upcoming events and keyless weather forecast synced to the watch.

### 🎛 Reliability, Diagnostics, Backups & System Integration
* **CoreBluetooth State Restoration + L2CAP Resume:** Recovers connections after iOS background suspension and resumes large transfers from the last confirmed chunk (`transferId`/`offset`).
* **Bridge Diagnostics & Sanitized Log Export:** Live RSSI, uptime, GATT / L2CAP / ANCS / AMS status, soft reconnect, and sanitized log export via iOS Share Sheet.
* **Data Protection & Watch Auto-Backup:** Stored in `Documents` with `.bak` fallback, manual JSON export/import, and daily compressed auto-backup to Galaxy Watch 7 for automatic restore after Sideloadly reinstalls.
* **Interactive Onboarding Checklist, `AppIntents` (Shortcuts / Focus / DND), Smart Reminders, Alarms, Find My iPhone / Watch, and Clipboard Sync.**

---

## Honest Platform Limitations
* **Initial Galaxy Watch 7 Activation:** Wear OS 5 watches cannot be activated from an iPhone — any Android phone is required once for initial setup.
* **Text Replies to Notifications:** iOS ANCS does not allow third-party accessories to send arbitrary text replies to messengers (standard action buttons only).
* **Switching WFF Watch Face Layout:** Wear OS 5 does not allow a third-party app to programmatically switch the layout (`ListConfiguration`) of a system WFF watch face — pick your layout once on the watch (*long press → Customize → Style*), while themes, colors, and rings sync live from iPhone.
* **Apple Stand Ring:** Apple restricts writing `appleStandHour` for third-party apps.

---

## Download Prebuilt Binaries

### Option 1: GitHub Releases (Recommended)
Go to **[Releases](https://github.com/lam0wey/iphone-to-galaxy-watch-bridge/releases)** and download the latest release assets:
* **`BridgeApp-unsigned.ipa`** — for iPhone
* **`BridgeWatch-debug.apk`** — main bridge app for Galaxy Watch 7
* **`BridgeWatchFace-debug.apk`** — Bridge Studio system watch face (WFF v2) for Galaxy Watch 7

### Option 2: GitHub Actions (Latest `main` Builds)
Open **[Actions](https://github.com/lam0wey/iphone-to-galaxy-watch-bridge/actions)**, select the latest successful run (✅) for **Build iOS IPA** / **Build Wear OS APK**, and download the artifacts at the bottom.

---

## Quick Setup

### iPhone (No Mac Required)
1. Sideload `BridgeApp-unsigned.ipa` using **[Sideloadly](https://sideloadly.io/)** or **SideStore** (a free Apple ID works).
2. Trust the developer profile on iPhone: *Settings → General → VPN & Device Management → Trust*.

### Galaxy Watch 7 (Wireless ADB)
1. Enable Developer Options (*Settings → About watch → Software info → tap Software version 7 times*) and turn on **ADB debugging** + **Wireless debugging**.
2. Install both APKs from your PC using [Android Platform Tools](https://developer.android.com/tools/releases/platform-tools):
   ```powershell
   adb pair <IP>:<PAIR_PORT>
   adb connect <IP>:<CONNECT_PORT>
   adb install -r BridgeWatch-debug.apk
   adb install -r BridgeWatchFace-debug.apk
   ```
   *(If updating a build with a different signing key, run `adb uninstall com.bridge.personal.wear` / `adb uninstall com.bridge.personal.wear.wff` first.)*
3. *(For Samsung BioActive sensors — ECG, BIA, SpO2, Skin Temp, PPG, Sweat, Sleep):* on the watch open *Settings → Apps → Health Platform → Version* and tap **10 times** until `[Dev mode]` appears.
4. *(For remote brightness, screen timeout, and DND control from iPhone):*
   ```powershell
   adb shell appops set com.bridge.personal.wear WRITE_SETTINGS allow
   ```

### First Pairing
1. Open **Bridge Watch** on the watch and grant permissions (Bluetooth, Notifications, Sensors, Activity).
2. Open **Bridge Personal** on iPhone, follow the interactive onboarding checklist, accept the pairing prompt, and enable **Share System Notifications** in *iPhone Bluetooth Settings → `(i)` next to the watch*.
3. On the watch home screen, long-press the watch face → **Add watch face** → select **Bridge Studio**.

---

## Repository Structure
```text
├── .github/workflows/       # CI/CD for iOS IPA, Wear OS APKs, and GitHub Releases
├── assets/screenshots/      # iPhone and Galaxy Watch 7 UI screenshots
├── protocol/                # L2CAP CoC binary framing spec (protocol_spec.md)
├── ios/
│   ├── project.yml          # XcodeGen project definition
│   ├── BridgeApp/           # iOS app (CoreBluetooth, ANCS/AMS, HealthKit, Viewfinder, Studio)
│   └── BridgeWidget/        # WidgetKit Extension (Home Screen & Lock Screen widgets)
└── wear/
    ├── app/                 # Wear OS 5 app (L2CAP, BioActive SDK, 5 Tiles, Complications)
    └── watchface/           # Bridge Studio system watch face in WFF v2 (XML, codeless)
```
