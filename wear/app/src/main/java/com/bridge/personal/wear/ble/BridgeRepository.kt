package com.bridge.personal.wear.ble

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class ConnectionState {
    STOPPED,
    ADVERTISING,
    CONNECTED
}

data class BatteryInfo(
    val percent: Int = -1,
    val isCharging: Boolean = false
)

data class AlarmItem(
    val id: String,
    val hour: Int,
    val minute: Int,
    val daysMask: Int,
    val enabled: Boolean,
    val vibrateOnly: Boolean,
    val label: String
)

data class PhotoTransferProgress(
    val transferId: String,
    val fileName: String,
    val receivedBytes: Long,
    val totalBytes: Long,
    val status: String
)

data class HealthSummary(
    val totalSteps: Int = 0,
    val activeCalories: Int = 0,
    val distanceMeters: Int = 0,
    val updatedAtMs: Long = 0L
)

object BridgeRepository {
    private val _connectionState = MutableStateFlow(ConnectionState.STOPPED)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _connectedDeviceName = MutableStateFlow<String?>(null)
    val connectedDeviceName: StateFlow<String?> = _connectedDeviceName.asStateFlow()

    private val _notifications = MutableStateFlow<List<AncsNotification>>(emptyList())
    val notifications: StateFlow<List<AncsNotification>> = _notifications.asStateFlow()

    private val _mediaState = MutableStateFlow(MediaState())
    val mediaState: StateFlow<MediaState> = _mediaState.asStateFlow()

    private val _iphoneBattery = MutableStateFlow(BatteryInfo())
    val iphoneBattery: StateFlow<BatteryInfo> = _iphoneBattery.asStateFlow()

    private val _mutedBundleIds = MutableStateFlow<Set<String>>(emptySet())
    val mutedBundleIds: StateFlow<Set<String>> = _mutedBundleIds.asStateFlow()

    private val _allowedBundleIds = MutableStateFlow<Set<String>>(emptySet())
    val allowedBundleIds: StateFlow<Set<String>> = _allowedBundleIds.asStateFlow()

    private val _muteAll = MutableStateFlow(false)
    val muteAll: StateFlow<Boolean> = _muteAll.asStateFlow()

    private val _discoveredBundleIds = MutableStateFlow<Set<String>>(emptySet())
    val discoveredBundleIds: StateFlow<Set<String>> = _discoveredBundleIds.asStateFlow()

    private val _tempMutedUntilMs = MutableStateFlow<Map<String, Long>>(emptyMap())
    val tempMutedUntilMs: StateFlow<Map<String, Long>> = _tempMutedUntilMs.asStateFlow()

    private val _activeOtpCode = MutableStateFlow<String?>(null)
    val activeOtpCode: StateFlow<String?> = _activeOtpCode.asStateFlow()

    private val _cameraPreviewJpeg = MutableStateFlow<ByteArray?>(null)
    val cameraPreviewJpeg: StateFlow<ByteArray?> = _cameraPreviewJpeg.asStateFlow()

    private val _clipboardText = MutableStateFlow<String>("")
    val clipboardText: StateFlow<String> = _clipboardText.asStateFlow()

    private val _alarms = MutableStateFlow<List<AlarmItem>>(emptyList())
    val alarms: StateFlow<List<AlarmItem>> = _alarms.asStateFlow()

    private val _photoProgress = MutableStateFlow<PhotoTransferProgress?>(null)
    val photoProgress: StateFlow<PhotoTransferProgress?> = _photoProgress.asStateFlow()

    private val _isFindingWatch = MutableStateFlow(false)
    val isFindingWatch: StateFlow<Boolean> = _isFindingWatch.asStateFlow()

    private val _latestHeartRate = MutableStateFlow(0)
    val latestHeartRate: StateFlow<Int> = _latestHeartRate.asStateFlow()

    private val _latestSpO2 = MutableStateFlow(0)
    val latestSpO2: StateFlow<Int> = _latestSpO2.asStateFlow()

    private val _healthSummary = MutableStateFlow(HealthSummary())
    val healthSummary: StateFlow<HealthSummary> = _healthSummary.asStateFlow()

    private val _isWorkoutActive = MutableStateFlow(false)
    val isWorkoutActive: StateFlow<Boolean> = _isWorkoutActive.asStateFlow()

    private val _activeWorkoutType = MutableStateFlow<String?>(null)
    val activeWorkoutType: StateFlow<String?> = _activeWorkoutType.asStateFlow()

    fun setConnectionState(state: ConnectionState, deviceName: String? = null) {
        _connectionState.value = state
        _connectedDeviceName.value = deviceName
    }

    fun addOrUpdateNotification(notification: AncsNotification) {
        _notifications.update { list ->
            val filtered = list.filterNot { it.uid == notification.uid }
            (listOf(notification) + filtered).take(50)
        }
    }

    fun removeNotification(uid: Int) {
        _notifications.update { list -> list.filterNot { it.uid == uid } }
    }

    fun updateMedia(transform: (MediaState) -> MediaState) {
        _mediaState.update(transform)
    }

    fun setIphoneBattery(info: BatteryInfo) {
        _iphoneBattery.value = info
    }

    fun setMuteRule(bundleId: String, muted: Boolean, expiresAtMs: Long = 0L) {
        if (bundleId == "*") {
            _muteAll.value = muted
            return
        }
        if (expiresAtMs > System.currentTimeMillis() && muted) {
            _tempMutedUntilMs.update { it + (bundleId to expiresAtMs) }
            return
        }
        _tempMutedUntilMs.update { it - bundleId }
        if (muted) {
            _mutedBundleIds.update { it + bundleId }
            _allowedBundleIds.update { it - bundleId }
        } else {
            _mutedBundleIds.update { it - bundleId }
            _allowedBundleIds.update { it + bundleId }
        }
    }

    fun setActiveOtpCode(code: String?) {
        _activeOtpCode.value = code
    }

    fun setCameraPreviewJpeg(bytes: ByteArray?) {
        _cameraPreviewJpeg.value = bytes
    }

    fun isMuted(bundleId: String): Boolean {
        val tempExp = _tempMutedUntilMs.value[bundleId]
        if (tempExp != null) {
            if (System.currentTimeMillis() < tempExp) return true
            _tempMutedUntilMs.update { it - bundleId }
        }
        return if (_muteAll.value) {
            !_allowedBundleIds.value.contains(bundleId)
        } else {
            _mutedBundleIds.value.contains(bundleId)
        }
    }

    fun loadMutePrefs(context: Context) {
        val prefs = context.getSharedPreferences("bridge_mute_prefs", Context.MODE_PRIVATE)
        _muteAll.value = prefs.getBoolean("mute_all", false)
        _mutedBundleIds.value = prefs.getStringSet("muted_ids", emptySet()) ?: emptySet()
        _allowedBundleIds.value = prefs.getStringSet("allowed_ids", emptySet()) ?: emptySet()
        _discoveredBundleIds.value = prefs.getStringSet("discovered_ids", emptySet()) ?: emptySet()
    }

    fun saveMutePrefs(context: Context) {
        context.getSharedPreferences("bridge_mute_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("mute_all", _muteAll.value)
            .putStringSet("muted_ids", _mutedBundleIds.value)
            .putStringSet("allowed_ids", _allowedBundleIds.value)
            .putStringSet("discovered_ids", _discoveredBundleIds.value)
            .apply()
    }

    fun recordDiscoveredApp(context: Context, bundleId: String): Boolean {
        if (bundleId.isBlank() || _discoveredBundleIds.value.contains(bundleId)) return false
        _discoveredBundleIds.update { it + bundleId }
        saveMutePrefs(context)
        return true
    }

    fun setClipboardText(text: String) {
        _clipboardText.value = text
    }

    fun setAlarms(list: List<AlarmItem>) {
        _alarms.value = list
    }

    fun setPhotoProgress(progress: PhotoTransferProgress?) {
        _photoProgress.value = progress
    }

    fun setFindingWatch(active: Boolean) {
        _isFindingWatch.value = active
    }

    fun setLatestHeartRate(bpm: Int) {
        _latestHeartRate.value = bpm
    }

    fun setLatestSpO2(percent: Int) {
        _latestSpO2.value = percent
    }

    fun setHealthSummary(summary: HealthSummary) {
        _healthSummary.value = summary
    }

    fun setWorkoutActive(active: Boolean, type: String?) {
        _isWorkoutActive.value = active
        _activeWorkoutType.value = type
    }

    @Volatile
    var lastStepActivityMs: Long = System.currentTimeMillis()
        private set

    @Volatile
    var recentStepsDuringSleep: Int = 0
        private set

    @Volatile
    var lastOnWristMs: Long = System.currentTimeMillis()
        private set

    @Volatile
    var ancsReady: Boolean = false

    @Volatile
    var amsReady: Boolean = false

    @Volatile
    var reconnectCount: Int = 0

    @Volatile
    var lastError: String = ""

    @Volatile
    var sessionStartedMs: Long = 0L

    private val stepEvents = ArrayDeque<Pair<Long, Int>>()

    fun recordStepActivity(steps: Int, nowMs: Long = System.currentTimeMillis()) {
        if (steps <= 0) return
        lastStepActivityMs = nowMs
        recentStepsDuringSleep += steps
        synchronized(stepEvents) {
            stepEvents.addLast(nowMs to steps)
            val cutoff = nowMs - 600_000L
            while (stepEvents.isNotEmpty() && stepEvents.first().first < cutoff) {
                stepEvents.removeFirst()
            }
        }
    }

    fun stepsInLast(windowMs: Long, nowMs: Long = System.currentTimeMillis()): Int {
        val cutoff = nowMs - windowMs
        return synchronized(stepEvents) {
            stepEvents.sumOf { (ts, count) -> if (ts >= cutoff) count else 0 }
        }
    }

    fun recordOnWrist(nowMs: Long = System.currentTimeMillis()) {
        lastOnWristMs = nowMs
    }

    fun resetSleepStepCounter() {
        recentStepsDuringSleep = 0
    }
}
