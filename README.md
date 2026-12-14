# Bridge Personal (iPhone ↔ Galaxy Watch 7)

Личный открытый мост между **iPhone (iOS 16+)** и **Samsung Galaxy Watch 7 (Wear OS 5)** без Mac, без облаков и без ограничений сторов.

## Возможности
* **Уведомления и медиа:** нативные уведомления iPhone (ANCS) с историей, сбросом в обе стороны, иконками и фильтром по приложениям (Per-app Mute) + управление музыкой (AMS).
* **Здоровье и Apple Health:** сбор шагов, пульса, калорий, дистанции и тренировок на часах (`Google Health Services` + SQLite-очередь) → запись в **Apple Health (HealthKit)** с `HKDevice` (`Galaxy Watch 7`), защищённым буфером при блокировке iPhone, дедупликацией и обратной отправкой дневной суммы на часы.
* **Фото без сжатия и без интернета:** передача оригиналов HEIC/JPEG/PNG байт-в-байт с проверкой SHA-256 по **BLE L2CAP** или в турбо-режиме по локальному HTTP (Personal Hotspot / оффлайн Wi-Fi). Фото сохраняются в приложении и в **стандартной Галерее часов**.
* **Управление и утилиты:** синхронизируемые будильники (с режимом «Только вибрация» и днями недели), пульт камеры iPhone через BLE HID, двусторонний заряд батареи (с пушем о 100% заряде часов), Find My Phone/Watch, буфер обмена, яркость и таймаут экрана часов.

---

## Где скачать готовые `.ipa` и `.apk` (без Mac)

Файлы автоматически собираются в облаке через **GitHub Actions**:

1. Откройте вкладку **Actions**:  
   👉 https://github.com/lam0wey/iphone-to-galaxy-watch-bridge/actions
2. Нажмите на последний успешный запуск (с зелёной галочкой ✅) для **Build iOS IPA** и для **Build Wear OS APK**.
3. Прокрутите страницу запуска в самый низ до блока **Artifacts**:
   * **`BridgeApp-unsigned-ipa`** — скачается ZIP-архив, внутри `BridgeApp-unsigned.ipa` для iPhone.
   * **`BridgeWatch-debug-apk`** — скачается ZIP-архив, внутри `app-debug.apk` для Galaxy Watch 7.

---

## Установка на iPhone (Windows, без Mac)

1. Установите **[Sideloadly](https://sideloadly.io/)** (или **[SideStore](https://sideloadly.io/)** / SideStore с автообновлением по Wi-Fi раз в 7 дней).
2. Подключите iPhone по USB к ПК, перетащите `BridgeApp-unsigned.ipa` в Sideloadly, введите ваш Apple ID и нажмите **Start**.
3. На iPhone откройте *Настройки → Основные → VPN и управление устройством* → нажмите **Доверять** для вашего Apple ID (и включите *Режим разработчика* в *Конфиденциальность и безопасность*, если ещё не включён).

---

## Установка на Galaxy Watch 7 (по Wi-Fi через ADB)

1. Скачайте **Android Platform Tools (`adb`)**: https://developer.android.com/tools/releases/platform-tools
2. На часах: *Настройки → О часах → Сведения о ПО* → нажмите 7 раз на **Версия ПО**.
3. В *Параметры разработчика* включите **Отладка по ADB** и **Отладка по Wi-Fi** (часы и ПК должны быть в одной Wi-Fi сети).
4. Нажмите *Подключить новое устройство* и выполните в PowerShell:
   ```powershell
   .\adb pair <IP>:<ПОРТ_СОПРЯЖЕНИЯ>
   .\adb connect <IP>:<ПОРТ_ПОДКЛЮЧЕНИЯ>
   .\adb install -r app-debug.apk
   ```
5. *(Опционально — для управления яркостью и таймаутом экрана часов с iPhone):*
   ```powershell
   .\adb shell appops set com.bridge.personal.wear WRITE_SETTINGS allow
   ```

---

## Первая настройка после запуска
1. На часах откройте **Bridge Watch** и выдайте все разрешения (Bluetooth, Уведомления, Датчики, Активность).
2. На iPhone откройте **Bridge Personal**, подтвердите системный запрос пары и включите **«Общие уведомления системы»** в *Настройки Bluetooth → `(i)` напротив часов*.
3. На вкладке **Здоровье** разрешите доступ к Apple Health, а в приложении *Здоровье → Шаги → Источники данных и доступ → Править* перетащите **Bridge Personal** выше iPhone.

---

## Структура проекта
- [`protocol/protocol_spec.md`](protocol/protocol_spec.md) — спецификация BLE GATT, ANCS/AMS, L2CAP CoC и локального HTTP-трансфера фото.
- [`wear/`](wear/) — приложение для Galaxy Watch 7 (Kotlin + Jetpack Compose for Wear OS).
- [`ios/`](ios/) — приложение для iPhone (Swift + SwiftUI + CoreBluetooth + HealthKit + XcodeGen).
- [`.github/workflows/`](.github/workflows/) — CI-сборка `.ipa` (`macos-latest`) и `.apk` (`ubuntu-latest`).
