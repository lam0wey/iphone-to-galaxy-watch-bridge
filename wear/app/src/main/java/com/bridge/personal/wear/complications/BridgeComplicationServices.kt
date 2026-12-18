package com.bridge.personal.wear.complications

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import com.bridge.personal.wear.MainActivity
import com.bridge.personal.wear.ble.AlarmItem
import com.bridge.personal.wear.ble.BridgeRepository
import com.bridge.personal.wear.ble.ConnectionState
import com.bridge.personal.wear.tiles.WatchTileStore
import java.time.ZonedDateTime
import java.util.Locale

object BridgeComplicationUpdater {
    fun requestUpdate(context: Context, serviceClass: Class<out ComplicationDataSourceService>) {
        runCatching {
            ComplicationDataSourceUpdateRequester.create(
                context,
                ComponentName(context, serviceClass)
            ).requestUpdateAll()
        }
    }

    fun requestAllUpdates(context: Context) {
        requestUpdate(context, IphoneBatteryComplicationService::class.java)
        requestUpdate(context, EnergyScoreComplicationService::class.java)
        requestUpdate(context, WaterStepsComplicationService::class.java)
        requestUpdate(context, NextAlarmEventComplicationService::class.java)
    }
}

private fun launchMainPendingIntent(service: SuspendingComplicationDataSourceService): PendingIntent =
    PendingIntent.getActivity(
        service,
        0,
        Intent(service, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

class IphoneBatteryComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildData(type, 85, true)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val bat = BridgeRepository.iphoneBattery.value
        val connected = BridgeRepository.connectionState.value == ConnectionState.CONNECTED
        return buildData(request.complicationType, bat.percent, connected)
    }

    private fun buildData(type: ComplicationType, pct: Int, connected: Boolean): ComplicationData? {
        val text = if (pct >= 0) "$pct%" else if (connected) "BLE" else "Off"
        val tap = launchMainPendingIntent(this)
        return when (type) {
            ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder(
                value = pct.coerceIn(0, 100).toFloat(),
                min = 0f,
                max = 100f,
                contentDescription = PlainComplicationText.Builder("iPhone $text").build()
            ).setText(PlainComplicationText.Builder(text).build())
                .setTitle(PlainComplicationText.Builder("iPhone").build())
                .setTapAction(tap)
                .build()
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                text = PlainComplicationText.Builder(text).build(),
                contentDescription = PlainComplicationText.Builder("iPhone $text").build()
            ).setTitle(PlainComplicationText.Builder("iPhone").build())
                .setTapAction(tap)
                .build()
            else -> null
        }
    }
}

class EnergyScoreComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildData(type, 88)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WatchTileStore.load(this)
        return buildData(request.complicationType, snap.energyScore)
    }

    private fun buildData(type: ComplicationType, score: Int): ComplicationData? {
        val text = if (score > 0) "$score" else "—"
        val tap = launchMainPendingIntent(this)
        return when (type) {
            ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder(
                value = score.coerceIn(0, 100).toFloat(),
                min = 0f,
                max = 100f,
                contentDescription = PlainComplicationText.Builder("Energy $text").build()
            ).setText(PlainComplicationText.Builder(text).build())
                .setTitle(PlainComplicationText.Builder("Готовн.").build())
                .setTapAction(tap)
                .build()
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                text = PlainComplicationText.Builder(text).build(),
                contentDescription = PlainComplicationText.Builder("Energy $text").build()
            ).setTitle(PlainComplicationText.Builder("Готовн.").build())
                .setTapAction(tap)
                .build()
            else -> null
        }
    }
}

class WaterStepsComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildData(type, 1500, 2200)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WatchTileStore.load(this)
        return buildData(request.complicationType, snap.waterMl, snap.waterGoalMl)
    }

    private fun buildData(type: ComplicationType, waterMl: Int, goalMl: Int): ComplicationData? {
        val text = "${waterMl}м"
        val tap = launchMainPendingIntent(this)
        return when (type) {
            ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder(
                value = waterMl.coerceIn(0, goalMl.coerceAtLeast(500)).toFloat(),
                min = 0f,
                max = goalMl.coerceAtLeast(500).toFloat(),
                contentDescription = PlainComplicationText.Builder("Вода $waterMl мл").build()
            ).setText(PlainComplicationText.Builder(text).build())
                .setTitle(PlainComplicationText.Builder("Вода").build())
                .setTapAction(tap)
                .build()
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                text = PlainComplicationText.Builder(text).build(),
                contentDescription = PlainComplicationText.Builder("Вода $waterMl мл").build()
            ).setTitle(PlainComplicationText.Builder("Вода").build())
                .setTapAction(tap)
                .build()
            else -> null
        }
    }
}

class NextAlarmEventComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildData(type, "08:00")

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val nextAlarm = findNextAlarm(BridgeRepository.alarms.value, ZonedDateTime.now())
        val text = nextAlarm?.let { String.format(Locale.US, "%02d:%02d", it.hour, it.minute) } ?: "Нет"
        return buildData(request.complicationType, text)
    }

    companion object {
        fun findNextAlarm(alarms: List<AlarmItem>, now: ZonedDateTime): AlarmItem? {
            return alarms.filter { it.enabled }.minByOrNull { alarm ->
                var candidate = now.withHour(alarm.hour).withMinute(alarm.minute).withSecond(0).withNano(0)
                if (alarm.daysMask == 0) {
                    if (!candidate.isAfter(now)) candidate = candidate.plusDays(1)
                    candidate.toEpochSecond()
                } else {
                    var best = Long.MAX_VALUE
                    for (offset in 0..7) {
                        val d = candidate.plusDays(offset.toLong())
                        val bit = 1 shl (d.dayOfWeek.value - 1) // Mon=1 -> bit 0
                        if ((alarm.daysMask and bit) != 0 && d.isAfter(now)) {
                            best = d.toEpochSecond()
                            break
                        }
                    }
                    best
                }
            }
        }
    }

    private fun buildData(type: ComplicationType, text: String): ComplicationData? {
        if (type != ComplicationType.SHORT_TEXT) return null
        return ShortTextComplicationData.Builder(
            text = PlainComplicationText.Builder(text).build(),
            contentDescription = PlainComplicationText.Builder("Будильник $text").build()
        ).setTitle(PlainComplicationText.Builder("Будильн.").build())
            .setTapAction(launchMainPendingIntent(this))
            .build()
    }
}
