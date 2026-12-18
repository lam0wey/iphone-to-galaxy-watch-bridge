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
| `0x05` | `MUTE_RULE` | Оба | JSON: `bundleId`, `muted` (bool), `expiresAtMs` (опционально, для временного мута) |
| `0x06` | `DISCOVERED_APPS` | Watch → iOS | JSON: массив `bundleId` обнаруженных приложений iOS |
| `0x07` | `QUICK_REPLY` | Watch → iOS | JSON: `appId`, `title`, `replyText` |
| `0x08` | `DIAGNOSTICS_SNAPSHOT` | Watch → iOS | JSON: `protocolVersion`, `gattConnected`, `l2capConnected`, `ancsReady`, `amsReady`, `reconnectCount`, `uptimeSec`, `lastError` |
| `0x10` | `HEALTH_BATCH` | Watch → iOS | JSON: массив интервальных сэмплов (шаги, пульс, калории, дистанция, SpO2, HRV, температура) с `startMs`, `endMs`, `syncId` |
| `0x11` | `HEALTH_ACK` | iOS → Watch | JSON: список подтверждённых `syncId` для удаления из очереди |
| `0x12` | `HEALTH_SUMMARY` | iOS → Watch | JSON: объединённая статистика дня, Energy Score, Vitals, фазы сна, цели и последняя тренировка |
| `0x13` | `WORKOUT_RECORD` | Watch → iOS | JSON: завершённая тренировка (`type`, `startMs`, `endMs`, `calories`, `distance`, `avgHr`, `maxHr`, `activeDurationSec`, `paceSecPerKm`, `sweatLossMl`) |
| `0x14` | `ECG_RECORD` | Watch → iOS | JSON: 15-сек запись ЭКГ (`samplesMv[]`) |
| `0x15` | `BIA_RECORD` | Watch → iOS | JSON: состав тела BIA (`bodyFatRatio`, `skeletalMuscleMass`, `totalBodyWater`, `basalMetabolicRate`, `bodyFatMass`, `fatFreeMass`) |
| `0x16` | `USER_PROFILE` | iOS → Watch | JSON: `heightCm`, `weightKg`, `age`, `gender` |
| `0x17` | `PPG_RESP_RECORD` | Watch → iOS | JSON: `respiratoryRateBpm`, `samples[]` |
| `0x18` | `SWEAT_LOSS_RECORD` | Watch → iOS | JSON: `sweatLossMl`, `exerciseType` |
| `0x19` | `REMOTE_SENSOR_CMD` | iOS → Watch | JSON: `sensor` (`hrv`, `spo2`, `skin_temp`, `ppg`, `sweat`, `eda`, `sleep_toggle`, `stop`) |
| `0x1A` | `SENSOR_STATUS` | Watch → iOS | JSON: `isMeasuring`, `activeSensor`, `statusText`, `progressPercent`, `isSleepTracking` |
| `0x1B` | `WATER_LOG` | Watch → iOS | JSON: `id`, `deltaMl`, `timestampMs` |
| `0x20` | `PHOTO_META` | iOS → Watch | JSON: `transferId`, `fileName`, `mimeType`, `sizeBytes`, `sha256` (часы отвечают `PHOTO_ACK progress` с `receivedBytes` для докачки) |
| `0x21` | `PHOTO_CHUNK` | iOS → Watch | Бинарный: `transferId (16B UUID)` + `offset (8B UInt64 BE)` + `rawBytes` |
| `0x22` | `PHOTO_ACK` | Watch → iOS | JSON: `transferId`, `receivedBytes`, `status` (`"progress"`, `"verified"`, `"error"`) |
| `0x30` | `WIFI_TRANSFER_INFO` | iOS → Watch | JSON: `url`, `token`, `files[]` |
| `0x40` | `ALARM_SYNC` | Оба | JSON: массив будильников `alarms[]` |
| `0x41` | `ALARM_ACTION` | Оба | JSON: `id`, `action` (`"dismiss"`, `"snooze"`, `"ring"`) |
| `0x50` | `DEVICE_CONTROL` | iOS → Watch | JSON: `action` (`getStatus`, `setBrightness`, `setScreenTimeout`, `setEcoMode`) |
| `0x51` | `DEVICE_STATUS` | Watch → iOS | JSON: `freeStorageMb`, `totalStorageMb`, `canWriteSettings` |
| `0x52` | `POWER_PRESET` | iOS → Watch | JSON: `preset` (`"eco"`, `"balanced"`, `"max"`) |
| `0x53` | `FOCUS_DND_SYNC` | iOS → Watch | JSON: `dndEnabled` (bool), `bedtimeDim` (bool) |
| `0x60` | `BACKUP_SYNC` | Оба | Сжатый `.zlib` `BridgeBackupBundle` JSON |
| `0x61` | `BACKUP_REQUEST` | iOS → Watch | Пустой payload — запрос сохранённого бэкапа с часов |
| `0x70` | `CALENDAR_SYNC` | iOS → Watch | JSON: ближайшие события календаря |
| `0x71` | `WEATHER_SYNC` | iOS → Watch | JSON: текущая погода и прогноз по часам |
| `0x72` | `CAMERA_PREVIEW_FRAME` | iOS → Watch | Сжатый JPEG-кадр видоискателя |
| `0x73` | `CAMERA_CONTROL` | Watch → iOS | JSON: `action` (`"shutter"`, `"timer3s"`, `"flip"`, `"close"`) |
| `0x74` | `QR_WALLET_SYNC` | iOS → Watch | JSON: массив карт/билетов для QR-кошелька |

---

## 4. Формат `syncId` для HealthKit (защита от дублей)

* Шаги / калории / дистанция: `gw7_<metric>_<bucketStartEpochSec>` (бакеты по 60–300 сек).
* Пульс / SpO2 / HRV / температура: `gw7_<metric>_<timestampMs>`.
* Тренировки: `gw7_workout_<uuid>`.

- `0x75` `WATCHFACE_CONFIG` (iPhone → Watch): JSON `{ "style": "modular|california|infograph|numeric_duo|solar_glow|minimal_analog", "theme": "oled_black|graphite|deep_blue|warm_obsidian", "accentHex": "#38BDF8", "font": "sans|rounded|mono|serif", "timeScale": 1.0, "showSeconds": true, "use24Hour": true, "topSlot": "date|steps|hr|watch_bat|iphone_bat|energy|water|sleep|weather|none", "leftSlot": "...", "rightSlot": "..." }`
