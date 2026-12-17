package com.bridge.personal.wear.health

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.VibratorManager
import android.util.Log
import com.bridge.personal.wear.ble.BridgeRepository
import com.samsung.android.service.health.tracking.ConnectionListener
import com.samsung.android.service.health.tracking.HealthTracker
import com.samsung.android.service.health.tracking.HealthTrackerException
import com.samsung.android.service.health.tracking.HealthTrackingService
import com.samsung.android.service.health.tracking.data.DataPoint
import com.samsung.android.service.health.tracking.data.ExerciseType
import com.samsung.android.service.health.tracking.data.HealthTrackerType
import com.samsung.android.service.health.tracking.data.PpgType
import com.samsung.android.service.health.tracking.data.TrackerUserProfile
import com.samsung.android.service.health.tracking.data.ValueKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.sqrt

data class SensorMeasureState(
    val isMeasuring: Boolean = false,
    val activeSensor: String = "",
    val statusText: String = "",
    val hintText: String = "",
    val countdownSec: Int = 0,
    val progressPercent: Int = 0
)

/**
 * Integrates Samsung Health Sensor SDK v1.4.1 (requires Developer Mode in
 * Watch Settings -> Apps -> Health Sensor Service) for ECG, BIA, SpO2, Skin Temp, and HRV.
 */
class SamsungSensorManager(
    private val context: Context,
    private val queueStore: HealthQueueStore,
    private val onSamplesQueued: () -> Unit,
    private val onEcgCompleted: (ByteArray) -> Unit,
    private val onBiaCompleted: (ByteArray) -> Unit,
    private val onPpgRespCompleted: (ByteArray) -> Unit = {},
    private val onSweatLossCompleted: (ByteArray) -> Unit = {},
    private val onStatusChanged: (ByteArray) -> Unit = {}
) {
    companion object {
        private const val TAG = "SamsungSensorMgr"
        private const val PROFILE_PREFS = "bridge_user_profile"
    }

    private val _measureState = MutableStateFlow(SensorMeasureState())
    val measureState: StateFlow<SensorMeasureState> = _measureState.asStateFlow()

    private val _isSleepTracking = MutableStateFlow(false)
    val isSleepTracking: StateFlow<Boolean> = _isSleepTracking.asStateFlow()

    private var trackingService: HealthTrackingService? = null
    private var activeTracker: HealthTracker? = null
    private var isServiceConnected = false
    private val pendingActions = ArrayDeque<() -> Unit>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var countdownRunnable: Runnable? = null
    private var countdownToken = 0
    private var latestSweatMl: Float = 0f
    private var workoutSweatTracker: HealthTracker? = null
    private var workoutSweatMl: Float = 0f
    private var workoutSweatType: String = "running"
    private val sleepTrackers = mutableListOf<HealthTracker>()
    private var sleepStartMs: Long = 0L
    private var sleepSpO2Runnable: Runnable? = null
    private var sleepDutyCycleRunnable: Runnable? = null
    private var activeBurstEndRunnable: Runnable? = null
    private var activeTempTimeoutRunnable: Runnable? = null
    private var measureTimeoutRunnable: Runnable? = null
    private var hrRecoveryRunnable: Runnable? = null
    private var silentSpO2Tracker: HealthTracker? = null
    private var sleepBurstCount: Int = 0
    private var sleepOffWristStreak: Int = 0
    @Volatile
    var ecoModeEnabled: Boolean = false
    @Volatile
    var lastCompletedWorkoutSweatMl: Double = 0.0
    var isOnWristProvider: () -> Boolean = { true }
    var onSleepStateChanged: ((sleeping: Boolean, savedMinutes: Int) -> Unit)? = null
    var isAutoSleepSession: Boolean = false
        private set
    var autoSleepDismissedTonight: Boolean = false
    private var lastEmittedStatusKey: String = ""
    private var lastEmittedProgress: Int = -1

    private var measureStateSetter: SensorMeasureState
        get() = _measureState.value
        set(value) {
            _measureState.value = value
            emitStatusToPhone()
        }

    fun pushCurrentStatus() {
        lastEmittedStatusKey = ""
        emitStatusToPhone()
    }

    private fun emitStatusToPhone() {
        val s = _measureState.value
        val sleep = _isSleepTracking.value
        val key = "${s.isMeasuring}|${s.activeSensor}|${s.statusText}|$sleep"
        val pctDiff = kotlin.math.abs(s.progressPercent - lastEmittedProgress)
        if (key == lastEmittedStatusKey && pctDiff < 10 && s.progressPercent != 0 && s.progressPercent != 100) {
            return
        }
        lastEmittedStatusKey = key
        lastEmittedProgress = s.progressPercent
        val json = JSONObject().apply {
            put("isMeasuring", s.isMeasuring)
            put("activeSensor", s.activeSensor)
            put("statusText", s.statusText)
            put("progressPercent", s.progressPercent)
            put("isSleepTracking", sleep)
        }.toString().toByteArray(Charsets.UTF_8)
        onStatusChanged(json)
    }

    fun handleRemoteCommand(payload: ByteArray) {
        val sensor = runCatching { JSONObject(String(payload, Charsets.UTF_8)).optString("sensor") }.getOrNull() ?: return
        mainHandler.post {
            when (sensor) {
                "hrv" -> measureHrv()
                "spo2" -> measureSpO2()
                "skin_temp" -> measureSkinTemp()
                "ppg" -> measurePpgAndResp()
                "sweat" -> measureSweatLoss()
                "eda" -> measureEda()
                "sleep_toggle" -> toggleSleepTracking()
                "stop" -> stopActiveMeasurement()
            }
        }
    }

    private val connectionListener = object : ConnectionListener {
        override fun onConnectionSuccess() {
            isServiceConnected = true
            Log.i(TAG, "Samsung HealthTrackingService connected")
            val actions = synchronized(pendingActions) {
                val copy = pendingActions.toList()
                pendingActions.clear()
                copy
            }
            actions.forEach { it.invoke() }
        }

        override fun onConnectionEnded() {
            isServiceConnected = false
        }

        override fun onConnectionFailed(e: HealthTrackerException) {
            isServiceConnected = false
            measureStateSetter = SensorMeasureState(
                isMeasuring = false,
                activeSensor = "",
                statusText = "Ошибка SDK: включите Developer Mode в Health Sensor Service"
            )
            Log.e(TAG, "HealthTrackingService connection failed: ${e.message}")
        }
    }

    private fun ensureConnected(action: () -> Unit) {
        if (isServiceConnected && trackingService != null) {
            action()
            return
        }
        synchronized(pendingActions) {
            pendingActions.addLast(action)
        }
        if (trackingService == null) {
            trackingService = HealthTrackingService(connectionListener, context)
        }
        trackingService?.connectService()
    }

    fun stopActiveMeasurement() {
        countdownToken++
        countdownRunnable?.let { mainHandler.removeCallbacks(it) }
        countdownRunnable = null
        measureTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        measureTimeoutRunnable = null
        if (_measureState.value.activeSensor == "Пот" && latestSweatMl > 0f) {
            val json = JSONObject().apply {
                put("timestampMs", System.currentTimeMillis())
                put("sweatLossMl", latestSweatMl.toDouble())
                put("exerciseType", "running")
            }.toString().toByteArray(Charsets.UTF_8)
            onSweatLossCompleted(json)
            latestSweatMl = 0f
        }
        runCatching { activeTracker?.unsetEventListener() }
        activeTracker = null
        measureStateSetter = SensorMeasureState()
    }

    fun updateUserProfile(payload: ByteArray) {
        runCatching {
            val obj = JSONObject(String(payload, Charsets.UTF_8))
            val prefs = context.getSharedPreferences(PROFILE_PREFS, Context.MODE_PRIVATE)
            prefs.edit()
                .putFloat("heightCm", obj.optDouble("heightCm", 175.0).toFloat())
                .putFloat("weightKg", obj.optDouble("weightKg", 75.0).toFloat())
                .putInt("age", obj.optInt("age", 25))
                .putInt("gender", obj.optInt("gender", 0))
                .apply()
            Log.i(TAG, "Updated user profile from iPhone")
        }
    }

    private fun buildUserProfile(): TrackerUserProfile {
        val prefs = context.getSharedPreferences(PROFILE_PREFS, Context.MODE_PRIVATE)
        return TrackerUserProfile.Builder()
            .setHeight(prefs.getFloat("heightCm", 175f))
            .setWeight(prefs.getFloat("weightKg", 75f))
            .setAge(prefs.getInt("age", 25))
            .setGender(prefs.getInt("gender", 0))
            .build()
    }

    private fun startWithCountdown(sensorName: String, hint: String, onReady: () -> Unit) {
        stopActiveMeasurement()
        val token = countdownToken
        fun tick(sec: Int) {
            if (token != countdownToken) return
            if (sec > 0) {
                measureStateSetter = SensorMeasureState(
                    isMeasuring = true,
                    activeSensor = sensorName,
                    statusText = "Старт через $sec...",
                    hintText = hint,
                    countdownSec = sec,
                    progressPercent = 0
                )
                mainHandler.postDelayed({ tick(sec - 1) }, 1000L).also { /* token guarded */ }
            } else {
                runCatching {
                    val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                    vm.defaultVibrator.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE))
                }
                onReady()
            }
        }
        tick(3)
    }

    fun disconnect() {
        stopActiveMeasurement()
        stopWorkoutSweatLoss()
        sleepSpO2Runnable?.let { mainHandler.removeCallbacks(it) }
        sleepSpO2Runnable = null
        sleepDutyCycleRunnable?.let { mainHandler.removeCallbacks(it) }
        sleepDutyCycleRunnable = null
        activeBurstEndRunnable?.let { mainHandler.removeCallbacks(it) }
        activeBurstEndRunnable = null
        activeTempTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        activeTempTimeoutRunnable = null
        measureTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        measureTimeoutRunnable = null
        cancelHrRecoveryCheck()
        runCatching { silentSpO2Tracker?.unsetEventListener() }
        silentSpO2Tracker = null
        if (_isSleepTracking.value) stopSleepTracking(manual = false)
        runCatching { trackingService?.disconnectService() }
        trackingService = null
        isServiceConnected = false
    }

    fun measureSpO2() {
        val hint = "Держите руку неподвижно на уровне сердца"
        startWithCountdown("SpO2", hint) {
            ensureConnected {
                val tracker = trackingService?.getHealthTracker(HealthTrackerType.SPO2_ON_DEMAND) ?: return@ensureConnected
                activeTracker = tracker
                measureStateSetter = SensorMeasureState(true, "SpO2", "Замер SpO2...", hint, 0, 15)

            tracker.setEventListener(object : HealthTracker.TrackerEventListener {
                override fun onDataReceived(list: MutableList<DataPoint>) {
                    val dp = list.lastOrNull() ?: return
                    val status = dp.getValue(ValueKey.SpO2Set.STATUS)
                    val spo2 = dp.getValue(ValueKey.SpO2Set.SPO2)
                    if (status == 2 && spo2 > 0) {
                        val ts = System.currentTimeMillis()
                        BridgeRepository.setLatestSpO2(spo2)
                        queueStore.enqueue(HealthSampleEntity("gw7_spo2_$ts", "spo2", spo2.toDouble(), ts, ts))
                        onSamplesQueued()
                        stopActiveMeasurement()
                        measureStateSetter = SensorMeasureState(false, "SpO2", "SpO2: $spo2%", progressPercent = 100)
                    }
                }
                override fun onFlushCompleted() = Unit
                override fun onError(error: HealthTracker.TrackerError) {
                    stopActiveMeasurement()
                    measureStateSetter = SensorMeasureState(false, "SpO2", "Ошибка SpO2: ${error.name}")
                }
            })
            val timeout = Runnable {
                stopActiveMeasurement()
                measureStateSetter = SensorMeasureState(false, "SpO2", "Таймаут SpO2 — держите руку неподвижно")
            }
            measureTimeoutRunnable = timeout
            mainHandler.postDelayed(timeout, 45_000L)
        }
        }
    }

    fun measureSkinTemp() {
        val hint = "Не снимайте часы, держите руку ровно"
        startWithCountdown("Температура", hint) {
            ensureConnected {
                val tracker = trackingService?.getHealthTracker(HealthTrackerType.SKIN_TEMPERATURE_ON_DEMAND) ?: return@ensureConnected
                activeTracker = tracker
                measureStateSetter = SensorMeasureState(true, "Температура", "Замер температуры...", hint, 0, 30)

            tracker.setEventListener(object : HealthTracker.TrackerEventListener {
                override fun onDataReceived(list: MutableList<DataPoint>) {
                    val dp = list.lastOrNull() ?: return
                    val temp = dp.getValue(ValueKey.SkinTemperatureSet.OBJECT_TEMPERATURE)
                    val ambient = dp.getValue(ValueKey.SkinTemperatureSet.AMBIENT_TEMPERATURE)
                    if (temp > 20f) {
                        val ts = System.currentTimeMillis()
                        queueStore.enqueue(HealthSampleEntity("gw7_skin_temp_$ts", "skin_temp", temp.toDouble(), ts, ts))
                        val hasAmbient = ambient in -20f..60f
                        if (hasAmbient) {
                            queueStore.enqueue(HealthSampleEntity("gw7_ambient_temp_$ts", "ambient_temp", ambient.toDouble(), ts, ts))
                        }
                        onSamplesQueued()
                        stopActiveMeasurement()
                        val text = if (hasAmbient) {
                            String.format("Кожа %.1f°C • Среда %.1f°C", temp, ambient)
                        } else {
                            String.format("Кожа %.1f°C", temp)
                        }
                        measureStateSetter = SensorMeasureState(false, "Температура", text, progressPercent = 100)
                    }
                }
                override fun onFlushCompleted() = Unit
                override fun onError(error: HealthTracker.TrackerError) {
                    stopActiveMeasurement()
                    measureStateSetter = SensorMeasureState(false, "Температура", "Ошибка: ${error.name}")
                }
            })
            val timeout = Runnable {
                stopActiveMeasurement()
                measureStateSetter = SensorMeasureState(false, "Температура", "Таймаут температуры — прижмите часы")
            }
            measureTimeoutRunnable = timeout
            mainHandler.postDelayed(timeout, 25_000L)
        }
        }
    }

    fun measureEcg() {
        val hint = "Положите руку на стол, палец на верхнюю кнопку"
        startWithCountdown("ЭКГ", hint) {
            ensureConnected {
                val tracker = trackingService?.getHealthTracker(HealthTrackerType.ECG_ON_DEMAND) ?: return@ensureConnected
                activeTracker = tracker
                val collected = mutableListOf<Double>()
                val allSamples = mutableListOf<Double>()
                val startMs = System.currentTimeMillis()
                measureStateSetter = SensorMeasureState(true, "ЭКГ", "Запись ЭКГ (0%)", hint, 0, 0)

            tracker.setEventListener(object : HealthTracker.TrackerEventListener {
                override fun onDataReceived(list: MutableList<DataPoint>) {
                    var hasContact = false
                    for (dp in list) {
                        val leadOff = dp.getValue(ValueKey.EcgSet.LEAD_OFF)
                        val mv = dp.getValue(ValueKey.EcgSet.ECG_MV).toDouble()
                        allSamples.add(mv)
                        if (leadOff == 0) {
                            hasContact = true
                            collected.add(mv)
                        }
                    }
                    val elapsed = System.currentTimeMillis() - startMs
                    val pct = ((elapsed * 100) / 15_000L).toInt().coerceIn(0, 100)
                    measureStateSetter = SensorMeasureState(
                        true,
                        "ЭКГ",
                        if (hasContact || collected.isNotEmpty()) "Запись ЭКГ ($pct%)" else "Прижмите палец к верхней кнопке ($pct%)",
                        hint,
                        0,
                        pct
                    )

                    if (elapsed >= 15_000L) {
                        val source = if (collected.size >= 10) collected else allSamples
                        if (source.size >= 10) {
                            val processed = prepareEcgWaveform(source)
                            val arr = JSONArray()
                            processed.forEach { arr.put(it) }
                            val json = JSONObject().apply {
                                put("timestampMs", System.currentTimeMillis())
                                put("durationSec", 15)
                                put("samplesMv", arr)
                            }.toString().toByteArray(Charsets.UTF_8)
                            onEcgCompleted(json)
                            stopActiveMeasurement()
                            measureStateSetter = SensorMeasureState(false, "ЭКГ", "ЭКГ отправлена на iPhone", "", 0, 100)
                        } else {
                            stopActiveMeasurement()
                            measureStateSetter = SensorMeasureState(false, "ЭКГ", "Слабый контакт — повторите", "", 0, 0)
                        }
                    }
                }
                override fun onFlushCompleted() = Unit
                override fun onError(error: HealthTracker.TrackerError) {
                    stopActiveMeasurement()
                    measureStateSetter = SensorMeasureState(false, "ЭКГ", "Ошибка ЭКГ: ${error.name}")
                }
            })
        }
        }
    }

    /**
     * Removes initial touch artifact, subtracts moving-average baseline drift,
     * and downsamples using peak-preserving selection so QRS peaks stay sharp.
     */
    private fun prepareEcgWaveform(raw: List<Double>): List<Double> {
        val trimStart = (raw.size * 0.15).toInt().coerceAtMost(raw.size / 3)
        val trimmed = raw.subList(trimStart, raw.size)
        if (trimmed.size <= 20) return trimmed

        val window = 45
        val half = window / 2
        val detrended = DoubleArray(trimmed.size)
        for (i in trimmed.indices) {
            val lo = (i - half).coerceAtLeast(0)
            val hi = (i + half).coerceAtMost(trimmed.lastIndex)
            var sum = 0.0
            for (j in lo..hi) sum += trimmed[j]
            detrended[i] = trimmed[i] - (sum / (hi - lo + 1))
        }

        val targetPoints = 240
        if (detrended.size <= targetPoints) return detrended.toList()
        val bucketSize = detrended.size.toDouble() / targetPoints
        val result = ArrayList<Double>(targetPoints)
        for (k in 0 until targetPoints) {
            val start = (k * bucketSize).toInt()
            val end = (((k + 1) * bucketSize).toInt()).coerceAtMost(detrended.size)
            var best = detrended[start]
            for (idx in start until end) {
                if (kotlin.math.abs(detrended[idx]) > kotlin.math.abs(best)) {
                    best = detrended[idx]
                }
            }
            result.add(best)
        }
        return result
    }

    fun measureBia() {
        val hint = "2 пальца на обе кнопки, локти в стороны"
        startWithCountdown("Состав тела", hint) {
            ensureConnected {
                val profile = buildUserProfile()
                val tracker = trackingService?.getHealthTracker(HealthTrackerType.BIA_ON_DEMAND, profile) ?: return@ensureConnected
                activeTracker = tracker
                measureStateSetter = SensorMeasureState(true, "Состав тела", "Замер BIA (0%)", hint, 0, 0)

            tracker.setEventListener(object : HealthTracker.TrackerEventListener {
                override fun onDataReceived(list: MutableList<DataPoint>) {
                    val dp = list.lastOrNull() ?: return
                    val rawProgress = dp.getValue(ValueKey.BiaSet.PROGRESS).toDouble()
                    val pct = (if (rawProgress <= 1.0) (rawProgress * 100.0).toInt() else rawProgress.toInt()).coerceIn(0, 100)
                    val status = dp.getValue(ValueKey.BiaSet.STATUS)
                    val bodyFat = dp.getValue(ValueKey.BiaSet.BODY_FAT_RATIO).toDouble()

                    val hintText = if (pct == 0) "Приложите 2 пальца (код $status)" else "Замер BIA ($pct%)"
                    measureStateSetter = SensorMeasureState(true, "Состав тела", hintText, hint, 0, pct)

                    if (bodyFat > 0.0 || (status == 0 && pct >= 100)) {
                        val json = JSONObject().apply {
                            put("timestampMs", System.currentTimeMillis())
                            put("bodyFatRatio", bodyFat)
                            put("bodyFatMass", dp.getValue(ValueKey.BiaSet.BODY_FAT_MASS).toDouble())
                            put("skeletalMuscleMass", dp.getValue(ValueKey.BiaSet.SKELETAL_MUSCLE_MASS).toDouble())
                            put("skeletalMuscleRatio", dp.getValue(ValueKey.BiaSet.SKELETAL_MUSCLE_RATIO).toDouble())
                            put("totalBodyWater", dp.getValue(ValueKey.BiaSet.TOTAL_BODY_WATER).toDouble())
                            put("fatFreeMass", dp.getValue(ValueKey.BiaSet.FAT_FREE_MASS).toDouble())
                            put("basalMetabolicRate", dp.getValue(ValueKey.BiaSet.BASAL_METABOLIC_RATE).toDouble())
                            put("impedanceMagnitude", dp.getValue(ValueKey.BiaSet.BODY_IMPEDANCE_MAGNITUDE).toDouble())
                        }.toString().toByteArray(Charsets.UTF_8)
                        onBiaCompleted(json)
                        stopActiveMeasurement()
                        measureStateSetter = SensorMeasureState(false, "Состав тела", "BIA отправлен на iPhone", progressPercent = 100)
                    }
                }
                override fun onFlushCompleted() = Unit
                override fun onError(error: HealthTracker.TrackerError) {
                    stopActiveMeasurement()
                    measureStateSetter = SensorMeasureState(false, "Состав тела", "Ошибка BIA: ${error.name}")
                }
            })
        }
        }
    }

    fun measureHrv() {
        val hint = "Сидите спокойно и дышите ровно"
        startWithCountdown("HRV", hint) {
            ensureConnected {
                val tracker = trackingService?.getHealthTracker(HealthTrackerType.HEART_RATE_CONTINUOUS) ?: return@ensureConnected
                activeTracker = tracker
                val ibis = mutableListOf<Int>()
                var latestHr = 0
                val startMs = System.currentTimeMillis()
                measureStateSetter = SensorMeasureState(true, "HRV", "Измерение HRV (20с)...", hint, 0, 0)

            tracker.setEventListener(object : HealthTracker.TrackerEventListener {
                override fun onDataReceived(list: MutableList<DataPoint>) {
                    for (dp in list) {
                        val hr = dp.getValue(ValueKey.HeartRateSet.HEART_RATE)
                        if (hr > 0) {
                            latestHr = hr
                            BridgeRepository.setLatestHeartRate(hr)
                        }
                        val ibiList = dp.getValue(ValueKey.HeartRateSet.IBI_LIST)
                        if (ibiList != null) {
                            ibis.addAll(ibiList.filter { it in 300..2000 })
                        }
                    }
                    val elapsed = System.currentTimeMillis() - startMs
                    val pct = ((elapsed * 100) / 20_000L).toInt().coerceIn(0, 100)
                    measureStateSetter = SensorMeasureState(true, "HRV", "HRV ($pct%)", hint, 0, pct)

                    if (elapsed >= 20_000L) {
                        if (ibis.size >= 4) {
                            var sumSq = 0.0
                            for (i in 1 until ibis.size) {
                                val diff = (ibis[i] - ibis[i - 1]).toDouble()
                                sumSq += diff * diff
                            }
                            val rmssd = sqrt(sumSq / (ibis.size - 1))
                            val ts = System.currentTimeMillis()
                            queueStore.enqueue(HealthSampleEntity("gw7_hrv_$ts", "hrv", rmssd, ts, ts))
                            if (latestHr > 0) {
                                queueStore.enqueue(HealthSampleEntity("gw7_hrv_hr_$ts", "heart_rate", latestHr.toDouble(), ts, ts))
                            }
                            onSamplesQueued()
                            stopActiveMeasurement()
                            measureStateSetter = SensorMeasureState(false, "HRV", "HRV: ${rmssd.toInt()} мс", progressPercent = 100)
                        } else {
                            stopActiveMeasurement()
                            measureStateSetter = SensorMeasureState(false, "HRV", "Мало данных — держите руку ровно", progressPercent = 0)
                        }
                    }
                }
                override fun onFlushCompleted() = Unit
                override fun onError(error: HealthTracker.TrackerError) {
                    stopActiveMeasurement()
                    measureStateSetter = SensorMeasureState(false, "HRV", "Ошибка HRV: ${error.name}")
                }
            })
        }
        }
    }

    fun measurePpgAndResp() {
        val hint = "Сидите спокойно и дышите ровно (20с)"
        startWithCountdown("PPG / Дыхание", hint) {
            ensureConnected {
                val supported = trackingService?.trackingCapability?.supportHealthTrackerTypes ?: emptyList()
                if (!supported.contains(HealthTrackerType.PPG_CONTINUOUS)) {
                    measureStateSetter = SensorMeasureState(false, "PPG / Дыхание", "PPG не поддерживается")
                    return@ensureConnected
                }
                val tracker = trackingService?.getHealthTracker(HealthTrackerType.PPG_CONTINUOUS, setOf(PpgType.GREEN)) ?: return@ensureConnected
                activeTracker = tracker
                val rawPpg = mutableListOf<Double>()
                val startMs = System.currentTimeMillis()
                measureStateSetter = SensorMeasureState(true, "PPG / Дыхание", "Запись PPG (0%)", hint, 0, 0)

                tracker.setEventListener(object : HealthTracker.TrackerEventListener {
                    override fun onDataReceived(list: MutableList<DataPoint>) {
                        for (dp in list) {
                            val green = dp.getValue(ValueKey.PpgSet.PPG_GREEN)
                            if (green != 0) rawPpg.add(green.toDouble())
                        }
                        val elapsed = System.currentTimeMillis() - startMs
                        val pct = ((elapsed * 100) / 20_000L).toInt().coerceIn(0, 100)
                        measureStateSetter = SensorMeasureState(true, "PPG / Дыхание", "Запись PPG ($pct%)", hint, 0, pct)

                        if (elapsed >= 20_000L) {
                            if (rawPpg.size >= 40) {
                                val respRate = estimateRespiratoryRate(rawPpg, 20.0)
                                val wave = preparePpgWaveform(rawPpg)
                                val arr = JSONArray()
                                wave.forEach { arr.put(it) }
                                val json = JSONObject().apply {
                                    put("timestampMs", System.currentTimeMillis())
                                    put("respiratoryRateBpm", respRate)
                                    put("samples", arr)
                                }.toString().toByteArray(Charsets.UTF_8)
                                onPpgRespCompleted(json)
                                stopActiveMeasurement()
                                measureStateSetter = SensorMeasureState(false, "PPG / Дыхание", "Дыхание: $respRate вд/мин", progressPercent = 100)
                            } else {
                                stopActiveMeasurement()
                                measureStateSetter = SensorMeasureState(false, "PPG / Дыхание", "Мало данных — повторите")
                            }
                        }
                    }
                    override fun onFlushCompleted() = Unit
                    override fun onError(error: HealthTracker.TrackerError) {
                        stopActiveMeasurement()
                        measureStateSetter = SensorMeasureState(false, "PPG / Дыхание", "Ошибка PPG: ${error.name}")
                    }
                })
            }
        }
    }

    private fun estimateRespiratoryRate(raw: List<Double>, durationSec: Double): Int {
        val bins = 40 // ~0.5s per bin
        if (raw.size < bins) return 15
        val binSize = raw.size / bins
        val env = DoubleArray(bins)
        for (b in 0 until bins) {
            val start = b * binSize
            val end = ((b + 1) * binSize).coerceAtMost(raw.size)
            var minV = Double.MAX_VALUE
            var maxV = -Double.MAX_VALUE
            for (i in start until end) {
                if (raw[i] < minV) minV = raw[i]
                if (raw[i] > maxV) maxV = raw[i]
            }
            env[b] = maxV - minV
        }
        val smooth = DoubleArray(bins)
        for (i in 0 until bins) {
            val lo = (i - 1).coerceAtLeast(0)
            val hi = (i + 1).coerceAtMost(bins - 1)
            var sum = 0.0
            for (j in lo..hi) sum += env[j]
            smooth[i] = sum / (hi - lo + 1)
        }
        var peaks = 0
        var lastPeak = -10
        for (i in 1 until bins - 1) {
            if (smooth[i] > smooth[i - 1] && smooth[i] >= smooth[i + 1] && (i - lastPeak) >= 4) {
                peaks++
                lastPeak = i
            }
        }
        return ((peaks * 60.0) / durationSec).toInt().coerceIn(8, 30)
    }

    private fun preparePpgWaveform(raw: List<Double>): List<Double> {
        val trimStart = (raw.size * 0.1).toInt().coerceAtMost(raw.size / 4)
        val trimmed = raw.subList(trimStart, raw.size)
        if (trimmed.size <= 20) return trimmed
        val window = 25
        val half = window / 2
        val detrended = DoubleArray(trimmed.size)
        for (i in trimmed.indices) {
            val lo = (i - half).coerceAtLeast(0)
            val hi = (i + half).coerceAtMost(trimmed.lastIndex)
            var sum = 0.0
            for (j in lo..hi) sum += trimmed[j]
            detrended[i] = trimmed[i] - (sum / (hi - lo + 1))
        }
        val target = 120
        if (detrended.size <= target) return detrended.toList()
        val step = detrended.size.toDouble() / target
        return List(target) { k -> detrended[(k * step).toInt().coerceAtMost(detrended.lastIndex)] }
    }

    fun measureSweatLoss() {
        val hint = "Идёт оценка потери пота (нажмите Стоп)"
        ensureConnected {
            val supported = trackingService?.trackingCapability?.supportHealthTrackerTypes ?: emptyList()
            if (!supported.contains(HealthTrackerType.SWEAT_LOSS)) {
                measureStateSetter = SensorMeasureState(false, "Пот", "Пот (Sweat Loss) не поддерживается")
                return@ensureConnected
            }
            stopActiveMeasurement()
            latestSweatMl = 0f
            val tracker = trackingService?.getHealthTracker(
                HealthTrackerType.SWEAT_LOSS,
                buildUserProfile(),
                ExerciseType.RUNNING
            ) ?: return@ensureConnected
            activeTracker = tracker
            measureStateSetter = SensorMeasureState(true, "Пот", "Пот: 0 мл (нажмите Стоп)", hint, 0, 50)

            var badStatusCount = 0
            tracker.setEventListener(object : HealthTracker.TrackerEventListener {
                override fun onDataReceived(list: MutableList<DataPoint>) {
                    val dp = list.lastOrNull() ?: return
                    val status = dp.getValue(ValueKey.SweatLossSet.STATUS)
                    if (status < 0) {
                        badStatusCount++
                        if (badStatusCount >= 10) {
                            mainHandler.post { stopActiveMeasurement() }
                            return
                        }
                    } else {
                        badStatusCount = 0
                    }
                    val ml = dp.getValue(ValueKey.SweatLossSet.SWEAT_LOSS)
                    if (ml >= 0f) {
                        latestSweatMl = ml
                        measureStateSetter = SensorMeasureState(true, "Пот", "Пот: ${ml.toInt()} мл (нажмите Стоп)", hint, 0, 50)
                    }
                }
                override fun onFlushCompleted() = Unit
                override fun onError(error: HealthTracker.TrackerError) {
                    stopActiveMeasurement()
                    measureStateSetter = SensorMeasureState(false, "Пот", "Ошибка Sweat: ${error.name}")
                }
            })
        }
    }

    fun measureEda() {
        val hint = "Не двигайтесь 15 секунд"
        ensureConnected {
            val supported = trackingService?.trackingCapability?.supportHealthTrackerTypes ?: emptyList()
            if (!supported.contains(HealthTrackerType.EDA_CONTINUOUS)) {
                measureStateSetter = SensorMeasureState(false, "EDA", "EDA не поддерживается на этих часах")
                return@ensureConnected
            }
            startWithCountdown("EDA", hint) {
                val tracker = trackingService?.getHealthTracker(HealthTrackerType.EDA_CONTINUOUS) ?: return@startWithCountdown
                activeTracker = tracker
                val values = mutableListOf<Double>()
                val startMs = System.currentTimeMillis()
                measureStateSetter = SensorMeasureState(true, "EDA", "Замер EDA (0%)", hint, 0, 0)

                tracker.setEventListener(object : HealthTracker.TrackerEventListener {
                    override fun onDataReceived(list: MutableList<DataPoint>) {
                        for (dp in list) {
                            val v = dp.getValue(ValueKey.EdaSet.SKIN_CONDUCTANCE)
                            if (v > 0f) values.add(v.toDouble())
                        }
                        val elapsed = System.currentTimeMillis() - startMs
                        val pct = ((elapsed * 100) / 15_000L).toInt().coerceIn(0, 100)
                        measureStateSetter = SensorMeasureState(true, "EDA", "Замер EDA ($pct%)", hint, 0, pct)
                        if (elapsed >= 15_000L) {
                            if (values.isNotEmpty()) {
                                val avg = values.average()
                                val ts = System.currentTimeMillis()
                                queueStore.enqueue(HealthSampleEntity("gw7_eda_$ts", "eda", avg, ts, ts))
                                onSamplesQueued()
                                stopActiveMeasurement()
                                measureStateSetter = SensorMeasureState(false, "EDA", String.format("EDA: %.2f µS", avg), progressPercent = 100)
                            } else {
                                stopActiveMeasurement()
                                measureStateSetter = SensorMeasureState(false, "EDA", "Нет данных EDA")
                            }
                        }
                    }
                    override fun onFlushCompleted() = Unit
                    override fun onError(error: HealthTracker.TrackerError) {
                        stopActiveMeasurement()
                        measureStateSetter = SensorMeasureState(false, "EDA", "Ошибка EDA: ${error.name}")
                    }
                })
            }
        }
    }

    fun toggleSleepTracking() {
        if (_isSleepTracking.value) stopSleepTracking(manual = true) else startSleepTracking(auto = false)
    }

    fun startSleepTracking(auto: Boolean = false, customStartMs: Long = System.currentTimeMillis()) {
        ensureConnected {
            if (_isSleepTracking.value) return@ensureConnected
            sleepStartMs = customStartMs
            isAutoSleepSession = auto
            sleepBurstCount = 0
            sleepOffWristStreak = 0
            BridgeRepository.resetSleepStepCounter()
            _isSleepTracking.value = true
            onSleepStateChanged?.invoke(true, 0)

            // Duty-cycled sleep sampling: 25s burst every 15 min saves ~97% optical LED power
            scheduleNextSleepBurst(delayMs = 60_000L)
            measureStateSetter = SensorMeasureState(
                false,
                "Сон",
                if (auto) "Авто-сон включён" else "Ночной трекер сна включён"
            )
            scheduleNextNightSpO2()
        }
    }

    private fun scheduleNextSleepBurst(delayMs: Long = 900_000L) {
        sleepDutyCycleRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            if (_isSleepTracking.value) {
                runSleepDutyBurst()
                scheduleNextSleepBurst(900_000L)
            }
        }
        sleepDutyCycleRunnable = r
        mainHandler.postDelayed(r, delayMs)
    }

    private fun runSleepDutyBurst() {
        if (!_isSleepTracking.value || _measureState.value.isMeasuring || !isOnWristProvider()) return
        val supported = trackingService?.trackingCapability?.supportHealthTrackerTypes ?: emptyList()
        sleepBurstCount++

        if (supported.contains(HealthTrackerType.HEART_RATE_CONTINUOUS)) {
            val hrTracker = trackingService?.getHealthTracker(HealthTrackerType.HEART_RATE_CONTINUOUS)
            if (hrTracker != null) {
                val burstIbis = mutableListOf<Int>()
                var burstHr = 0
                var gotOnWrist = false
                val endBurst = Runnable {
                    runCatching { hrTracker.unsetEventListener() }
                    sleepTrackers.remove(hrTracker)
                    val now = System.currentTimeMillis()
                    if (gotOnWrist) {
                        sleepOffWristStreak = 0
                        BridgeRepository.recordOnWrist(now)
                        if (burstHr > 0) {
                            BridgeRepository.setLatestHeartRate(burstHr)
                            queueStore.enqueue(HealthSampleEntity("gw7_sleep_hr_$now", "heart_rate", burstHr.toDouble(), now, now))
                        }
                        if (sleepBurstCount % 4 == 0 && burstIbis.size >= 6) {
                            var sumSq = 0.0
                            for (i in 1 until burstIbis.size) {
                                val diff = (burstIbis[i] - burstIbis[i - 1]).toDouble()
                                sumSq += diff * diff
                            }
                            val rmssd = sqrt(sumSq / (burstIbis.size - 1))
                            queueStore.enqueue(HealthSampleEntity("gw7_sleep_hrv_$now", "hrv", rmssd, now, now))
                        }
                        onSamplesQueued()
                    } else if (isAutoSleepSession) {
                        sleepOffWristStreak++
                        if (sleepOffWristStreak >= 2) {
                            stopSleepTracking(manual = false)
                        }
                    }
                }
                sleepTrackers.add(hrTracker)
                activeBurstEndRunnable?.let { mainHandler.removeCallbacks(it) }
                activeBurstEndRunnable = endBurst
                mainHandler.postDelayed(endBurst, 25_000L)
                hrTracker.setEventListener(object : HealthTracker.TrackerEventListener {
                    override fun onDataReceived(list: MutableList<DataPoint>) {
                        val copy = list.toList()
                        mainHandler.post {
                            for (dp in copy) {
                                val hr = dp.getValue(ValueKey.HeartRateSet.HEART_RATE)
                                val st = dp.getValue(ValueKey.HeartRateSet.HEART_RATE_STATUS)
                                if (st == 1 && hr > 0) {
                                    gotOnWrist = true
                                    burstHr = hr
                                }
                                dp.getValue(ValueKey.HeartRateSet.IBI_LIST)?.let { ibis ->
                                    burstIbis.addAll(ibis.filter { it in 300..2000 })
                                }
                            }
                        }
                    }
                    override fun onFlushCompleted() = Unit
                    override fun onError(error: HealthTracker.TrackerError) {
                        mainHandler.post {
                            mainHandler.removeCallbacks(endBurst)
                            if (activeBurstEndRunnable === endBurst) activeBurstEndRunnable = null
                            runCatching { hrTracker.unsetEventListener() }
                            sleepTrackers.remove(hrTracker)
                        }
                    }
                })
            }
        }

        // Sample skin temperature every 30 min (every 2nd burst)
        if (sleepBurstCount % 2 == 0 && supported.contains(HealthTrackerType.SKIN_TEMPERATURE_ON_DEMAND)) {
            val tempTracker = trackingService?.getHealthTracker(HealthTrackerType.SKIN_TEMPERATURE_ON_DEMAND) ?: return
            val tempTimeout = Runnable {
                runCatching { tempTracker.unsetEventListener() }
                sleepTrackers.remove(tempTracker)
            }
            sleepTrackers.add(tempTracker)
            activeTempTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            activeTempTimeoutRunnable = tempTimeout
            mainHandler.postDelayed(tempTimeout, 15_000L)
            tempTracker.setEventListener(object : HealthTracker.TrackerEventListener {
                override fun onDataReceived(list: MutableList<DataPoint>) {
                    val temp = list.lastOrNull()?.getValue(ValueKey.SkinTemperatureSet.OBJECT_TEMPERATURE) ?: 0f
                    if (temp > 20f) {
                        mainHandler.post {
                            mainHandler.removeCallbacks(tempTimeout)
                            if (activeTempTimeoutRunnable === tempTimeout) activeTempTimeoutRunnable = null
                            runCatching { tempTracker.unsetEventListener() }
                            sleepTrackers.remove(tempTracker)
                            val now = System.currentTimeMillis()
                            queueStore.enqueue(HealthSampleEntity("gw7_sleep_temp_$now", "skin_temp", temp.toDouble(), now, now))
                            onSamplesQueued()
                        }
                    }
                }
                override fun onFlushCompleted() = Unit
                override fun onError(error: HealthTracker.TrackerError) {
                    mainHandler.post {
                        mainHandler.removeCallbacks(tempTimeout)
                        if (activeTempTimeoutRunnable === tempTimeout) activeTempTimeoutRunnable = null
                        runCatching { tempTracker.unsetEventListener() }
                        sleepTrackers.remove(tempTracker)
                    }
                }
            })
        }
    }

    private fun scheduleNextNightSpO2() {
        sleepSpO2Runnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            if (_isSleepTracking.value) {
                runSilentNightSpO2()
                scheduleNextNightSpO2()
            }
        }
        sleepSpO2Runnable = r
        mainHandler.postDelayed(r, 5_400_000L)
    }

    private fun runSilentNightSpO2() {
        if (ecoModeEnabled || !_isSleepTracking.value || _measureState.value.isMeasuring || !isOnWristProvider()) return
        val supported = trackingService?.trackingCapability?.supportHealthTrackerTypes ?: emptyList()
        if (!supported.contains(HealthTrackerType.SPO2_ON_DEMAND)) return
        val tracker = trackingService?.getHealthTracker(HealthTrackerType.SPO2_ON_DEMAND) ?: return
        silentSpO2Tracker = tracker
        val timeout = Runnable {
            runCatching { tracker.unsetEventListener() }
            if (silentSpO2Tracker === tracker) silentSpO2Tracker = null
        }
        mainHandler.postDelayed(timeout, 30_000L)
        tracker.setEventListener(object : HealthTracker.TrackerEventListener {
            override fun onDataReceived(list: MutableList<DataPoint>) {
                val dp = list.lastOrNull() ?: return
                val status = dp.getValue(ValueKey.SpO2Set.STATUS)
                val spo2 = dp.getValue(ValueKey.SpO2Set.SPO2)
                if (status == 2 && spo2 > 0) {
                    mainHandler.removeCallbacks(timeout)
                    runCatching { tracker.unsetEventListener() }
                    if (silentSpO2Tracker === tracker) silentSpO2Tracker = null
                    val ts = System.currentTimeMillis()
                    BridgeRepository.setLatestSpO2(spo2)
                    queueStore.enqueue(HealthSampleEntity("gw7_sleep_spo2_$ts", "spo2", spo2.toDouble(), ts, ts))
                    onSamplesQueued()
                }
            }
            override fun onFlushCompleted() = Unit
            override fun onError(error: HealthTracker.TrackerError) {
                mainHandler.removeCallbacks(timeout)
                runCatching { tracker.unsetEventListener() }
                if (silentSpO2Tracker === tracker) silentSpO2Tracker = null
            }
        })
    }

    fun stopSleepTracking(manual: Boolean = true) {
        if (manual && isAutoSleepSession) {
            autoSleepDismissedTonight = true
        }
        isAutoSleepSession = false
        sleepSpO2Runnable?.let { mainHandler.removeCallbacks(it) }
        sleepSpO2Runnable = null
        sleepDutyCycleRunnable?.let { mainHandler.removeCallbacks(it) }
        sleepDutyCycleRunnable = null
        activeBurstEndRunnable?.let { mainHandler.removeCallbacks(it) }
        activeBurstEndRunnable = null
        activeTempTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        activeTempTimeoutRunnable = null
        activeBurstEndRunnable?.let { mainHandler.removeCallbacks(it) }
        activeBurstEndRunnable = null
        activeTempTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        activeTempTimeoutRunnable = null
        cancelHrRecoveryCheck()
        sleepDutyCycleRunnable?.let { mainHandler.removeCallbacks(it) }
        sleepDutyCycleRunnable = null
        runCatching { silentSpO2Tracker?.unsetEventListener() }
        silentSpO2Tracker = null
        sleepTrackers.forEach { runCatching { it.unsetEventListener() } }
        sleepTrackers.clear()
        val endMs = System.currentTimeMillis()
        var savedMins = 0
        if (sleepStartMs > 0L && endMs > sleepStartMs) {
            val mins = ((endMs - sleepStartMs) / 60_000L).coerceAtLeast(1L)
            if (manual || mins >= 10L) {
                savedMins = mins.toInt()
                queueStore.enqueue(
                    HealthSampleEntity("gw7_sleep_$sleepStartMs", "sleep", mins.toDouble(), sleepStartMs, endMs)
                )
                onSamplesQueued()
                measureStateSetter = SensorMeasureState(false, "Сон", "Сон сохранён: $mins мин")
            }
        }
        sleepStartMs = 0L
        _isSleepTracking.value = false
        emitStatusToPhone()
        onSleepStateChanged?.invoke(false, savedMins)
    }

    fun probeOnWristAndRest(onResult: (onWrist: Boolean, hrBpm: Int) -> Unit) {
        if (!isOnWristProvider()) {
            mainHandler.post { onResult(false, 0) }
            return
        }
        ensureConnected {
            if (_measureState.value.isMeasuring || _isSleepTracking.value) {
                onResult(false, 0)
                return@ensureConnected
            }
            val supported = trackingService?.trackingCapability?.supportHealthTrackerTypes ?: emptyList()
            if (!supported.contains(HealthTrackerType.HEART_RATE_CONTINUOUS)) {
                onResult(false, 0)
                return@ensureConnected
            }
            val tracker = trackingService?.getHealthTracker(HealthTrackerType.HEART_RATE_CONTINUOUS) ?: run {
                onResult(false, 0)
                return@ensureConnected
            }
            val finished = java.util.concurrent.atomic.AtomicBoolean(false)
            val deliverResult: (Boolean, Int) -> Unit = { onWrist, hr ->
                mainHandler.post { onResult(onWrist, hr) }
            }
            val timeoutRunnable = Runnable {
                if (finished.compareAndSet(false, true)) {
                    runCatching { tracker.unsetEventListener() }
                    deliverResult(false, 0)
                }
            }
            mainHandler.postDelayed(timeoutRunnable, 6_000L)
            tracker.setEventListener(object : HealthTracker.TrackerEventListener {
                override fun onDataReceived(list: MutableList<DataPoint>) {
                    if (finished.get()) return
                    val dp = list.lastOrNull() ?: return
                    val status = dp.getValue(ValueKey.HeartRateSet.HEART_RATE_STATUS)
                    val hr = dp.getValue(ValueKey.HeartRateSet.HEART_RATE)
                    if (status == 1 && hr > 0 && finished.compareAndSet(false, true)) {
                        mainHandler.removeCallbacks(timeoutRunnable)
                        runCatching { tracker.unsetEventListener() }
                        deliverResult(true, hr)
                    }
                }
                override fun onFlushCompleted() = Unit
                override fun onError(error: HealthTracker.TrackerError) {
                    if (finished.compareAndSet(false, true)) {
                        mainHandler.removeCallbacks(timeoutRunnable)
                        runCatching { tracker.unsetEventListener() }
                        deliverResult(false, 0)
                    }
                }
            })
        }
    }

    fun startWorkoutSweatLoss(workoutType: String) {
        ensureConnected {
            val supported = trackingService?.trackingCapability?.supportHealthTrackerTypes ?: emptyList()
            if (!supported.contains(HealthTrackerType.SWEAT_LOSS)) return@ensureConnected
            runCatching { workoutSweatTracker?.unsetEventListener() }
            workoutSweatMl = 0f
            workoutSweatType = workoutType
            val exType = if (workoutType == "walking") ExerciseType.WALKING else ExerciseType.RUNNING
            val tracker = trackingService?.getHealthTracker(
                HealthTrackerType.SWEAT_LOSS,
                buildUserProfile(),
                exType
            ) ?: return@ensureConnected
            workoutSweatTracker = tracker
            tracker.setEventListener(object : HealthTracker.TrackerEventListener {
                override fun onDataReceived(list: MutableList<DataPoint>) {
                    val ml = list.lastOrNull()?.getValue(ValueKey.SweatLossSet.SWEAT_LOSS) ?: return
                    if (ml >= 0f) workoutSweatMl = ml
                }
                override fun onFlushCompleted() = Unit
                override fun onError(error: HealthTracker.TrackerError) = Unit
            })
        }
    }

    fun stopWorkoutSweatLoss() {
        runCatching { workoutSweatTracker?.unsetEventListener() }
        workoutSweatTracker = null
        lastCompletedWorkoutSweatMl = workoutSweatMl.toDouble()
        if (workoutSweatMl > 0f) {
            val json = JSONObject().apply {
                put("timestampMs", System.currentTimeMillis())
                put("sweatLossMl", workoutSweatMl.toDouble())
                put("exerciseType", workoutSweatType)
            }.toString().toByteArray(Charsets.UTF_8)
            onSweatLossCompleted(json)
            workoutSweatMl = 0f
        }
    }

    fun cancelHrRecoveryCheck() {
        hrRecoveryRunnable?.let { mainHandler.removeCallbacks(it) }
        hrRecoveryRunnable = null
    }

    fun scheduleHrRecoveryCheck() {
        cancelHrRecoveryCheck()
        val endHr = BridgeRepository.latestHeartRate.value
        if (endHr <= 0) return
        val r = Runnable {
            hrRecoveryRunnable = null
            if (_measureState.value.isMeasuring) return@Runnable
            probeOnWristAndRest { onWrist, afterHr ->
                if (onWrist && afterHr > 0 && endHr > afterHr) {
                    val drop = endHr - afterHr
                    val ts = System.currentTimeMillis()
                    queueStore.enqueue(HealthSampleEntity("gw7_hrr_$ts", "hr_recovery", drop.toDouble(), ts, ts))
                    onSamplesQueued()
                }
            }
        }
        hrRecoveryRunnable = r
        mainHandler.postDelayed(r, 60_000L)
    }
}
