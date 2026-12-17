package com.bridge.personal.wear.health

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.health.services.client.HealthServices
import androidx.health.services.client.PassiveListenerCallback
import androidx.health.services.client.ExerciseUpdateCallback
import androidx.health.services.client.data.Availability
import androidx.health.services.client.data.DataPointContainer
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.ExerciseConfig
import androidx.health.services.client.data.ExerciseLapSummary
import androidx.health.services.client.data.ExerciseType
import androidx.health.services.client.data.ExerciseUpdate
import androidx.health.services.client.data.PassiveListenerConfig
import androidx.health.services.client.data.WarmUpConfig
import androidx.health.services.client.endExercise
import androidx.health.services.client.getCapabilities
import androidx.health.services.client.prepareExercise
import androidx.health.services.client.startExercise
import com.bridge.personal.wear.ble.BridgeRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

/**
 * Collects passive activity (steps, calories, distance, background HR) and active workouts
 * via Google Health Services (Wear OS 5) and queues 1-5 min buckets for Apple Health sync.
 */
class WearHealthManager(
    context: Context,
    private val queueStore: HealthQueueStore,
    private val onNewSamplesQueued: () -> Unit,
    private val onWorkoutCompleted: (ByteArray) -> Unit
) {
    companion object {
        private const val TAG = "WearHealthManager"
    }

    private val client = HealthServices.getClient(context)
    private val passiveClient = client.passiveMonitoringClient
    private val exerciseClient = client.exerciseClient
    private val scope = CoroutineScope(Dispatchers.IO)

    private var activeWorkoutStartMs: Long = 0L
    private var activeWorkoutType: String = "running"
    private val workoutHrSamples = mutableListOf<Int>()
    private var workoutMaxHr: Int = 0
    private var isAutoPaused: Boolean = false
    private var workoutPausedTotalMs: Long = 0L
    private var workoutPauseStartMs: Long = 0L
    var workoutSweatMlProvider: () -> Double = { 0.0 }

    private val passiveCallback = object : PassiveListenerCallback {
        override fun onNewDataPointsReceived(dataPoints: DataPointContainer) {
            val bootEpochMs = System.currentTimeMillis() - SystemClock.elapsedRealtime()
            var added = false

            dataPoints.getData(DataType.STEPS).forEach { dp ->
                val steps = dp.value.toDouble()
                if (steps > 0) {
                    BridgeRepository.recordStepActivity(steps.toInt(), System.currentTimeMillis())
                    val startMs = bootEpochMs + dp.startDurationFromBoot.toMillis()
                    val endMs = bootEpochMs + dp.endDurationFromBoot.toMillis()
                    val bucketSec = (startMs / 1000L / 60L) * 60L
                    queueStore.enqueue(
                        HealthSampleEntity(
                            syncId = "gw7_steps_$bucketSec",
                            metric = "steps",
                            value = steps,
                            startMs = startMs,
                            endMs = endMs
                        )
                    )
                    added = true
                }
            }

            dataPoints.getData(DataType.CALORIES).forEach { dp ->
                if (dp.value > 0) {
                    val startMs = bootEpochMs + dp.startDurationFromBoot.toMillis()
                    val endMs = bootEpochMs + dp.endDurationFromBoot.toMillis()
                    val bucketSec = (startMs / 1000L / 60L) * 60L
                    queueStore.enqueue(
                        HealthSampleEntity(
                            syncId = "gw7_calories_$bucketSec",
                            metric = "calories",
                            value = dp.value,
                            startMs = startMs,
                            endMs = endMs
                        )
                    )
                    added = true
                }
            }

            dataPoints.getData(DataType.DISTANCE).forEach { dp ->
                if (dp.value > 0) {
                    val startMs = bootEpochMs + dp.startDurationFromBoot.toMillis()
                    val endMs = bootEpochMs + dp.endDurationFromBoot.toMillis()
                    val bucketSec = (startMs / 1000L / 60L) * 60L
                    queueStore.enqueue(
                        HealthSampleEntity(
                            syncId = "gw7_distance_$bucketSec",
                            metric = "distance",
                            value = dp.value,
                            startMs = startMs,
                            endMs = endMs
                        )
                    )
                    added = true
                }
            }

            dataPoints.getData(DataType.FLOORS).forEach { dp ->
                if (dp.value > 0) {
                    val startMs = bootEpochMs + dp.startDurationFromBoot.toMillis()
                    val endMs = bootEpochMs + dp.endDurationFromBoot.toMillis()
                    val bucketSec = (startMs / 1000L / 60L) * 60L
                    queueStore.enqueue(
                        HealthSampleEntity(
                            syncId = "gw7_floors_$bucketSec",
                            metric = "floors",
                            value = dp.value,
                            startMs = startMs,
                            endMs = endMs
                        )
                    )
                    added = true
                }
            }

            dataPoints.getData(DataType.HEART_RATE_BPM).forEach { dp ->
                val ts = bootEpochMs + dp.timeDurationFromBoot.toMillis()
                if (dp.value > 0) BridgeRepository.recordOnWrist(System.currentTimeMillis())
                BridgeRepository.setLatestHeartRate(dp.value.toInt())
                val bucketSec = (ts / 1000L / 60L) * 60L
                queueStore.enqueue(
                    HealthSampleEntity(
                        syncId = "gw7_heart_rate_$bucketSec",
                        metric = "heart_rate",
                        value = dp.value,
                        startMs = ts,
                        endMs = ts
                    )
                )
                added = true
            }

            if (added) onNewSamplesQueued()
        }
    }

    fun startPassiveMonitoring() {
        val config = PassiveListenerConfig.builder()
            .setDataTypes(
                setOf(
                    DataType.STEPS,
                    DataType.CALORIES,
                    DataType.DISTANCE,
                    DataType.FLOORS
                )
            )
            .build()
        passiveClient.setPassiveListenerCallback(config, passiveCallback)
        Log.i(TAG, "Passive health monitoring started")
    }

    fun stopPassiveMonitoring() {
        passiveClient.clearPassiveListenerCallbackAsync()
    }

    fun startWorkout(typeName: String = "running") {
        scope.launch {
            try {
                val exType = when (typeName) {
                    "walking" -> ExerciseType.WALKING
                    "cycling" -> ExerciseType.BIKING
                    "strength" -> ExerciseType.STRENGTH_TRAINING
                    else -> ExerciseType.RUNNING
                }
                val caps = exerciseClient.getCapabilities()
                val supported = caps.supportedExerciseTypes.contains(exType)
                val chosen = if (supported) exType else ExerciseType.WALKING

                val config = ExerciseConfig.builder(chosen)
                    .setDataTypes(setOf(DataType.HEART_RATE_BPM, DataType.CALORIES_TOTAL, DataType.DISTANCE_TOTAL))
                    .setIsGpsEnabled(chosen == ExerciseType.RUNNING || chosen == ExerciseType.BIKING)
                    .build()

                exerciseClient.setUpdateCallback(exerciseCallback)
                exerciseClient.prepareExercise(
                    WarmUpConfig(
                        exerciseType = chosen,
                        dataTypes = setOf(DataType.HEART_RATE_BPM)
                    )
                )
                activeWorkoutStartMs = System.currentTimeMillis()
                activeWorkoutType = typeName
                synchronized(workoutHrSamples) { workoutHrSamples.clear() }
                workoutMaxHr = 0
                isAutoPaused = false
                workoutPausedTotalMs = 0L
                workoutPauseStartMs = 0L
                exerciseClient.startExercise(config)
                BridgeRepository.setWorkoutActive(true, typeName)
            } catch (e: Exception) {
                Log.e(TAG, "Start workout failed: ${e.message}")
            }
        }
    }

    fun checkAutoPause(nowMs: Long = System.currentTimeMillis()) {
        if (!BridgeRepository.isWorkoutActive.value) return
        if (activeWorkoutType != "running" && activeWorkoutType != "walking") return
        val idleMs = nowMs - BridgeRepository.lastStepActivityMs
        if (!isAutoPaused && idleMs >= 30_000L) {
            isAutoPaused = true
            workoutPauseStartMs = nowMs
            Log.i(TAG, "Workout auto-paused")
        } else if (isAutoPaused && idleMs < 15_000L) {
            workoutPausedTotalMs += (nowMs - workoutPauseStartMs).coerceAtLeast(0L)
            isAutoPaused = false
            Log.i(TAG, "Workout auto-resumed")
        }
    }

    fun stopWorkout() {
        scope.launch {
            try {
                exerciseClient.endExercise()
            } catch (e: Exception) {
                Log.w(TAG, "End workout error: ${e.message}")
            } finally {
                BridgeRepository.setWorkoutActive(false, null)
            }
        }
    }

    private val exerciseCallback = object : ExerciseUpdateCallback {
        override fun onExerciseUpdateReceived(update: ExerciseUpdate) {
            val metrics = update.latestMetrics
            metrics.getData(DataType.HEART_RATE_BPM).lastOrNull()?.let { dp ->
                val bpm = dp.value.toInt()
                BridgeRepository.setLatestHeartRate(bpm)
                if (bpm > 0) {
                    synchronized(workoutHrSamples) { workoutHrSamples.add(bpm) }
                    if (bpm > workoutMaxHr) workoutMaxHr = bpm
                }
            }
            if (update.exerciseStateInfo.state.isEnded) {
                val endMs = System.currentTimeMillis()
                if (isAutoPaused && workoutPauseStartMs > 0L) {
                    workoutPausedTotalMs += (endMs - workoutPauseStartMs).coerceAtLeast(0L)
                    isAutoPaused = false
                }
                val activeSec = ((endMs - activeWorkoutStartMs - workoutPausedTotalMs) / 1000L).coerceAtLeast(1L)
                val calories = metrics.getData(DataType.CALORIES_TOTAL)?.total ?: 0.0
                val distance = metrics.getData(DataType.DISTANCE_TOTAL)?.total ?: 0.0
                val hrs = synchronized(workoutHrSamples) { workoutHrSamples.toList() }
                val avgHr = if (hrs.isNotEmpty()) hrs.average().toInt() else 0
                val paceSecPerKm = if (distance >= 100.0) ((activeSec * 1000.0) / distance).toInt() else 0
                val sweatMl = workoutSweatMlProvider()
                val record = JSONObject().apply {
                    put("syncId", "gw7_workout_${UUID.randomUUID()}")
                    put("type", activeWorkoutType)
                    put("startMs", activeWorkoutStartMs)
                    put("endMs", endMs)
                    put("calories", calories)
                    put("distance", distance)
                    if (avgHr > 0) put("avgHr", avgHr)
                    if (workoutMaxHr > 0) put("maxHr", workoutMaxHr)
                    put("activeDurationSec", activeSec)
                    if (paceSecPerKm > 0) put("paceSecPerKm", paceSecPerKm)
                    if (sweatMl > 0.0) put("sweatLossMl", sweatMl)
                }.toString().toByteArray(Charsets.UTF_8)
                onWorkoutCompleted(record)
                BridgeRepository.setWorkoutActive(false, null)
            }
        }

        override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) = Unit
        override fun onRegistered() = Unit
        override fun onRegistrationFailed(throwable: Throwable) = Unit
        override fun onAvailabilityChanged(dataType: DataType<*, *>, availability: Availability) = Unit
    }
}
