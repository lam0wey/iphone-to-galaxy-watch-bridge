# Bridge Personal — Open iPhone ↔ Galaxy Watch 7 Bridge

[![iOS 16+](https://img.shields.io/badge/iOS-16.0+-0A84FF?style=flat-square&logo=apple&logoColor=white)](ios/)
[![Wear OS 5](https://img.shields.io/badge/Wear%20OS-3.5%20%E2%80%93%205.0-30D158?style=flat-square&logo=android&logoColor=white)](wear/)
[![Build iOS](https://github.com/lam0wey/iphone-to-galaxy-watch-bridge/actions/workflows/build-ios.yml/badge.svg)](https://github.com/lam0wey/iphone-to-galaxy-watch-bridge/actions/workflows/build-ios.yml)
[![Build Wear OS](https://github.com/lam0wey/iphone-to-galaxy-watch-bridge/actions/workflows/build-wear.yml/badge.svg)](https://github.com/lam0wey/iphone-to-galaxy-watch-bridge/actions/workflows/build-wear.yml)

**Bridge Personal** — открытый проект моста между **iPhone (iOS)** и **Samsung Galaxy Watch 7 (Wear OS 5)** (а также другими часами на Wear OS 3.5+).  
Проект создан как прозрачная альтернатива закрытым решениям: без облачных серверов, без привязки к платным подпискам и с полной поддержкой сборки из-под Windows через GitHub Actions (без Mac).

---

## Зачем этот проект
Умные часы и смартфоны разных экосистем искусственно изолированы друг от друга: Apple Watch не работают с Android, а Galaxy Watch на Wear OS 5 не поддерживают iPhone из коробки.  
**Bridge Personal** объединяет обе платформы напрямую через **Bluetooth Low Energy (ANCS, AMS, HID, L2CAP CoC)** и **локальный Wi-Fi** (для быстрой передачи оригинальных фото без интернета).

---

## Основные возможности

### 📱 Уведомления, звонки и медиа (ANCS + AMS)
* **Нативные уведомления iOS в реальном времени:** работают на уровне самой iOS через Apple Notification Center Service (`ANCS`) — продолжают приходить, даже если iOS-приложение закрыто.
* **Двусторонний сброс и действия:** смахивание уведомления на часах закрывает его на iPhone.
* **Фильтр по приложениям (Per-App Mute):** отключайте шумные приложения прямо из моста, не меняя общие настройки iPhone.
* **Управление музыкой (AMS):** отображение трека/исполнителя, пауза/плей и переключение треков с часов.

### ❤️ Здоровье и объединение с Apple Health (HealthKit)
* **Сбор метрик на часах:** интервальный сбор шагов, пульса, калорий, дистанции и активных тренировок (бег, ходьба, зал, велосипед) через Google Health Services с локальной SQLite-очередью на случай потери связи.
* **Прямая запись в Apple Health:** все сэмплы пишутся с `HKDevice` (`Galaxy Watch 7`) и `HKMetadataKeySyncIdentifier` для защиты от дублей.
* **Защита от блокировки iPhone:** если экран заблокирован, входящие данные сохраняются в защищённый буфер и автоматически отправляются в HealthKit сразу после разблокировки.
* **Единая активность на обоих устройствах:** итоговая дедуплицированная статистика дня возвращается из Apple Health обратно на часы.

### 🖼 Оригиналы фото без сжатия и без интернета
* Передача исходных файлов (**HEIC / JPEG / PNG**) байт-в-байт с проверкой целостности по **SHA-256**.
* **Два оффлайн-канала:**
  * **Bluetooth L2CAP CoC** — работает везде без Wi-Fi.
  * **Wi-Fi Турбо (Personal Hotspot / локальная сеть)** — локальный HTTP-сервер на iPhone для быстрой передачи пачек оригиналов без использования интернета.
* Фотографии сохраняются во встроенную галерею приложения и автоматически экспортируются в **стандартную Галерею часов** (`Pictures/Bridge`).

### 🎛 Управление и утилиты
* **Синхронизируемые будильники:** создание на iPhone по дням недели и с режимом «Только вибрация на запястье» (на часах работают автономно через `AlarmManager`).
* **Пульт камеры iPhone (BLE HID):** спуск затвора стандартной родной Камеры iOS с часов.
* **Двусторонний заряд батареи:** % заряда iPhone на часах + % заряда часов на iPhone с уведомлением при достижении 100%.
* **Find My Phone / Find My Watch** и оповещение при потере связи (Anti-Lost).
* **Синхронизация буфера обмена** и **удалённое управление экраном часов** (яркость, таймаут, мониторинг памяти).

---

## Честные ограничения платформ
* **Первая активация Galaxy Watch 7:** часы на Wear OS 5 нельзя первично активировать с iPhone — для первого запуска однократно потребуется любой Android-смартфон.
* **Текстовые ответы на уведомления:** ANCS на iOS не позволяет сторонним аксессуарам отправлять произвольный текст ответа в мессенджеры (доступны только стандартные кнопки действий).
* **Кольцо «С разминкой» (Stand):** Apple блокирует запись `appleStandHour` для сторонних приложений.

---

## Скачивание готовых сборок (GitHub Actions)

Готовые `.ipa` и `.apk` собираются автоматически в облаке без необходимости иметь Mac или Android Studio:

1. Перейдите во вкладку **[Actions](https://github.com/lam0wey/iphone-to-galaxy-watch-bridge/actions)**.
2. Откройте последний успешный запуск (✅) для **Build iOS IPA** и **Build Wear OS APK**.
3. В самом низу страницы в блоке **Artifacts** скачайте:
   * **`BridgeApp-unsigned-ipa`** (внутри `BridgeApp-unsigned.ipa` для iPhone)
   * **`BridgeWatch-debug-apk`** (внутри `app-debug.apk` для Galaxy Watch 7)

---

## Быстрая установка

### iPhone (без Mac)
1. Установите `.ipa` через **[Sideloadly](https://sideloadly.io/)** или **SideStore** (подходит обычный бесплатный Apple ID).
2. На iPhone разрешите профиль разработчика: *Настройки → Основные → VPN и управление устройством → Доверять*.

### Galaxy Watch 7 (по Wi-Fi через ADB)
1. Включите режим разработчика (*Настройки → О часах → Сведения о ПО → 7 нажатий на «Версия ПО»*) и активируйте **Отладка по ADB** и **Отладка по Wi-Fi**.
2. Установите APK с ПК через [Android Platform Tools](https://developer.android.com/tools/releases/platform-tools):
   ```powershell
   adb pair <IP>:<PAIR_PORT>
   adb connect <IP>:<CONNECT_PORT>
   adb install -r app-debug.apk
   ```
3. *(Опционально, для управления яркостью и таймаутом экрана часов с iPhone):*
   ```powershell
   adb shell appops set com.bridge.personal.wear WRITE_SETTINGS allow
   ```

### Первое сопряжение
1. Запустите **Bridge Watch** на часах и выдайте разрешения (Bluetooth, Уведомления, Датчики, Активность).
2. Запустите **Bridge Personal** на iPhone, подтвердите системный запрос пары и включите **«Общие уведомления системы»** в *Настройки Bluetooth iPhone → `(i)` напротив часов*.
3. В приложении *Здоровье → Шаги → Источники данных и доступ* поднимите **Bridge Personal** выше iPhone для корректной дедупликации шагов.

---

## Архитектура репозитория

```text
├── .github/workflows/     # CI-сборка .ipa (macos-latest) и .apk (ubuntu-latest)
├── protocol/              # Спецификация BLE GATT, ANCS/AMS и L2CAP-фрейминга
├── ios/                   # iOS-приложение (Swift, SwiftUI, CoreBluetooth, HealthKit, XcodeGen)
└── wear/                  # Wear OS 5 приложение (Kotlin, Compose for Wear OS, Health Services)
```

Подробности протокола обмена описаны в [`protocol/protocol_spec.md`](protocol/protocol_spec.md).

---

## Участие в развитии (Contributing)
Pull Request'ы, баг-репорты и предложения по улучшению приветствуются!  
Если вы тестируете проект на других моделях Wear OS (Pixel Watch, TicWatch, OnePlus Watch) или других версиях iOS — открывайте **Issue** с описанием модели часов, версии ОС и логами из вкладки диагностики.
