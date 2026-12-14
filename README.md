# Bridge Personal (iPhone ↔ Galaxy Watch 7)

Личный открытый мост между **iPhone (iOS)** и **Samsung Galaxy Watch 7 (Wear OS 5)** без Mac и без ограничений сторов.

## Структура
- [`protocol/protocol_spec.md`](protocol/protocol_spec.md) — спецификация BLE GATT, ANCS/AMS, L2CAP CoC и турбо-передачи фото по локальному HTTP.
- [`wear/`](wear/) — приложение для Galaxy Watch 7 (Kotlin + Jetpack Compose for Wear OS).
- [`ios/`](ios/) — приложение для iPhone (Swift + SwiftUI + CoreBluetooth + HealthKit), собирается через XcodeGen + GitHub Actions (`macos-latest`).
- [`.github/workflows/`](.github/workflows/) — CI-сборка `.ipa` и `.apk`.

## Сборка и установка
1. **iOS (`.ipa`):** пуш в GitHub запускает `.github/workflows/build-ios.yml`. Скачайте артефакт `BridgeApp-unsigned.ipa` и установите на iPhone через **SideStore**, **AltStore** или **Sideloadly** с Windows.
2. **Wear OS (`.apk`):** скачайте артефакт `app-debug.apk` из `.github/workflows/build-wear.yml` (или соберите локально `./gradlew assembleDebug`) и установите на часы по Wi-Fi:
   ```powershell
   adb pair <WATCH_IP>:<PAIR_PORT>
   adb connect <WATCH_IP>:<CONNECT_PORT>
   adb install -r app-debug.apk
   ```
