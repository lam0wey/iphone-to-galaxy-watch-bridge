# Bridge Protocol Specification (iPhone ↔ Galaxy Watch 7)

Единый бинарный/JSON-фрейминговый протокол поверх BLE GATT, BLE L2CAP CoC и локального HTTP (для турбо-передачи оригиналов фото без интернета).

---

## 1. Стандартные сервисы Apple (GATT Client на часах)

| Сервис | UUID | Роль часов | Назначение |
| --- | --- | --- | --- |
| **ANCS** (Apple Notification Center Service) | `7905F431-B5CE-4E99-A40F-4B1E122D00D0` | GATT Client | Получение уведомлений iOS и отправка `Positive`/`Negative` действий |
| **AMS** (Apple Media Service) | `89D3502B-0F36-433A-8EF4-C502AD55F8DC` | GATT Client | Управление воспроизведением, треками и громкостью iPhone |

* **BLE Advertising (часы как GAP Peripheral):**
  * Включает **Service Solicitation (`0x15`)** с 128-битным UUID ANCS (`7905F431-B5CE-4E99-A40F-4B1E122D00D0`) для системного спаривания с iPhone.
  * Также рекламирует наш кастомный Bridge GATT Service UUID.

---

## 2. Кастомный Bridge GATT Service (GATT Server на часах, Central на iPhone)

| Характеристика | UUID | Права | Описание |
| --- | --- | --- | --- |
| **Bridge Service** | `B71D0001-6F3A-4E21-9A4B-100000000001` | Primary Service | Основной сервис моста |
| **L2CAP PSM** | `B71D0002-6F3A-4E21-9A4B-100000000001` | Read / Notify | 2-байтный `UInt16` (Little-Endian) динамического L2CAP PSM на часах |
| **Control / Ping** | `B71D0003-6F3A-4E21-9A4B-100000000001` | Write / Notify | Быстрые команды (Find My, статус батареи, запрос Wi-Fi URL) |
| **Device Info** | `B71D0004-6F3A-4E21-9A4B-100000000001` | Read | Версия протокола, модель часов (`Galaxy Watch 7`), возможности |

---

## 3. L2CAP CoC Framing (потоковый канал)

Поверх `CBL2CAPChannel` (iOS) ↔ `BluetoothSocket` (Wear OS) используется простая длина-префиксная упаковка фреймов:

```text
+----------------+----------------+-------------------------+
| Magic (2 B)    | Type (1 B)     | Length (4 B, UInt32 BE) |
| 0x42 0x52 ("BR")| PacketType    | N bytes                 |
+----------------+----------------+-------------------------+
| Payload (N bytes)                                         |
+-----------------------------------------------------------+
```

### Типы пакетов (`PacketType`)

| Код | Имя | Направление | Payload |
| --- | --- | --- | --- |
| `0x01` | `HELLO` | Оба | JSON: `protocolVersion`, `deviceName`, `batteryPercent`, `isCharging` |
| `0x02` | `BATTERY_STATUS` | Оба | JSON: `percent` (0–100), `isCharging` (bool) |
| `0x03` | `FIND_DEVICE` | Оба | JSON: `action` (`"start"` / `"stop"`) |
| `0x04` | `CLIPBOARD_SYNC` | Оба | JSON: `text`, `timestampMs` |
| `0x05` | `MUTE_RULE` | Оба | JSON: `bundleId`, `muted` (bool) |
| `0x10` | `HEALTH_BATCH` | Watch → iOS | JSON: массив интервальных сэмплов (шаги, пульс, калории, дистанция, SpO2, HRV, температура) с `startMs`, `endMs`, `syncId` |
| `0x11` | `HEALTH_ACK` | iOS → Watch | JSON: список подтверждённых `syncId` для удаления из очереди или отметки synced |
| `0x12` | `HEALTH_SUMMARY` | iOS → Watch | JSON: объединённая статистика дня из HealthKit (`totalSteps`, `activeCalories`, `distanceMeters`, `updatedAtMs`) |
| `0x13` | `WORKOUT_RECORD` | Watch → iOS | JSON: завершённая тренировка (`type`, `startMs`, `endMs`, `calories`, `distance`, `hrSamples[]`, `gpsTrack[]`) |
| `0x20` | `PHOTO_META` | iOS → Watch | JSON: `transferId`, `fileName`, `mimeType` (`image/heic`, `image/jpeg`, `image/png`), `sizeBytes`, `sha256` |
| `0x21` | `PHOTO_CHUNK` | iOS → Watch | Бинарный: `transferId (16B UUID)` + `offset (8B UInt64 BE)` + `rawBytes` |
| `0x22` | `PHOTO_ACK` | Watch → iOS | JSON: `transferId`, `receivedBytes`, `status` (`"progress"`, `"verified"`, `"error"`) |
| `0x30` | `WIFI_TRANSFER_INFO` | iOS → Watch | JSON: `url` (напр. `http://172.20.10.1:8765/files/...`), `token`, `files[]` (для турбо-передачи оригиналов без интернета) |
| `0x40` | `ALARM_SYNC` | Оба | JSON: массив будильников `alarms[]` (`id`, `hour`, `minute`, `daysMask`, `enabled`, `vibrateOnly`, `label`) |
| `0x41` | `ALARM_ACTION` | Оба | JSON: `id`, `action` (`"dismiss"`, `"snooze"`, `"ring"`) |

---

## 4. Формат `syncId` для HealthKit (защита от дублей)

* Шаги / калории / дистанция: `gw7_<metric>_<bucketStartEpochSec>` (бакеты по 60–300 сек).
* Пульс / SpO2 / HRV / температура: `gw7_<metric>_<timestampMs>`.
* Тренировки: `gw7_workout_<uuid>`.
