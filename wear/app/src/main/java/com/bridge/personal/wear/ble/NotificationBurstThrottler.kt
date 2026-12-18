package com.bridge.personal.wear.ble

/**
 * Groups rapid notifications from the same app within a short window (default 9s)
 * so only the first notification vibrates and subsequent ones silently update the card.
 */
object NotificationBurstThrottler {
    data class Decision(
        val shouldVibrate: Boolean,
        val burstCount: Int
    )

    private data class Bucket(
        var windowStartMs: Long,
        var count: Int
    )

    private val buckets = HashMap<String, Bucket>()

    @Synchronized
    fun evaluate(appId: String, nowMs: Long = System.currentTimeMillis(), windowMs: Long = 9_000L): Decision {
        val it = buckets.entries.iterator()
        while (it.hasNext()) {
            if (nowMs - it.next().value.windowStartMs > windowMs) {
                it.remove()
            }
        }
        val key = appId.ifBlank { "default" }
        val existing = buckets[key]
        if (existing == null || nowMs - existing.windowStartMs > windowMs) {
            buckets[key] = Bucket(nowMs, 1)
            return Decision(shouldVibrate = true, burstCount = 1)
        }
        existing.count += 1
        return Decision(shouldVibrate = false, burstCount = existing.count)
    }

    @Synchronized
    fun reset() {
        buckets.clear()
    }
}
