package com.bridge.personal.wear.ble

import android.os.Process
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory

/**
 * Thread pool factory that marks background worker threads with THREAD_PRIORITY_BACKGROUND
 * so Android's EAS scheduler routes them to Exynos W1000 Cortex-A55 LITTLE cores.
 */
object BackgroundExecutors {
    fun newLittleCoreExecutor(name: String): ExecutorService {
        val factory = ThreadFactory { runnable ->
            Thread({
                runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
                runnable.run()
            }, name).apply { isDaemon = true }
        }
        return Executors.newSingleThreadExecutor(factory)
    }
}
