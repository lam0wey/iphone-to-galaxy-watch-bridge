package com.bridge.personal.wear.health

import android.content.Context
import android.util.Log
import com.bridge.personal.wear.ble.BridgeRepository
import com.samsung.android.service.health.tracking.ConnectionListener
import com.samsung.android.service.health.tracking.HealthTracker
import com.samsung.android.service.health.tracking.HealthTrackerException
import com.samsung.android.service.health.tracking.HealthTrackingService
import com.samsung.android.service.health.tracking.data.DataPoint
import com.samsung.android.service.health.tracking.data.HealthTrackerType
import com.samsung.android.service.health.tracking.data.TrackerUserProfile
import com.samsung.android.service.health.tracking.data.ValueKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.sqrt

data class SensorMeasureState(
    val isMeasuring: Boolean = false,
    val activeSensor: String = "",
    val statusText: String = "",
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
    private val onBiaCompleted: (ByteArray) -> Unit
) {
    companion object {
        private const val TAG = "SamsungSensorMgr"
    }

    private val _measureState = MutableStateFlow(SensorMeasureState())
    val measureState: StateFlow<SensorMeasureState> = _measureState.asStateFlow()

    private var trackingService: HealthTrackingService? = null
    private var activeTracker: HealthTracker? = null
    private var isServiceConnected = false
    private var pendingAction: (() -> Unit)? = null

    private val connectionListener = object : ConnectionListener {
        override fun onConnectionSuccess() {
            isServiceConnected = true
            Log.i(TAG, "Samsung HealthTrackingService connected")
            pendingAction?.invoke()
            pendingAction = null
        }

        override fun onConnectionEnded() {
            isServiceConnected = false
        }

        override fun onConnectionFailed(e: HealthTrackerException) {
            isServiceConnected = false
            _measureState.value = SensorMeasureState(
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
        pendingAction = action
        if (trackingService == null) {
            trackingService = HealthTrackingService(connectionListener, context)
        }
        trackingService?.connectService()
    }

    fun stopActiveMeasurement() {
        runCatching { activeTracker?.unsetEventListener() }
        activeTracker = null
        _measureState.value = SensorMeasureState()
    }

    fun disconnect() {
        stopActiveMeasurement()
        runCatching { trackingService?.disconnectService() }
        trackingService = null
        isServiceConnected = false
    }

    fun measureSpO2() {
        ensureConnected {
            stopActiveMeasurement()
            val tracker = trackingService?.getHealthTracker(HealthTrackerType.SPO2_ON_DEMAND) ?: return@ensureConnected
            activeTracker = tracker
            _measureState.value = SensorMeasureState(true, "SpO2", "Не двигайте рукой...", 15)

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
                        _measureState.value = SensorMeasureState(false, "SpO2", "SpO2: $spo2%", 100)
                    }
                }
                override fun onFlushCompleted() = Unit
                override fun onError(error: HealthTracker.TrackerError) {
                    stopActiveMeasurement()
                    _measureState.value = SensorMeasureState(false, "SpO2", "Ошибка SpO2: ${error.name}")
                }
            })
        }
    }

    fun measureSkinTemp() {
        ensureConnected {
            stopActiveMeasurement()
            val tracker = trackingService?.getHealthTracker(HealthTrackerType.SKIN_TEMPERATURE_ON_DEMAND) ?: return@ensureConnected
            activeTracker = tracker
            _measureState.value = SensorMeasureState(true, "Температура", "Замер температуры...", 30)

            tracker.setEventListener(object : HealthTracker.TrackerEventListener {
                override fun onDataReceived(list: MutableList<DataPoint>) {
                    val dp = list.lastOrNull() ?: return
                    val temp = dp.getValue(ValueKey.SkinTemperatureSet.OBJECT_TEMPERATURE)
                    if (temp > 20f) {
                        val ts = System.currentTimeMillis()
                        queueStore.enqueue(HealthSampleEntity("gw7_skin_temp_$ts", "skin_temp", temp.toDouble(), ts, ts))
                        onSamplesQueued()
                        stopActiveMeasurement()
                        _measureState.value = SensorMeasureState(false, "Температура", String.format("%.1f°C", temp), 100)
                    }
                }
                override fun onFlushCompleted() = Unit
                override fun onError(error: HealthTracker.TrackerError) {
                    stopActiveMeasurement()
                    _measureState.value = SensorMeasureState(false, "Температура", "Ошибка: ${error.name}")
                }
            })
        }
    }

    fun measureEcg() {
        ensureConnected {
            stopActiveMeasurement()
            val tracker = trackingService?.getHealthTracker(HealthTrackerType.ECG_ON_DEMAND) ?: return@ensureConnected
            activeTracker = tracker
            val collected = mutableListOf<Double>()
            val allSamples = mutableListOf<Double>()
            val startMs = System.currentTimeMillis()
            _measureState.value = SensorMeasureState(true, "ЭКГ", "Приложите палец к верхней кнопке", 0)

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
                    _measureState.value = SensorMeasureState(
                        true,
                        "ЭКГ",
                        if (hasContact || collected.isNotEmpty()) "Запись ЭКГ ($pct%)" else "Прижмите палец к верхней кнопке ($pct%)",
                        pct
                    )

                    if (elapsed >= 15_000L) {
                        val source = if (collected.size >= 10) collected else allSamples
                        if (source.size >= 10) {
                            val step = maxOf(source.size / 220, 1)
                            val downsampled = source.filterIndexed { idx, _ -> idx % step == 0 }.take(240)
                            val arr = JSONArray()
                            downsampled.forEach { arr.put(it) }
                            val json = JSONObject().apply {
                                put("timestampMs", System.currentTimeMillis())
                                put("durationSec", 15)
                                put("samplesMv", arr)
                            }.toString().toByteArray(Charsets.UTF_8)
                            onEcgCompleted(json)
                            stopActiveMeasurement()
                            _measureState.value = SensorMeasureState(false, "ЭКГ", "ЭКГ отправлена на iPhone", 100)
                        } else {
                            stopActiveMeasurement()
                            _measureState.value = SensorMeasureState(false, "ЭКГ", "Слабый контакт — повторите", 0)
                        }
                    }
                }
                override fun onFlushCompleted() = Unit
                override fun onError(error: HealthTracker.TrackerError) {
                    stopActiveMeasurement()
                    _measureState.value = SensorMeasureState(false, "ЭКГ", "Ошибка ЭКГ: ${error.name}")
                }
            })
        }
    }

    fun measureBia(heightCm: Float = 175f, weightKg: Float = 75f, age: Int = 25, gender: Int = 0) {
        ensureConnected {
            stopActiveMeasurement()
            val profile = TrackerUserProfile.Builder()
                .setHeight(heightCm)
                .setWeight(weightKg)
                .setAge(age)
                .setGender(gender)
                .build()
            val tracker = trackingService?.getHealthTracker(HealthTrackerType.BIA_ON_DEMAND, profile) ?: return@ensureConnected
            activeTracker = tracker
            _measureState.value = SensorMeasureState(true, "Состав тела", "2 пальца на обе кнопки", 0)

            tracker.setEventListener(object : HealthTracker.TrackerEventListener {
                override fun onDataReceived(list: MutableList<DataPoint>) {
                    val dp = list.lastOrNull() ?: return
                    val rawProgress = dp.getValue(ValueKey.BiaSet.PROGRESS).toDouble()
                    val pct = (if (rawProgress <= 1.0) (rawProgress * 100.0).toInt() else rawProgress.toInt()).coerceIn(0, 100)
                    val status = dp.getValue(ValueKey.BiaSet.STATUS)
                    val bodyFat = dp.getValue(ValueKey.BiaSet.BODY_FAT_RATIO).toDouble()

                    val hint = if (pct == 0) "Приложите 2 пальца (код $status)" else "Замер BIA ($pct%)"
                    _measureState.value = SensorMeasureState(true, "Состав тела", hint, pct)

                    if (bodyFat > 0.0 || (status == 0 && pct >= 100)) {
                        val json = JSONObject().apply {
                            put("timestampMs", System.currentTimeMillis())
                            put("bodyFatRatio", bodyFat)
                            put("skeletalMuscleMass", dp.getValue(ValueKey.BiaSet.SKELETAL_MUSCLE_MASS).toDouble())
                            put("totalBodyWater", dp.getValue(ValueKey.BiaSet.TOTAL_BODY_WATER).toDouble())
                            put("basalMetabolicRate", dp.getValue(ValueKey.BiaSet.BASAL_METABOLIC_RATE).toDouble())
                        }.toString().toByteArray(Charsets.UTF_8)
                        onBiaCompleted(json)
                        stopActiveMeasurement()
                        _measureState.value = SensorMeasureState(false, "Состав тела", "BIA отправлен на iPhone", 100)
                    }
                }
                override fun onFlushCompleted() = Unit
                override fun onError(error: HealthTracker.TrackerError) {
                    stopActiveMeasurement()
                    _measureState.value = SensorMeasureState(false, "Состав тела", "Ошибка BIA: ${error.name}")
                }
            })
        }
    }

    fun measureHrv() {
        ensureConnected {
            stopActiveMeasurement()
            val tracker = trackingService?.getHealthTracker(HealthTrackerType.HEART_RATE_CONTINUOUS) ?: return@ensureConnected
            activeTracker = tracker
            val ibis = mutableListOf<Int>()
            val startMs = System.currentTimeMillis()
            _measureState.value = SensorMeasureState(true, "HRV", "Измерение HRV (20с)...", 0)

            tracker.setEventListener(object : HealthTracker.TrackerEventListener {
                override fun onDataReceived(list: MutableList<DataPoint>) {
                    for (dp in list) {
                        val hr = dp.getValue(ValueKey.HeartRateSet.HEART_RATE)
                        if (hr > 0) BridgeRepository.setLatestHeartRate(hr)
                        val ibiList = dp.getValue(ValueKey.HeartRateSet.IBI_LIST)
                        if (ibiList != null) {
                            ibis.addAll(ibiList.filter { it in 300..2000 })
                        }
                    }
                    val elapsed = System.currentTimeMillis() - startMs
                    val pct = ((elapsed * 100) / 20_000L).toInt().coerceIn(0, 100)
                    _measureState.value = SensorMeasureState(true, "HRV", "HRV ($pct%)", pct)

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
                            onSamplesQueued()
                            stopActiveMeasurement()
                            _measureState.value = SensorMeasureState(false, "HRV", "HRV: ${rmssd.toInt()} мс", 100)
                        } else {
                            stopActiveMeasurement()
                            _measureState.value = SensorMeasureState(false, "HRV", "Мало данных — держите руку ровно", 0)
                        }
                    }
                }
                override fun onFlushCompleted() = Unit
                override fun onError(error: HealthTracker.TrackerError) {
                    stopActiveMeasurement()
                    _measureState.value = SensorMeasureState(false, "HRV", "Ошибка HRV: ${error.name}")
                }
            })
        }
    }
}
