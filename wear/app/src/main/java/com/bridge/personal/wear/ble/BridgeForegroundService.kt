package com.bridge.personal.wear.ble

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelUuid
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.bridge.personal.wear.MainActivity
import com.bridge.personal.wear.alarms.AlarmScheduler
import com.bridge.personal.wear.health.HealthQueueStore
import com.bridge.personal.wear.health.HealthSampleEntity
import com.bridge.personal.wear.health.OffBodyMonitor
import com.bridge.personal.wear.health.SamsungSensorManager
import com.bridge.personal.wear.health.WearHealthManager
import com.bridge.personal.wear.photos.PhotoReceiver
import com.bridge.personal.wear.tiles.WatchTileStore
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.ArrayDeque
import java.util.UUID

/**
 * ForegroundService holding:
 * - BLE Peripheral (Bridge GATT + ANCS Service Solicitation)
 * - BLE L2CAP CoC server (lossless photos, battery, Find My, alarms, clipboard, mute)
 * - Reverse BLE GATT Client to iPhone for ANCS & AMS
 * - BLE HID Consumer Control for native iOS Camera shutter
 */
@SuppressLint("MissingPermission")
class BridgeForegroundService : Service() {

    companion object {
        private const val TAG = "BridgeFgService"
        private const val CHANNEL_SERVICE = "bridge_service_channel"
        private const val CHANNEL_ANCS = "bridge_ancs_channel"
        private const val FG_NOTIFICATION_ID = 1001

        const val ACTION_DISMISS_ANCS = "com.bridge.personal.wear.DISMISS_ANCS"
        const val ACTION_POSITIVE_ANCS = "com.bridge.personal.wear.POSITIVE_ANCS"
        const val ACTION_AUTOMATION_WAKE = "com.bridge.personal.wear.AUTOMATION_WAKE"
        const val EXTRA_ANCS_UID = "ancs_uid"

        @Volatile
        var activeInstance: BridgeForegroundService? = null
            private set
    }

    private sealed class GattOp {
        data class WriteChar(val char: BluetoothGattCharacteristic, val data: ByteArray) : GattOp()
        data class WriteDesc(val char: BluetoothGattCharacteristic) : GattOp()
    }

    private val gattQueue = ArrayDeque<GattOp>()
    private val gattLock = Any()
    private var gattBusy = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastReportedBatteryPct = -1
    private var lastReportedCharging: Boolean? = null

    private lateinit var bluetoothManager: BluetoothManager
    private var bluetoothAdapter: BluetoothAdapter? = null
    private var advertiser: BluetoothLeAdvertiser? = null
    private var gattServer: BluetoothGattServer? = null
    private var controlGattChar: BluetoothGattCharacteristic? = null
    private var clientGatt: BluetoothGatt? = null
    private var connectedIphone: BluetoothDevice? = null

    private lateinit var ancsClient: AncsClient
    private lateinit var amsClient: AmsClient
    private var l2capServer: L2capBridgeServer? = null
    private var hidRemote: HidCameraRemote? = null
    private lateinit var photoReceiver: PhotoReceiver
    private lateinit var healthQueue: HealthQueueStore
    private lateinit var healthManager: WearHealthManager
    private lateinit var offBodyMonitor: OffBodyMonitor
    lateinit var samsungSensorManager: SamsungSensorManager
        private set

    private var findWatchRingtone: Ringtone? = null
    private var ancsRetryCount = 0
    private var ancsDisconnectRetries = 0
    private var isAutoWorkout = false
    private var lastSedentaryAlertMs = 0L
    private var disconnectedSinceMs = System.currentTimeMillis()
    @Volatile
    private var lastL2capTxMs = 0L
    private var lastHealthFlushMs = 0L
    private var lastAutoSleepProbeMs = 0L
    private var lastPeriodicHrMs = 0L
    private var lastSyncWakeNotifyMs = 0L
    private var pendingAncsConnectRunnable: Runnable? = null
    private val gattOpTimeoutRunnable: Runnable = Runnable {
        synchronized(gattLock) {
            if (gattBusy) {
                Log.w(TAG, "GATT op timed out, advancing queue")
                gattBusy = false
            }
        }
        processNextGattOp()
    }
    private val advertisingWatchdog = object : Runnable {
        override fun run() {
            if (connectedIphone == null && activeInstance != null) {
                restartAdvertising()
                mainHandler.postDelayed(this, 15_000)
            }
        }
    }
    private val antiLostRunnable = Runnable {
        if (connectedIphone == null && !isQuietModeActive()) {
            triggerShortVibration(longArrayOf(0, 250, 120, 250))
        }
    }
    private val l2capKeepAliveRunnable = object : Runnable {
        override fun run() {
            if (connectedIphone != null && activeInstance != null) {
                val interval = if (isQuietModeActive() || samsungSensorManager.ecoModeEnabled) 180_000L else 60_000L
                if (System.currentTimeMillis() - lastL2capTxMs >= interval) {
                    val ping = JSONObject()
                        .put("ts", System.currentTimeMillis())
                        .put("protocolVersion", PacketType.PROTOCOL_VERSION)
                        .toString()
                    sendL2capPacket(PacketType.HELLO, ping.toByteArray(Charsets.UTF_8))
                }
                mainHandler.postDelayed(this, 60_000L)
            }
        }
    }
    private val discoveredAppsDebounceRunnable = Runnable {
        val arr = JSONArray(BridgeRepository.discoveredBundleIds.value.sorted())
        sendL2capPacket(PacketType.DISCOVERED_APPS, arr.toString().toByteArray(Charsets.UTF_8))
    }
    private val smartAutomationRunnable = object : Runnable {
        override fun run() {
            evaluateSmartAutomations()
            mainHandler.postDelayed(this, 600_000L)
        }
    }
    private val automationWakeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != ACTION_AUTOMATION_WAKE) return
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BridgeWatch:Automation")
            runCatching { wl.acquire(8_000L) }
            try {
                evaluateSmartAutomations()
            } finally {
                scheduleNextAutomationAlarm()
                if (wl.isHeld) runCatching { wl.release() }
            }
        }
    }

    private val bondStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED) return
            val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            }
            val bondState = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE)
            if (bondState == BluetoothDevice.BOND_BONDED && device?.address == connectedIphone?.address) {
                Log.i(TAG, "Bonded with iPhone, re-discovering ANCS/AMS services")
                ancsRetryCount = 0
                clientGatt?.discoverServices()
            }
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_BATTERY_CHANGED) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            val percent = if (level >= 0 && scale > 0) (level * 100) / scale else -1
            val charging = plugged != 0
            if (percent != lastReportedBatteryPct || charging != lastReportedCharging) {
                lastReportedBatteryPct = percent
                lastReportedCharging = charging
                evaluateSmartAutomations()
                val json = JSONObject()
                    .put("percent", percent)
                    .put("isCharging", charging)
                    .toString()
                sendL2capPacket(PacketType.BATTERY_STATUS, json.toByteArray(Charsets.UTF_8))
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        createNotificationChannels()
        AlarmScheduler.restoreSaved(this)
        BridgeRepository.loadMutePrefs(this)
        DeviceControlHandler.applySavedSettings(this)

        bluetoothManager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        bluetoothAdapter = bluetoothManager.adapter

        photoReceiver = PhotoReceiver(this) { type, payload ->
            sendL2capPacket(type, payload)
        }

        healthQueue = HealthQueueStore(this)
        healthManager = WearHealthManager(
            context = this,
            queueStore = healthQueue,
            onNewSamplesQueued = { flushHealthQueueBatched() },
            onWorkoutCompleted = { workoutBytes ->
                sendL2capPacket(PacketType.WORKOUT_RECORD, workoutBytes)
            }
        )
        healthManager.startPassiveMonitoring()

        samsungSensorManager = SamsungSensorManager(
            context = this,
            queueStore = healthQueue,
            onSamplesQueued = { flushHealthQueue() },
            onEcgCompleted = { ecgBytes -> sendL2capPacket(PacketType.ECG_RECORD, ecgBytes) },
            onBiaCompleted = { biaBytes -> sendL2capPacket(PacketType.BIA_RECORD, biaBytes) },
            onPpgRespCompleted = { ppgBytes -> sendL2capPacket(PacketType.PPG_RESP_RECORD, ppgBytes) },
            onSweatLossCompleted = { sweatBytes -> sendL2capPacket(PacketType.SWEAT_LOSS_RECORD, sweatBytes) },
            onStatusChanged = { statusBytes -> sendL2capPacket(PacketType.SENSOR_STATUS, statusBytes) }
        )
        samsungSensorManager.ecoModeEnabled = DeviceControlHandler.isEcoMode(this)
        healthManager.workoutSweatMlProvider = { samsungSensorManager.lastCompletedWorkoutSweatMl }

        offBodyMonitor = OffBodyMonitor(this) { onWrist ->
            handleOffBodyChanged(onWrist)
        }
        offBodyMonitor.start()
        samsungSensorManager.isOnWristProvider = { offBodyMonitor.isOnWrist }
        samsungSensorManager.onSleepStateChanged = { sleeping, _ ->
            handleBedtimeDim(sleeping)
            if (!sleeping) {
                WatchTileStore.requestAllTileUpdates(this)
            }
        }

        ancsClient = AncsClient(
            onNotificationAdded = { notif ->
                if (notif.appId.isNotBlank() && BridgeRepository.recordDiscoveredApp(this, notif.appId)) {
                    sendDiscoveredApps()
                }
                BridgeRepository.addOrUpdateNotification(notif)
                OtpCodeParser.extractOtp(notif.title, notif.message)?.let { code ->
                    BridgeRepository.setActiveOtpCode(code)
                }
                if (!BridgeRepository.isMuted(notif.appId) && !isQuietModeActive()) {
                    postWearNotification(notif)
                }
            },
            onNotificationRemoved = { uid ->
                BridgeRepository.removeNotification(uid)
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(uid)
            },
            writeCharacteristic = { ch, data -> enqueueCharWrite(ch, data) }
        )

        amsClient = AmsClient(
            onMediaUpdated = { transform -> BridgeRepository.updateMedia(transform) },
            enqueueDescriptorWrite = { ch -> enqueueDescWrite(ch) },
            enqueueCharacteristicWrite = { ch, data -> enqueueCharWrite(ch, data) }
        )

        registerReceiver(bondStateReceiver, IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED))
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val wakeFilter = IntentFilter(ACTION_AUTOMATION_WAKE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(automationWakeReceiver, wakeFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(automationWakeReceiver, wakeFilter)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISMISS_ANCS -> {
                val uid = intent.getIntExtra(EXTRA_ANCS_UID, -1)
                if (uid != -1) ancsClient.performAction(uid, positive = false)
                return START_STICKY
            }
            ACTION_POSITIVE_ANCS -> {
                val uid = intent.getIntExtra(EXTRA_ANCS_UID, -1)
                if (uid != -1) ancsClient.performAction(uid, positive = true)
                return START_STICKY
            }
        }

        startForeground(FG_NOTIFICATION_ID, buildServiceNotification("Waiting for iPhone..."))
        startBridgeServerAndAdvertising()
        mainHandler.removeCallbacks(smartAutomationRunnable)
        mainHandler.postDelayed(smartAutomationRunnable, 5_000L)
        scheduleNextAutomationAlarm()
        return START_STICKY
    }

    override fun onDestroy() {
        activeInstance = null
        mainHandler.removeCallbacks(antiLostRunnable)
        mainHandler.removeCallbacks(advertisingWatchdog)
        mainHandler.removeCallbacks(l2capKeepAliveRunnable)
        mainHandler.removeCallbacks(smartAutomationRunnable)
        cancelPendingAncsConnect()
        cancelAutomationAlarm()
        mainHandler.removeCallbacks(gattOpTimeoutRunnable)
        try { unregisterReceiver(bondStateReceiver) } catch (_: Exception) {}
        try { unregisterReceiver(batteryReceiver) } catch (_: Exception) {}
        try { unregisterReceiver(automationWakeReceiver) } catch (_: Exception) {}
        stopFindWatch()
        stopAdvertising()
        offBodyMonitor.stop()
        healthManager.stopPassiveMonitoring()
        samsungSensorManager.disconnect()
        l2capServer?.stop()
        hidRemote?.stop()
        closeClientGatt()
        gattServer?.close()
        BridgeRepository.setConnectionState(ConnectionState.STOPPED)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    fun performAncsAction(uid: Int, positive: Boolean) {
        ancsClient.performAction(uid, positive)
        if (!positive) {
            BridgeRepository.removeNotification(uid)
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(uid)
        }
    }

    fun sendMediaCommand(command: Byte) {
        amsClient.sendCommand(command)
    }

    fun sendL2capPacket(type: Byte, payload: ByteArray, onWriteSuccess: () -> Unit = {}): Boolean {
        return l2capServer?.send(type, payload) {
            lastL2capTxMs = System.currentTimeMillis()
            onWriteSuccess()
        } ?: false
    }

    fun sendFindIphone(start: Boolean) {
        val json = JSONObject().put("action", if (start) "start" else "stop").toString()
        sendL2capPacket(PacketType.FIND_DEVICE, json.toByteArray(Charsets.UTF_8))
        sendGattControlNotification(if (start) "FIND_START" else "FIND_STOP")
    }

    @Suppress("DEPRECATION")
    private fun sendGattControlNotification(command: String) {
        val server = gattServer ?: return
        val iphone = connectedIphone ?: return
        val ch = controlGattChar ?: return
        val bytes = command.toByteArray(Charsets.UTF_8)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                server.notifyCharacteristicChanged(iphone, ch, false, bytes)
            } else {
                ch.value = bytes
                server.notifyCharacteristicChanged(iphone, ch, false)
            }
        }
    }

    fun sendClipboardToIphone(text: String) {
        val json = JSONObject()
            .put("text", text)
            .put("timestampMs", System.currentTimeMillis())
            .toString()
        sendL2capPacket(PacketType.CLIPBOARD_SYNC, json.toByteArray(Charsets.UTF_8))
    }

    fun triggerCameraShutter(): Boolean {
        hidRemote?.start(connectedIphone)
        return hidRemote?.triggerShutter() ?: false
    }

    fun startWorkout(type: String) {
        samsungSensorManager.cancelHrRecoveryCheck()
        healthManager.startWorkout(type)
        samsungSensorManager.startWorkoutSweatLoss(type)
    }

    fun stopWorkout(measureRecovery: Boolean = true) {
        isAutoWorkout = false
        healthManager.stopWorkout()
        samsungSensorManager.stopWorkoutSweatLoss()
        if (measureRecovery && !isWatchCharging()) {
            samsungSensorManager.scheduleHrRecoveryCheck()
        }
    }

    fun logWaterFromWatch(deltaMl: Int = 250, requestTileUpdate: Boolean = true) {
        WatchTileStore.enqueuePendingWater(this, deltaMl)
        if (requestTileUpdate) {
            WatchTileStore.requestAllTileUpdates(this)
        }
        flushPendingWaterQueue()
        triggerShortVibration(longArrayOf(0, 40))
    }

    private fun flushPendingWaterQueue() {
        val events = WatchTileStore.getPendingWaterEvents(this)
        for (ev in events) {
            val id = ev.optString("id")
            val bytes = ev.toString().toByteArray(Charsets.UTF_8)
            sendL2capPacket(PacketType.WATER_LOG, bytes) {
                if (id.isNotBlank()) {
                    WatchTileStore.removePendingWaterEvent(this, id)
                }
            }
        }
    }

    private fun automationWakePendingIntent(): PendingIntent {
        val intent = Intent(ACTION_AUTOMATION_WAKE).setPackage(packageName)
        return PendingIntent.getBroadcast(
            this,
            2002,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun scheduleNextAutomationAlarm() {
        val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intervalMs = if (isQuietModeActive() || samsungSensorManager.ecoModeEnabled) 15 * 60_000L else 5 * 60_000L
        val triggerAt = SystemClock.elapsedRealtime() + intervalMs
        runCatching {
            am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, automationWakePendingIntent())
        }
    }

    private fun cancelAutomationAlarm() {
        val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        runCatching { am.cancel(automationWakePendingIntent()) }
    }

    private fun isLowBattery(): Boolean = lastReportedBatteryPct in 1..14 && !isWatchCharging()

    private fun isQuietModeActive(): Boolean = isWatchCharging() || samsungSensorManager.isSleepTracking.value

    private fun isWatchCharging(): Boolean {
        lastReportedCharging?.let { return it }
        val status = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val plugged = status?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        return plugged != 0
    }

    private fun handleOffBodyChanged(onWrist: Boolean) {
        if (!onWrist) {
            if (samsungSensorManager.isSleepTracking.value) {
                samsungSensorManager.stopSleepTracking(manual = false)
            }
            if (samsungSensorManager.measureState.value.activeSensor == "Пот") {
                samsungSensorManager.stopActiveMeasurement()
            }
            if (BridgeRepository.isWorkoutActive.value) {
                stopWorkout(measureRecovery = false)
            }
        } else {
            evaluateSmartAutomations()
        }
    }

    private fun handleBedtimeDim(sleeping: Boolean) {
        if (!android.provider.Settings.System.canWrite(this)) return
        val prefs = getSharedPreferences("bridge_device_prefs", Context.MODE_PRIVATE)
        if (sleeping) {
            val current = runCatching {
                android.provider.Settings.System.getInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS)
            }.getOrDefault(-1)
            if (current > 20) {
                prefs.edit().putInt("pre_sleep_brightness", current).apply()
                runCatching {
                    android.provider.Settings.System.putInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, 15)
                }
            }
        } else {
            val saved = prefs.getInt("pre_sleep_brightness", -1)
            if (saved > 0) {
                prefs.edit().remove("pre_sleep_brightness").apply()
                runCatching {
                    android.provider.Settings.System.putInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, saved)
                }
            }
        }
    }

    private fun evaluateSmartAutomations() {
        val now = System.currentTimeMillis()
        val charging = isWatchCharging()
        if (charging || !offBodyMonitor.isOnWrist) {
            if (samsungSensorManager.isSleepTracking.value) {
                samsungSensorManager.stopSleepTracking(manual = false)
            }
            if (samsungSensorManager.measureState.value.activeSensor == "Пот") {
                samsungSensorManager.stopActiveMeasurement()
            }
            if (BridgeRepository.isWorkoutActive.value) {
                stopWorkout(measureRecovery = false)
            }
            return
        }
        if (isLowBattery()) return

        if (BridgeRepository.isWorkoutActive.value) {
            healthManager.checkAutoPause(now)
            val idleMs = now - BridgeRepository.lastStepActivityMs
            if (isAutoWorkout && idleMs >= 5 * 60_000L) {
                stopWorkout()
                return
            }
            if (idleMs >= 10 * 60_000L) {
                samsungSensorManager.probeOnWristAndRest { onWrist, _ ->
                    if (!onWrist && BridgeRepository.isWorkoutActive.value) {
                        stopWorkout()
                    }
                }
            }
            return
        }

        if (!samsungSensorManager.isSleepTracking.value && !samsungSensorManager.ecoModeEnabled) {
            val steps2m = BridgeRepository.stepsInLast(120_000L, now)
            if (steps2m >= 160) {
                val hr = BridgeRepository.latestHeartRate.value
                val type = if (steps2m >= 260 || hr >= 125) "running" else "walking"
                isAutoWorkout = true
                startWorkout(type)
                triggerShortVibration(longArrayOf(0, 40))
                return
            }
        }

        val cal = java.util.Calendar.getInstance()
        val hour = cal.get(java.util.Calendar.HOUR_OF_DAY)
        val isNight = hour >= 21 || hour < 11

        if (samsungSensorManager.isSleepTracking.value && samsungSensorManager.isAutoSleepSession) {
            if (BridgeRepository.recentStepsDuringSleep >= 25) {
                samsungSensorManager.stopSleepTracking(manual = false)
            }
            return
        }

        if (!isNight && BridgeRepository.recentStepsDuringSleep >= 25) {
            samsungSensorManager.autoSleepDismissedTonight = false
        }

        if (!samsungSensorManager.isSleepTracking.value && !samsungSensorManager.autoSleepDismissedTonight) {
            val idleMs = now - BridgeRepository.lastStepActivityMs
            val requiredIdleMs = if (isNight) 20 * 60_000L else 30 * 60_000L
            val maxRestHr = if (isNight) 85 else 75
            if (idleMs >= requiredIdleMs && now - lastAutoSleepProbeMs >= 15 * 60_000L) {
                lastAutoSleepProbeMs = now
                lastPeriodicHrMs = now
                samsungSensorManager.probeOnWristAndRest { onWrist, hrBpm ->
                    if (!onWrist) return@probeOnWristAndRest
                    val ts = System.currentTimeMillis()
                    lastPeriodicHrMs = ts
                    if (hrBpm > 0) {
                        BridgeRepository.setLatestHeartRate(hrBpm)
                        healthQueue.enqueue(HealthSampleEntity("gw7_hr_${ts / 60_000L}", "heart_rate", hrBpm.toDouble(), ts, ts))
                        flushHealthQueueBatched()
                    }
                    if (hrBpm in 35..maxRestHr && !isWatchCharging() && !BridgeRepository.isWorkoutActive.value) {
                        val backdatedStart = ts - idleMs.coerceAtMost(30 * 60_000L)
                        samsungSensorManager.startSleepTracking(auto = true, customStartMs = backdatedStart)
                    }
                }
            }
        }
        if (!samsungSensorManager.isSleepTracking.value && !samsungSensorManager.measureState.value.isMeasuring && !BridgeRepository.isWorkoutActive.value) {
            val hrInterval = if (samsungSensorManager.ecoModeEnabled) 30 * 60_000L else 15 * 60_000L
            if (now - lastPeriodicHrMs >= hrInterval) {
                lastPeriodicHrMs = now
                samsungSensorManager.probeOnWristAndRest { onWrist, hrBpm ->
                    if (onWrist && hrBpm > 0) {
                        val ts = System.currentTimeMillis()
                        BridgeRepository.recordOnWrist(ts)
                        BridgeRepository.setLatestHeartRate(hrBpm)
                        healthQueue.enqueue(HealthSampleEntity("gw7_hr_${ts / 60_000L}", "heart_rate", hrBpm.toDouble(), ts, ts))
                        flushHealthQueueBatched()
                    }
                }
            }
        }
        if (!samsungSensorManager.isSleepTracking.value && !samsungSensorManager.ecoModeEnabled && hour in 10..20 && (lastReportedBatteryPct < 0 || lastReportedBatteryPct >= 20)) {
            if (now - BridgeRepository.lastStepActivityMs >= 60 * 60_000L && now - lastSedentaryAlertMs >= 60 * 60_000L) {
                lastSedentaryAlertMs = now
                triggerShortVibration(longArrayOf(0, 80, 100, 80))
            }
        }
    }

    fun toggleMuteAllFromWatch() {
        val next = !BridgeRepository.muteAll.value
        BridgeRepository.setMuteRule("*", next)
        BridgeRepository.saveMutePrefs(this)
        val json = JSONObject().put("bundleId", "*").put("muted", next).toString()
        sendL2capPacket(PacketType.MUTE_RULE, json.toByteArray(Charsets.UTF_8))
    }

    fun sendCameraControl(action: String) {
        val json = JSONObject().put("action", action).toString().toByteArray(Charsets.UTF_8)
        sendL2capPacket(PacketType.CAMERA_CONTROL, json)
    }

    fun muteAppFromWatch(bundleId: String) = muteAppTemporarilyFromWatch(bundleId, 3_600_000L)

    fun muteAppTemporarilyFromWatch(bundleId: String, durationMs: Long = 3_600_000L) {
        if (bundleId.isBlank()) return
        val expiresAt = System.currentTimeMillis() + durationMs
        BridgeRepository.setMuteRule(bundleId, true, expiresAt)
        BridgeRepository.saveMutePrefs(this)
        val json = JSONObject()
            .put("bundleId", bundleId)
            .put("muted", true)
            .put("expiresAtMs", expiresAt)
            .toString()
        sendL2capPacket(PacketType.MUTE_RULE, json.toByteArray(Charsets.UTF_8))
    }

    fun sendQuickReply(notif: AncsNotification, replyText: String) {
        val json = JSONObject()
            .put("appId", notif.appId)
            .put("title", notif.title)
            .put("replyText", replyText)
            .toString()
        sendL2capPacket(PacketType.QUICK_REPLY, json.toByteArray(Charsets.UTF_8))
        performAncsAction(notif.uid, positive = false)
    }

    fun sendDiscoveredApps() {
        mainHandler.removeCallbacks(discoveredAppsDebounceRunnable)
        mainHandler.postDelayed(discoveredAppsDebounceRunnable, 1500L)
    }

    fun flushHealthQueue() {
        lastHealthFlushMs = System.currentTimeMillis()
        val batch = healthQueue.peekBatch(50)
        if (batch.isNotEmpty()) {
            val sent = sendL2capPacket(PacketType.HEALTH_BATCH, healthQueue.toBatchJson(batch))
            if (!sent && connectedIphone != null) {
                val now = System.currentTimeMillis()
                if (now - lastSyncWakeNotifyMs >= 5 * 60_000L) {
                    lastSyncWakeNotifyMs = now
                    sendGattControlNotification("SYNC_WAKE")
                }
            }
        }
    }

    private fun flushHealthQueueBatched() {
        val now = System.currentTimeMillis()
        val interval = if (samsungSensorManager.ecoModeEnabled) 900_000L else 600_000L
        if (now - lastHealthFlushMs >= interval) {
            flushHealthQueue()
        }
    }

    fun sendWatchBatteryStatus() {
        val status = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = status?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = status?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val plugged = status?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val percent = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val json = JSONObject()
            .put("percent", percent)
            .put("isCharging", plugged != 0)
            .toString()
        sendL2capPacket(PacketType.BATTERY_STATUS, json.toByteArray(Charsets.UTF_8))
    }

    private fun startBridgeServerAndAdvertising() {
        val adapter = bluetoothAdapter ?: return
        if (l2capServer == null) {
            l2capServer = L2capBridgeServer(
                adapter = adapter,
                onFrameReceived = { frame -> handleL2capFrame(frame) },
                onClientConnected = {
                    sendWatchBatteryStatus()
                    flushHealthQueue()
                    flushPendingWaterQueue()
                    sendDiscoveredApps()
                    samsungSensorManager.pushCurrentStatus()
                    sendDiagnosticsSnapshot()
                    mainHandler.removeCallbacks(l2capKeepAliveRunnable)
                    mainHandler.postDelayed(l2capKeepAliveRunnable, 25_000)
                    mainHandler.post { scheduleAncsConnect(connectedIphone, delayMs = 500L) }
                },
                onClientDisconnected = {
                    mainHandler.removeCallbacks(l2capKeepAliveRunnable)
                },
                isAllowedRemoteDevice = { remote ->
                    val active = connectedIphone
                    active == null || remote?.address == active.address
                }
            ).also { it.start() }
        }

        if (hidRemote == null) {
            hidRemote = HidCameraRemote(this, adapter)
        }

        if (gattServer == null) {
            gattServer = bluetoothManager.openGattServer(this, gattServerCallback)
            val service = BluetoothGattService(
                BridgeUuids.BRIDGE_SERVICE,
                BluetoothGattService.SERVICE_TYPE_PRIMARY
            )

            val psmChar = BluetoothGattCharacteristic(
                BridgeUuids.L2CAP_PSM_CHAR,
                BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED
            ).apply {
                addDescriptor(
                    BluetoothGattDescriptor(
                        BridgeUuids.CCCD,
                        BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE
                    )
                )
            }
            val controlChar = BluetoothGattCharacteristic(
                BridgeUuids.CONTROL_CHAR,
                BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED
            ).apply {
                addDescriptor(
                    BluetoothGattDescriptor(
                        BridgeUuids.CCCD,
                        BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE
                    )
                )
            }
            controlGattChar = controlChar
            val infoChar = BluetoothGattCharacteristic(
                BridgeUuids.DEVICE_INFO_CHAR,
                BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ
            )

            service.addCharacteristic(psmChar)
            service.addCharacteristic(controlChar)
            service.addCharacteristic(infoChar)
            gattServer?.addService(service)
        }

        startAdvertising()
    }

    private fun sendDiagnosticsSnapshot() {
        val now = System.currentTimeMillis()
        val uptimeSec = if (BridgeRepository.sessionStartedMs > 0L) ((now - BridgeRepository.sessionStartedMs) / 1000L).coerceAtLeast(0L) else 0L
        val json = JSONObject().apply {
            put("protocolVersion", PacketType.PROTOCOL_VERSION)
            put("gattConnected", connectedIphone != null)
            put("l2capConnected", l2capServer != null && connectedIphone != null)
            put("ancsReady", BridgeRepository.ancsReady)
            put("amsReady", BridgeRepository.amsReady)
            put("reconnectCount", BridgeRepository.reconnectCount)
            put("uptimeSec", uptimeSec)
            put("lastError", BridgeRepository.lastError)
        }.toString().toByteArray(Charsets.UTF_8)
        sendL2capPacket(PacketType.DIAGNOSTICS_SNAPSHOT, json)
    }

    private fun handleL2capFrame(frame: BridgeFrame) {
        when (frame.type) {
            PacketType.HELLO -> {
                sendDiagnosticsSnapshot()
            }
            PacketType.BATTERY_STATUS -> {
                val obj = JSONObject(String(frame.payload, Charsets.UTF_8))
                BridgeRepository.setIphoneBattery(
                    BatteryInfo(obj.optInt("percent", -1), obj.optBoolean("isCharging", false))
                )
            }
            PacketType.FIND_DEVICE -> {
                val obj = JSONObject(String(frame.payload, Charsets.UTF_8))
                if (obj.optString("action") == "start") startFindWatch() else stopFindWatch()
            }
            PacketType.CLIPBOARD_SYNC -> {
                val obj = JSONObject(String(frame.payload, Charsets.UTF_8))
                val text = obj.optString("text")
                BridgeRepository.setClipboardText(text)
                mainHandler.post {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Bridge", text))
                }
            }
            PacketType.MUTE_RULE -> {
                val obj = JSONObject(String(frame.payload, Charsets.UTF_8))
                BridgeRepository.setMuteRule(
                    obj.getString("bundleId"),
                    obj.getBoolean("muted"),
                    obj.optLong("expiresAtMs", 0L)
                )
                BridgeRepository.saveMutePrefs(this)
            }
            PacketType.PHOTO_META -> photoReceiver.handleMeta(frame.payload)
            PacketType.PHOTO_CHUNK -> photoReceiver.handleChunk(frame.payload)
            PacketType.WIFI_TRANSFER_INFO -> photoReceiver.handleWifiTransferInfo(frame.payload)
            PacketType.ALARM_SYNC -> AlarmScheduler.syncFromJson(this, frame.payload)
            PacketType.HEALTH_ACK -> {
                val obj = JSONObject(String(frame.payload, Charsets.UTF_8))
                val arr: JSONArray = obj.optJSONArray("syncIds") ?: return
                val ids = List(arr.length()) { idx -> arr.getString(idx) }
                healthQueue.markAcked(ids)
                if (ids.size >= 50) {
                    flushHealthQueue()
                }
            }
            PacketType.HEALTH_SUMMARY -> {
                val obj = JSONObject(String(frame.payload, Charsets.UTF_8))
                BridgeRepository.setHealthSummary(
                    HealthSummary(
                        totalSteps = obj.optInt("totalSteps", 0),
                        activeCalories = obj.optInt("activeCalories", 0),
                        distanceMeters = obj.optInt("distanceMeters", 0),
                        updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis())
                    )
                )
                WatchTileStore.saveFromHealthSummaryJson(this, obj)
                WatchTileStore.requestAllTileUpdates(this)
                com.bridge.personal.wear.complications.BridgeComplicationUpdater.requestAllUpdates(this)
            }
            PacketType.DEVICE_CONTROL -> {
                val statusBytes = DeviceControlHandler.handleCommand(this, frame.payload)
                samsungSensorManager.ecoModeEnabled = DeviceControlHandler.isEcoMode(this)
                sendL2capPacket(PacketType.DEVICE_STATUS, statusBytes)
            }
            PacketType.USER_PROFILE -> {
                samsungSensorManager.updateUserProfile(frame.payload)
            }
            PacketType.REMOTE_SENSOR_CMD -> {
                samsungSensorManager.handleRemoteCommand(frame.payload)
            }
            PacketType.BACKUP_SYNC -> {
                if (WatchBackupStore.saveBackup(this, frame.payload)) {
                    Log.i(TAG, "Saved iOS backup on Watch (${frame.payload.size} bytes)")
                }
            }
            PacketType.BACKUP_REQUEST -> {
                WatchBackupStore.loadBackup(this)?.let { backup ->
                    sendL2capPacket(PacketType.BACKUP_SYNC, backup)
                    Log.i(TAG, "Sent stored backup to iPhone (${backup.size} bytes)")
                }
            }
            PacketType.POWER_PRESET -> {
                val preset = JSONObject(String(frame.payload, Charsets.UTF_8)).optString("preset", "balanced")
                val eco = preset == "eco"
                samsungSensorManager.ecoModeEnabled = eco
                DeviceControlHandler.handleCommand(this, JSONObject().put("action", "setEcoMode").put("value", eco).toString().toByteArray(Charsets.UTF_8))
                Log.i(TAG, "Applied power preset: $preset")
            }
            PacketType.FOCUS_DND_SYNC -> {
                val obj = JSONObject(String(frame.payload, Charsets.UTF_8))
                val dnd = obj.optBoolean("dndEnabled", false)
                val bedtimeDim = obj.optBoolean("bedtimeDim", false)
                handleBedtimeDim(bedtimeDim || dnd)
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (nm.isNotificationPolicyAccessGranted) {
                    nm.setInterruptionFilter(
                        if (dnd) NotificationManager.INTERRUPTION_FILTER_PRIORITY
                        else NotificationManager.INTERRUPTION_FILTER_ALL
                    )
                }
                Log.i(TAG, "Focus/DND sync: dnd=$dnd bedtimeDim=$bedtimeDim")
            }
            PacketType.CALENDAR_SYNC -> {
                getSharedPreferences("bridge_lifestyle", Context.MODE_PRIVATE)
                    .edit().putString("calendar_json", String(frame.payload, Charsets.UTF_8)).apply()
            }
            PacketType.WEATHER_SYNC -> {
                getSharedPreferences("bridge_lifestyle", Context.MODE_PRIVATE)
                    .edit().putString("weather_json", String(frame.payload, Charsets.UTF_8)).apply()
            }
            PacketType.QR_WALLET_SYNC -> {
                getSharedPreferences("bridge_lifestyle", Context.MODE_PRIVATE)
                    .edit().putString("qr_wallet_json", String(frame.payload, Charsets.UTF_8)).apply()
            }
            PacketType.CAMERA_PREVIEW_FRAME -> {
                BridgeRepository.setCameraPreviewJpeg(frame.payload)
            }
            PacketType.WATCHFACE_CONFIG -> {
                val obj = JSONObject(String(frame.payload, Charsets.UTF_8))
                com.bridge.personal.wear.watchface.WatchFaceConfigStore.saveFromJson(this, obj)
                com.bridge.personal.wear.complications.BridgeComplicationUpdater.requestUpdate(
                    this,
                    com.bridge.personal.wear.complications.WatchFaceBackgroundComplicationService::class.java
                )
                Log.i(TAG, "Updated WatchFaceConfig: style=${obj.optString("style")}")
            }
        }
    }

    private fun startFindWatch() {
        BridgeRepository.setFindingWatch(true)
        triggerShortVibration(longArrayOf(0, 600, 300, 600), repeat = 0)
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        findWatchRingtone = RingtoneManager.getRingtone(this, uri)?.apply { play() }
    }

    fun stopFindWatch() {
        BridgeRepository.setFindingWatch(false)
        val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
        vm.defaultVibrator.cancel()
        findWatchRingtone?.stop()
        findWatchRingtone = null
    }

    private fun triggerShortVibration(pattern: LongArray, repeat: Int = -1) {
        val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
        vm.defaultVibrator.vibrate(VibrationEffect.createWaveform(pattern, repeat))
    }

    private fun startAdvertising() {
        advertiser = bluetoothAdapter?.bluetoothLeAdvertiser ?: return
        val elapsedDisconnected = System.currentTimeMillis() - disconnectedSinceMs
        val (advMode, txPower, watchdogMs) = when {
            elapsedDisconnected < 60_000L -> Triple(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY, AdvertiseSettings.ADVERTISE_TX_POWER_HIGH, 15_000L)
            elapsedDisconnected < 300_000L -> Triple(AdvertiseSettings.ADVERTISE_MODE_BALANCED, AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM, 30_000L)
            else -> Triple(AdvertiseSettings.ADVERTISE_MODE_LOW_POWER, AdvertiseSettings.ADVERTISE_TX_POWER_LOW, 60_000L)
        }
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(advMode)
            .setConnectable(true)
            .setTimeout(0)
            .setTxPowerLevel(txPower)
            .build()

        // Keep main packet <= 31 bytes (Flags 3B + 128-bit UUID 18B = 21B; device name would exceed 31B)
        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .addServiceUuid(ParcelUuid(BridgeUuids.BRIDGE_SERVICE))
            .build()

        val scanResponse = AdvertiseData.Builder()
            .addServiceSolicitationUuid(ParcelUuid(BridgeUuids.ANCS_SERVICE))
            .build()

        advertiser?.startAdvertising(settings, data, scanResponse, advertiseCallback)
        BridgeRepository.setConnectionState(ConnectionState.ADVERTISING)
        mainHandler.removeCallbacks(advertisingWatchdog)
        mainHandler.postDelayed(advertisingWatchdog, watchdogMs)
    }

    private fun restartAdvertising() {
        stopAdvertising()
        startAdvertising()
    }

    private fun stopAdvertising() {
        try {
            advertiser?.stopAdvertising(advertiseCallback)
        } catch (_: Exception) {
        }
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            Log.i(TAG, "Advertising started")
        }

        override fun onStartFailure(errorCode: Int) {
            Log.e(TAG, "Advertising failed: $errorCode, retrying in 2s")
            mainHandler.postDelayed({
                if (connectedIphone == null && activeInstance != null) {
                    startAdvertising()
                }
            }, 2000)
        }
    }

    private val gattServerCallback = object : BluetoothGattServerCallback() {
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            mainHandler.post {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    mainHandler.removeCallbacks(antiLostRunnable)
                    mainHandler.removeCallbacks(advertisingWatchdog)
                    stopAdvertising()
                    connectedIphone = device
                    ancsRetryCount = 0
                    ancsDisconnectRetries = 0
                    if (BridgeRepository.sessionStartedMs > 0L) {
                        BridgeRepository.reconnectCount++
                    }
                    BridgeRepository.sessionStartedMs = System.currentTimeMillis()
                    l2capServer?.closeActiveClient()
                    closeClientGatt()
                    BridgeRepository.setConnectionState(ConnectionState.CONNECTED, device.name ?: "iPhone")
                    updateServiceNotification("Connected: ${device.name ?: "iPhone"}")
                    scheduleAncsConnect(device, delayMs = 3_500L)
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    val stillConnected = runCatching {
                        bluetoothManager.getConnectionState(device, BluetoothProfile.GATT_SERVER) == BluetoothProfile.STATE_CONNECTED
                    }.getOrDefault(false)
                    if (BleReconnectPolicy.shouldIgnoreDisconnect(connectedIphone?.address, device.address, stillConnected)) {
                        Log.i(TAG, "Ignoring stale GATT disconnect for ${device.address}")
                        return@post
                    }
                    disconnectedSinceMs = System.currentTimeMillis()
                    connectedIphone = null
                    BridgeRepository.ancsReady = false
                    BridgeRepository.amsReady = false
                    cancelPendingAncsConnect()
                    l2capServer?.closeActiveClient()
                    closeClientGatt()
                    synchronized(gattLock) {
                        gattQueue.clear()
                        gattBusy = false
                    }
                    BridgeRepository.setConnectionState(ConnectionState.ADVERTISING)
                    updateServiceNotification("Waiting for iPhone...")
                    restartAdvertising()
                    mainHandler.postDelayed(antiLostRunnable, 4000)
                }
            }
        }

        override fun onCharacteristicReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            characteristic: BluetoothGattCharacteristic
        ) {
            val psm = l2capServer?.psm ?: 0
            val fullValue = when (characteristic.uuid) {
                BridgeUuids.DEVICE_INFO_CHAR -> "GW7-Bridge-0.4.0".toByteArray()
                BridgeUuids.L2CAP_PSM_CHAR -> ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(psm.toShort()).array()
                else -> ByteArray(0)
            }
            if (offset > fullValue.size) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_INVALID_OFFSET, offset, null)
            } else {
                val slice = fullValue.copyOfRange(offset, fullValue.size)
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, slice)
            }
        }

        override fun onExecuteWrite(device: BluetoothDevice, requestId: Int, execute: Boolean) {
            gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null)
        }

        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?
        ) {
            if (characteristic.uuid == BridgeUuids.CONTROL_CHAR && value != null) {
                val cmd = String(value, Charsets.UTF_8)
                if (cmd == "RESET_L2CAP") {
                    val newPsm = l2capServer?.restartServer() ?: 0
                    Log.i(TAG, "RESET_L2CAP requested by iPhone, new PSM=$newPsm")
                }
            }
            if (responseNeeded) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, value)
            }
        }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?
        ) {
            if (responseNeeded) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, value)
            }
        }
    }

    private fun cancelPendingAncsConnect() {
        pendingAncsConnectRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingAncsConnectRunnable = null
    }

    private fun scheduleAncsConnect(device: BluetoothDevice?, delayMs: Long) {
        cancelPendingAncsConnect()
        if (device == null) return
        val r = Runnable {
            pendingAncsConnectRunnable = null
            if (connectedIphone?.address == device.address && clientGatt == null) {
                connectToIphoneAncs(device)
            }
        }
        pendingAncsConnectRunnable = r
        mainHandler.postDelayed(r, delayMs)
    }

    private fun closeClientGatt() {
        mainHandler.removeCallbacks(gattOpTimeoutRunnable)
        val old = clientGatt ?: return
        clientGatt = null
        runCatching { old.disconnect() }
        runCatching { old.close() }
    }

    private fun connectToIphoneAncs(device: BluetoothDevice) {
        if (connectedIphone?.address != device.address) return
        closeClientGatt()
        synchronized(gattLock) {
            gattQueue.clear()
            gattBusy = false
        }
        clientGatt = device.connectGatt(this, false, gattClientCallback, BluetoothDevice.TRANSPORT_LE)
    }

    private val gattClientCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                ancsDisconnectRetries = 0
                mainHandler.postDelayed({
                    if (clientGatt === gatt) {
                        gatt.discoverServices()
                    }
                }, 300L)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                mainHandler.removeCallbacks(gattOpTimeoutRunnable)
                synchronized(gattLock) {
                    gattQueue.clear()
                    gattBusy = false
                }
                mainHandler.post {
                    if (clientGatt === gatt) {
                        clientGatt = null
                    }
                    runCatching { gatt.close() }
                    val activeIphone = connectedIphone
                    if (activeIphone != null && ancsDisconnectRetries < 4) {
                        val delays = longArrayOf(2_000L, 5_000L, 10_000L, 30_000L)
                        val delay = delays[ancsDisconnectRetries.coerceAtMost(delays.lastIndex)]
                        ancsDisconnectRetries++
                        Log.w(TAG, "ANCS client disconnected, scheduling retry #$ancsDisconnectRetries in ${delay}ms")
                        scheduleAncsConnect(activeIphone, delayMs = delay)
                    }
                }
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            gatt.discoverServices()
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) return

            val ancs = gatt.getService(BridgeUuids.ANCS_SERVICE)
            if (ancs != null) {
                val ns = ancs.getCharacteristic(BridgeUuids.ANCS_NOTIFICATION_SOURCE)
                val cp = ancs.getCharacteristic(BridgeUuids.ANCS_CONTROL_POINT)
                val ds = ancs.getCharacteristic(BridgeUuids.ANCS_DATA_SOURCE)
                if (ns != null && cp != null && ds != null) {
                    ancsClient.attachCharacteristics(cp)
                    enqueueDescWrite(ds)
                    enqueueDescWrite(ns)
                    BridgeRepository.ancsReady = true
                }
            }

            val ams = gatt.getService(BridgeUuids.AMS_SERVICE)
            if (ams != null) {
                val rc = ams.getCharacteristic(BridgeUuids.AMS_REMOTE_COMMAND)
                val eu = ams.getCharacteristic(BridgeUuids.AMS_ENTITY_UPDATE)
                if (rc != null && eu != null) {
                    amsClient.attachCharacteristics(rc, eu)
                    BridgeRepository.amsReady = true
                }
            }
            sendDiagnosticsSnapshot()
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            mainHandler.removeCallbacks(gattOpTimeoutRunnable)
            synchronized(gattLock) { gattBusy = false }
            if (status != BluetoothGatt.GATT_SUCCESS && ancsRetryCount < 3) {
                ancsRetryCount++
                Log.w(TAG, "Descriptor write failed (status=$status), retrying ANCS discovery ($ancsRetryCount/3)")
                mainHandler.postDelayed({ gatt.discoverServices() }, 2000)
            } else {
                processNextGattOp()
            }
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            mainHandler.removeCallbacks(gattOpTimeoutRunnable)
            synchronized(gattLock) { gattBusy = false }
            processNextGattOp()
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            val data = characteristic.value ?: return
            dispatchCharacteristicChanged(characteristic.uuid, data)
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            dispatchCharacteristicChanged(characteristic.uuid, value)
        }
    }

    private fun dispatchCharacteristicChanged(uuid: UUID, value: ByteArray) {
        when (uuid) {
            BridgeUuids.ANCS_NOTIFICATION_SOURCE, BridgeUuids.ANCS_DATA_SOURCE ->
                ancsClient.onCharacteristicChanged(uuid, value)
            BridgeUuids.AMS_ENTITY_UPDATE ->
                amsClient.onCharacteristicChanged(uuid, value)
        }
    }

    private fun enqueueCharWrite(char: BluetoothGattCharacteristic, data: ByteArray) {
        synchronized(gattLock) {
            gattQueue.addLast(GattOp.WriteChar(char, data))
        }
        processNextGattOp()
    }

    private fun enqueueDescWrite(char: BluetoothGattCharacteristic) {
        synchronized(gattLock) {
            gattQueue.addLast(GattOp.WriteDesc(char))
        }
        processNextGattOp()
    }

    private fun processNextGattOp() {
        val gatt = clientGatt ?: return
        val op: GattOp
        synchronized(gattLock) {
            if (gattBusy) return
            op = gattQueue.pollFirst() ?: return
            gattBusy = true
        }

        val dispatched: Boolean = when (op) {
            is GattOp.WriteChar -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    gatt.writeCharacteristic(op.char, op.data, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
                } else {
                    @Suppress("DEPRECATION")
                    op.char.value = op.data
                    @Suppress("DEPRECATION")
                    gatt.writeCharacteristic(op.char)
                }
            }
            is GattOp.WriteDesc -> {
                gatt.setCharacteristicNotification(op.char, true)
                val cccd = op.char.getDescriptor(BridgeUuids.CCCD)
                if (cccd == null) {
                    synchronized(gattLock) { gattBusy = false }
                    processNextGattOp()
                    return
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    gatt.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
                } else {
                    @Suppress("DEPRECATION")
                    cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    @Suppress("DEPRECATION")
                    gatt.writeDescriptor(cccd)
                }
            }
        }
        if (dispatched) {
            mainHandler.removeCallbacks(gattOpTimeoutRunnable)
            mainHandler.postDelayed(gattOpTimeoutRunnable, 5_000L)
        } else {
            synchronized(gattLock) { gattBusy = false }
            mainHandler.postDelayed({ processNextGattOp() }, 300L)
        }
    }

    private fun createNotificationChannels() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_SERVICE, "Bridge Connection", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ANCS, "iPhone Notifications", NotificationManager.IMPORTANCE_HIGH)
        )
    }

    private fun buildServiceNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_SERVICE)
            .setContentTitle("Bridge Watch")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }

    private fun updateServiceNotification(text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(FG_NOTIFICATION_ID, buildServiceNotification(text))
    }

    private fun postWearNotification(notif: AncsNotification) {
        val appMeta = com.bridge.personal.wear.ui.AppRegistry.resolve(notif.appId)
        val dismissIntent = PendingIntent.getService(
            this,
            notif.uid,
            Intent(this, BridgeForegroundService::class.java).apply {
                action = ACTION_DISMISS_ANCS
                putExtra(EXTRA_ANCS_UID, notif.uid)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val burst = NotificationBurstThrottler.evaluate(notif.appId)
        val bodyText = if (burst.burstCount > 1) {
            "(${burst.burstCount}) ${notif.message.ifBlank { notif.subtitle }}"
        } else {
            notif.message.ifBlank { notif.subtitle }
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_ANCS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("${appMeta.displayName}: ${notif.title}")
            .setContentText(bodyText)
            .setColor(appMeta.colorHex)
            .setSilent(!burst.shouldVibrate)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Dismiss", dismissIntent)
            .setAutoCancel(true)

        if (notif.hasPositiveAction) {
            val posIntent = PendingIntent.getService(
                this,
                notif.uid + 100000,
                Intent(this, BridgeForegroundService::class.java).apply {
                    action = ACTION_POSITIVE_ANCS
                    putExtra(EXTRA_ANCS_UID, notif.uid)
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            builder.addAction(android.R.drawable.ic_menu_send, "Action", posIntent)
        }

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(notif.uid, builder.build())
    }
}
