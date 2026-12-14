package com.bridge.personal.wear.alarms

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.bridge.personal.wear.ble.AlarmItem
import com.bridge.personal.wear.ble.BridgeRepository
import org.json.JSONArray
import java.util.Calendar

object AlarmScheduler {
    private const val PREFS = "bridge_alarms"
    private const val KEY_JSON = "alarms_json"

    fun syncFromJson(context: Context, jsonBytes: ByteArray) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val oldText = prefs.getString(KEY_JSON, null)
        val text = String(jsonBytes, Charsets.UTF_8)

        val arr = JSONArray(text)
        val items = mutableListOf<AlarmItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            items.add(
                AlarmItem(
                    id = obj.getString("id"),
                    hour = obj.getInt("hour"),
                    minute = obj.getInt("minute"),
                    daysMask = obj.optInt("daysMask", 0),
                    enabled = obj.optBoolean("enabled", true),
                    vibrateOnly = obj.optBoolean("vibrateOnly", true),
                    label = obj.optString("label", "Будильник")
                )
            )
        }

        if (oldText != null) {
            val newIds = items.map { it.id }.toSet()
            val oldArr = runCatching { JSONArray(oldText) }.getOrNull()
            if (oldArr != null) {
                val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                for (i in 0 until oldArr.length()) {
                    val oldId = oldArr.getJSONObject(i).optString("id")
                    if (oldId.isNotEmpty() && !newIds.contains(oldId)) {
                        val pi = PendingIntent.getBroadcast(
                            context,
                            oldId.hashCode(),
                            Intent(context, AlarmReceiver::class.java),
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                        am.cancel(pi)
                    }
                }
            }
        }

        prefs.edit().putString(KEY_JSON, text).apply()
        BridgeRepository.setAlarms(items)
        rescheduleAll(context, items)
    }

    fun restoreSaved(context: Context) {
        val text = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_JSON, null) ?: return
        syncFromJson(context, text.toByteArray(Charsets.UTF_8))
    }

    fun rescheduleAll(context: Context, alarms: List<AlarmItem>) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        for (alarm in alarms) {
            val intent = Intent(context, AlarmReceiver::class.java).apply {
                putExtra("id", alarm.id)
                putExtra("label", alarm.label)
                putExtra("vibrateOnly", alarm.vibrateOnly)
            }
            val pi = PendingIntent.getBroadcast(
                context,
                alarm.id.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.cancel(pi)
            if (!alarm.enabled) continue

            val triggerMs = nextTriggerMillis(alarm.hour, alarm.minute, alarm.daysMask)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()) {
                val showIntent = PendingIntent.getActivity(
                    context,
                    alarm.id.hashCode(),
                    Intent(context, AlarmActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerMs, showIntent), pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
            }
        }
    }

    private fun nextTriggerMillis(hour: Int, minute: Int, daysMask: Int): Long {
        val now = Calendar.getInstance()
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= now.timeInMillis) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        if (daysMask != 0) {
            for (i in 0..7) {
                val dowBit = 1 shl (cal.get(Calendar.DAY_OF_WEEK) - 1)
                if ((daysMask and dowBit) != 0) break
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return cal.timeInMillis
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: ""
        val label = intent.getStringExtra("label") ?: "Будильник"
        val vibrateOnly = intent.getBooleanExtra("vibrateOnly", true)

        val launch = Intent(context, AlarmActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("id", id)
            putExtra("label", label)
            putExtra("vibrateOnly", vibrateOnly)
        }
        val fullScreenPi = PendingIntent.getActivity(
            context,
            id.hashCode(),
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "bridge_alarms_channel"
        nm.createNotificationChannel(
            NotificationChannel(channelId, "Alarms", NotificationManager.IMPORTANCE_HIGH)
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(label)
            .setContentText("Нажмите, чтобы остановить")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setFullScreenIntent(fullScreenPi, true)
            .setAutoCancel(true)
            .build()

        nm.notify(id.hashCode(), notification)
    }
}
