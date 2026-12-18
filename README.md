[🇷🇺 Русский](README.md) | [🇬🇧 English](README.en.md)

# Bridge Personal — Open iPhone ↔ Galaxy Watch 7 Bridge

[![iOS 16+](https://img.shields.io/badge/iOS-16.0+-0A84FF?style=flat-square&logo=apple&logoColor=white)](ios/)
[![Wear OS 5](https://img.shields.io/badge/Wear%20OS-3.5%20%E2%80%93%205.0-30D158?style=flat-square&logo=android&logoColor=white)](wear/)
[![Release](https://img.shields.io/github/v/release/lam0wey/iphone-to-galaxy-watch-bridge?style=flat-square&color=38BDF8)](https://github.com/lam0wey/iphone-to-galaxy-watch-bridge/releases)
[![Build iOS](https://github.com/lam0wey/iphone-to-galaxy-watch-bridge/actions/workflows/build-ios.yml/badge.svg)](https://github.com/lam0wey/iphone-to-galaxy-watch-bridge/actions/workflows/build-ios.yml)
[![Build Wear OS](https://github.com/lam0wey/iphone-to-galaxy-watch-bridge/actions/workflows/build-wear.yml/badge.svg)](https://github.com/lam0wey/iphone-to-galaxy-watch-bridge/actions/workflows/build-wear.yml)

**Bridge Personal** — открытый проект локального моста между **iPhone (iOS 16+)** и **Samsung Galaxy Watch 7 (Wear OS 5)** (а также другими часами на Wear OS 3.5+).  
Проект создан как прозрачная альтернатива закрытым решениям: без облачных серверов, без подписок и с полной поддержкой сборки из-под Windows через GitHub Actions (без Mac).

---

## Зачем этот проект
Умные часы и смартфоны разных экосистем искусственно изолированы друг от друга: Apple Watch не работают с Android, а Galaxy Watch на Wear OS 5 не поддерживают iPhone из коробки.  
**Bridge Personal** объединяет обе платформы напрямую через **Bluetooth Low Energy (ANCS, AMS, HID, L2CAP CoC)** и **локальный Wi-Fi** (для быстрой передачи оригинальных фото без интернета).

---

## Интерфейс (Screenshots)

<table>
  <tr>
    <td align="center"><b>iPhone — Часы и L2CAP</b><br><img src="assets/screenshots/app-ios-watch.jpg" width="200" /></td>
    <td align="center"><b>iPhone — Конструктор циферблатов</b><br><img src="assets/screenshots/app-ios-watchface.jpg" width="200" /></td>
    <td align="center"><b>iPhone — Здоровье и аналитика</b><br><img src="assets/screenshots/app-ios-health.jpg" width="200" /></td>
  </tr>
  <tr>
    <td align="center"><b>iPhone — ЭКГ и Состав тела (BIA)</b><br><img src="assets/screenshots/app-ios-bioactive.jpg" width="200" /></td>
    <td align="center"><b>iPhone — Передача фото</b><br><img src="assets/screenshots/app-ios-photos.jpg" width="200" /></td>
    <td align="center"><b>iPhone — Управление и бэкапы</b><br><img src="assets/screenshots/app-ios-controls.jpg" width="200" /></td>
  </tr>
  <tr>
    <td align="center" colspan="3"><b>Galaxy Watch 7 — Bridge Watch</b><br><img src="assets/screenshots/app-watch-home.png" width="260" /></td>
  </tr>
</table>

---

## Основные возможности

### 📱 Спокойные уведомления, звонки и медиа (ANCS + AMS)
* **Нативные уведомления iOS в реальном времени:** работают на уровне самой iOS через `ANCS` — продолжают приходить, даже если iOS-приложение выгружено, с векторными иконками для **35+ популярных приложений**.
* **Анти-спам (Burst Throttling):** частые уведомления от одного приложения/чата группируются в коротком окне (первое вибрирует, следующие тихо обновляют карточку и счётчик).
* **«Заглушить на 1 час» с запястья:** кнопка временного мута прямо на экране уведомления с автоистечением по таймеру `expiresAt` и синхронизацией с iPhone.
* **Крупный предпросмотр 2FA-кодов (OTP):** локальный парсер распознаёт одноразовые коды и выводит их крупным моноширинным шрифтом по центру экрана часов (коды не сохраняются в историю и логи).
* **Умный Mute All и белый список (Per-App Mute):** отключайте все уведомления одним тумблером (новые приложения мутятся автоматически) с возможностью оставить исключения.
* **Управление музыкой (AMS):** отображение трека/исполнителя, пауза/плей и переключение треков с часов.

### ⌚ Системный циферблат (WFF v2), Конструктор, Плитки и Компликации
* **Системный циферблат Bridge Studio (`BridgeWatchFace-debug.apk`, WFF v2):** работает на главном экране Galaxy Watch 7 с нативным Always-On Display, 5 макетами (**Modular Pro**, **Numeric Duo**, **Minimal Clean**, **Analog Classic**, **Infograph HUD**), 8 акцентными цветами и 3 компликациями.
* **Конструктор циферблатов на iPhone (Watch Face Studio):** выбор стиля, темы (`OLED Black`, `Graphite`, `Deep Blue`, `Obsidian`), акцентного цвета и колец с живой синхронизацией фона на системный циферблат часов по L2CAP (`PHOTO_IMAGE`).
* **4 нативные компликации (`ComplicationDataSourceService`):** заряд iPhone, Energy Score, вода за день, ближайший будильник.
* **5 плиток Wear OS (Tiles)** в стиле **One UI 6 Watch × watchOS 11**: *Показатели (Vitals)*, *Готовность и Сон*, *Кардио (VO2 Max)*, *Активность и Вода* (`+250 мл` с оффлайн-очередью), *Тренировки*.
* **Виджеты iOS (`WidgetKit`):** виджеты для рабочего стола и экрана блокировки (`accessoryCircular` / `accessoryRectangular`) с интерактивной кнопкой `+250 мл` через `AppIntent`.

### ❤️ Здоровье, BioActive-датчики, аналитика и автоматизации
* **Неограниченная локальная история с Rollup-сжатием + Apple Health:**
  * **0–30 дней:** полная детализация всех замеров, фаз сна и тренировок.
  * **31–180 дней:** дневные агрегаты (среднее, мин/макс, суммы).
  * **181+ дней:** недельные и месячные агрегаты.
  * Дополнительная синхронизация в **Apple Health** (`HKDevice: Galaxy Watch 7`, дедупликация по `HKMetadataKeySyncIdentifier`).
* **Аналитика и графики (Swift Charts на iOS):** **Energy Score (0–100)**, **Nocturnal Vitals**, **Тренды за 7 дней**, **Пульс покоя (RHR)**, **HR Recovery (60 с)**, оценка **VO2 Max**, **долг сна** и 4 фазы сна.
* **Датчики Samsung BioActive (Health Sensor SDK v1.4.1):** **ЭКГ (ECG)**, **состав тела (BIA)**, **SpO2**, **HRV (RMSSD)**, **температура кожи**, **PPG-дыхание**, **Sweat Loss** и **EDA** — с подсказками, обратным отсчётом `3-2-1` и удалённым запуском с iPhone.
* **Умные автоматизации и энергоэффективность (Exynos W1000):**
  * **Пресеты автономности:** **«Эко»**, **«Баланс»**, **«Максимум датчиков»** с синхронизацией по L2CAP.
  * **Аппаратный Off-Body (`TYPE_LOW_LATENCY_OFFBODY_DETECT`):** при снятии часов оптические датчики блокируются, а сон/пот/тренировка останавливаются.
  * **Авто-сон + Bedtime Dim + Утренний отчёт** и **Авто-тренировка** с авто-потом и авто-паузой.

### 🖼 Оригиналы фото, Камера (Viewfinder), Календарь, Погода и QR-кошелёк
* **Оригиналы фото без сжатия и без интернета:** передача пачек **HEIC / JPEG / PNG** с **SHA-256** и **строгим порядком по имени** через **Bluetooth L2CAP CoC** или **Wi-Fi Турбо** (локальный HTTP-сервер на iPhone).
* **Предпросмотр камеры (Live Viewfinder) + BLE HID:** потоковое JPEG-превью с камеры iPhone на экран часов с кнопками спуска затвора, таймера 3 с и переключения фронт/тыл.
* **Карманный QR-кошелёк:** добавление карт/пропусков/билетов (`QR`, `Aztec`, `PDF417`, `Code128`, `EAN-13`) на iPhone, оффлайн-кэш на часах и авто-яркость 100% при открытии карточки.
* **Календарь (`EventKit`) и Погода (Open-Meteo):** передача ближайших событий и прогноза погоды без API-ключей на часы.

### 🎛 Надёжность, диагностика, бэкапы и системная интеграция
* **CoreBluetooth State Restoration + Докачка (Resume) по L2CAP:** восстановление связи после выгрузки iOS в фоне и продолжение крупных передач с последнего подтверждённого чанка (`transferId`/`offset`).
* **Экран диагностики «Состояние моста» и экспорт логов:** RSSI, аптайм, статусы GATT / L2CAP / ANCS / AMS, мягкое переподключение и экспорт санитизированных логов через Share Sheet.
* **Защита данных и автобэкап на часы:** хранение в `Documents` с `.bak`-защитой, ручной экспорт/импорт JSON, автоматический сжатый бэкап на Galaxy Watch 7 раз в сутки с автовосстановлением после переустановки через Sideloadly.
* **Интерактивный онбординг, `AppIntents` (Команды / Focus / Не беспокоить), умные напоминания, будильники, Find My iPhone / Watch и буфер обмена.**

---

## Честные ограничения платформ
* **Первая активация Galaxy Watch 7:** часы на Wear OS 5 нельзя первично активировать с iPhone — для первого запуска однократно потребуется любой Android-смартфон.
* **Текстовые ответы на уведомления:** ANCS на iOS не позволяет сторонним аксессуарам отправлять произвольный текст ответа в мессенджеры (доступны только стандартные кнопки действий).
* **Смена макета WFF-циферблата:** в Wear OS 5 стороннее приложение не может программно переключать макет (`ListConfiguration`) системного WFF-циферблата — макет выбирается один раз на часах (*долгий тап → Настроить → Стиль*), а темы, цвета и кольца синхронизируются с iPhone мгновенно.
* **Кольцо «С разминкой» (Stand):** Apple блокирует запись `appleStandHour` для сторонних приложений.

---

## Скачивание готовых сборок

### Вариант 1: GitHub Releases (рекомендуется)
Перейдите в раздел **[Releases](https://github.com/lam0wey/iphone-to-galaxy-watch-bridge/releases)** и скачайте файлы из последнего релиза:
* **`BridgeApp-unsigned.ipa`** — для iPhone
* **`BridgeWatch-debug.apk`** — основное приложение для Galaxy Watch 7
* **`BridgeWatchFace-debug.apk`** — системный циферблат Bridge Studio (WFF v2) для Galaxy Watch 7

### Вариант 2: GitHub Actions (свежие сборки из `main`)
В разделе **[Actions](https://github.com/lam0wey/iphone-to-galaxy-watch-bridge/actions)** откройте последний успешный запуск (✅) для **Build iOS IPA** / **Build Wear OS APK** и скачайте артефакты внизу страницы.

---

## Быстрая установка

### iPhone (без Mac)
1. Установите `BridgeApp-unsigned.ipa` через **[Sideloadly](https://sideloadly.io/)** или **SideStore** (подходит бесплатный Apple ID).
2. На iPhone разрешите профиль разработчика: *Настройки → Основные → VPN и управление устройством → Доверять*.

### Galaxy Watch 7 (по Wi-Fi через ADB)
1. Включите режим разработчика (*Настройки → О часах → Сведения о ПО → 7 нажатий на «Версия ПО»*) и активируйте **Отладка по ADB** и **Отладка по Wi-Fi**.
2. Установите оба APK с ПК через [Android Platform Tools](https://developer.android.com/tools/releases/platform-tools):
   ```powershell
   adb pair <IP>:<PAIR_PORT>
   adb connect <IP>:<CONNECT_PORT>
   adb install -r BridgeWatch-debug.apk
   adb install -r BridgeWatchFace-debug.apk
   ```
   *(Если обновляете сборку с другой подписью, сначала выполните `adb uninstall com.bridge.personal.wear` / `adb uninstall com.bridge.personal.wear.wff`.)*
3. *(Для датчиков Samsung BioActive — ЭКГ, BIA, SpO2, Температура, PPG, Пот, Сон):* на часах откройте *Настройки → Приложения → Платформа «Здоровье» → Версия* и нажмите **10 раз** до появления `[Dev mode]`.
4. *(Для управления яркостью, таймаутом и режимом «Не беспокоить» с iPhone):*
   ```powershell
   adb shell appops set com.bridge.personal.wear WRITE_SETTINGS allow
   ```

### Первое сопряжение
1. Запустите **Bridge Watch** на часах и выдайте разрешения (Bluetooth, Уведомления, Датчики, Активность).
2. Запустите **Bridge Personal** на iPhone, пройдите интерактивный чек-лист онбординга, подтвердите запрос пары и включите **«Общие уведомления системы»** в *Настройки Bluetooth iPhone → `(i)` напротив часов*.
3. На главном экране часов сделайте долгий тап по циферблату → **«Добавить циферблат»** → выберите **Bridge Studio**.

---

## Архитектура репозитория
```text
├── .github/workflows/       # CI/CD сборки iOS IPA, Wear OS APK и GitHub Releases
├── assets/screenshots/      # Скриншоты интерфейса iPhone и Galaxy Watch 7
├── protocol/                # Спецификация протокола L2CAP CoC (protocol_spec.md)
├── ios/
│   ├── project.yml          # Конфигурация XcodeGen
│   ├── BridgeApp/           # iOS-приложение (CoreBluetooth, ANCS/AMS, HealthKit, Viewfinder, Studio)
│   └── BridgeWidget/        # WidgetKit Extension (виджеты рабочего стола и экрана блокировки)
└── wear/
    ├── app/                 # Приложение для Wear OS 5 (L2CAP, BioActive SDK, 5 Tiles, Complications)
    └── watchface/           # Системный циферблат Bridge Studio в формате WFF v2 (XML, без кода)
```
