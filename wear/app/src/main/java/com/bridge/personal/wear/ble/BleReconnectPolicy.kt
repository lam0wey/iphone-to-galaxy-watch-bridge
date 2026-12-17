package com.bridge.personal.wear.ble

/**
 * Pure reconnect backoff and stale-disconnect filtering helpers for BLE GATT Server.
 */
object BleReconnectPolicy {

    fun computeBackoffMs(consecutiveFailures: Int): Long = when {
        consecutiveFailures <= 0 -> 1_000L
        consecutiveFailures == 1 -> 1_200L
        consecutiveFailures == 2 -> 2_500L
        consecutiveFailures == 3 -> 5_000L
        else -> 10_000L
    }

    fun shouldIgnoreDisconnect(
        activeAddress: String?,
        eventAddress: String?,
        stillConnectedInProfile: Boolean
    ): Boolean {
        if (stillConnectedInProfile) return true
        if (activeAddress != null && eventAddress != null && activeAddress != eventAddress) return true
        return false
    }
}
