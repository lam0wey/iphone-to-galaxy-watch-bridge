package com.bridge.personal.wear.complications

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.PhotoImageComplicationData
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
import com.bridge.personal.wear.watchface.WatchFaceConfig
import com.bridge.personal.wear.watchface.WatchFaceConfigStore
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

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
        requestUpdate(context, WatchFaceBackgroundComplicationService::class.java)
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

class WatchFaceBackgroundComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildPhotoData(type, WatchFaceConfig())

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val cfg = WatchFaceConfigStore.load(this)
        return buildPhotoData(request.complicationType, cfg)
    }

    private fun buildPhotoData(type: ComplicationType, cfg: WatchFaceConfig): ComplicationData? {
        if (type != ComplicationType.PHOTO_IMAGE) return null
        val bmp = renderWatchFaceBackground(cfg, 450)
        return PhotoImageComplicationData.Builder(
            photoImage = Icon.createWithBitmap(bmp),
            contentDescription = PlainComplicationText.Builder("Bridge Studio Background").build()
        ).build()
    }

    companion object {
        fun renderWatchFaceBackground(cfg: WatchFaceConfig, size: Int = 450): Bitmap {
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val cx = size * 0.5f
            val cy = size * 0.5f
            val r = size * 0.5f

            val baseColor = when (cfg.theme) {
                "midnight_blue" -> Color.rgb(7, 16, 36)
                "emerald_dark" -> Color.rgb(5, 24, 18)
                "sunset_dark" -> Color.rgb(30, 12, 16)
                "slate_gray" -> Color.rgb(20, 24, 30)
                "carbon_grid" -> Color.rgb(12, 13, 16)
                else -> Color.BLACK
            }
            val accent = runCatching { Color.parseColor(cfg.accentHex) }
                .getOrDefault(Color.rgb(56, 189, 248))

            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = baseColor
            }
            canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bgPaint)

            val glowAlpha = if (cfg.style == "solar_glow") 155 else 75
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    cx,
                    if (cfg.style == "solar_glow") cy + r * 0.2f else cy,
                    r * 0.95f,
                    intArrayOf(
                        Color.argb(glowAlpha, Color.red(accent), Color.green(accent), Color.blue(accent)),
                        Color.argb(0, Color.red(accent), Color.green(accent), Color.blue(accent))
                    ),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawCircle(cx, cy, r, glowPaint)

            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
            }
            val oval = RectF()

            when (cfg.style) {
                "modular" -> {
                    strokePaint.color = Color.argb(80, Color.red(accent), Color.green(accent), Color.blue(accent))
                    strokePaint.strokeWidth = r * 0.025f
                    canvas.drawCircle(cx, cy, r * 0.92f, strokePaint)
                }
                "california", "minimal_analog", "metropolitan" -> {
                    for (i in 0 until 60) {
                        val angle = Math.toRadians((i * 6 - 90).toDouble())
                        val isMajor = i % 5 == 0
                        val inner = if (isMajor) r * 0.80f else r * 0.87f
                        val outer = r * 0.92f
                        strokePaint.strokeWidth = if (isMajor) r * 0.018f else r * 0.008f
                        strokePaint.color = if (isMajor) accent else Color.argb(90, 255, 255, 255)
                        canvas.drawLine(
                            cx + (cos(angle) * inner).toFloat(),
                            cy + (sin(angle) * inner).toFloat(),
                            cx + (cos(angle) * outer).toFloat(),
                            cy + (sin(angle) * outer).toFloat(),
                            strokePaint
                        )
                    }
                }
                "chronograph" -> {
                    strokePaint.color = Color.argb(120, Color.red(accent), Color.green(accent), Color.blue(accent))
                    strokePaint.strokeWidth = r * 0.018f
                    canvas.drawCircle(cx, cy, r * 0.93f, strokePaint)
                    strokePaint.color = Color.argb(55, 255, 255, 255)
                    strokePaint.strokeWidth = r * 0.01f
                    canvas.drawCircle(cx - r * 0.34f, cy, r * 0.20f, strokePaint)
                    canvas.drawCircle(cx + r * 0.34f, cy, r * 0.20f, strokePaint)
                    canvas.drawCircle(cx, cy + r * 0.36f, r * 0.20f, strokePaint)
                }
                "infograph" -> {
                    oval.set(cx - r * 0.88f, cy - r * 0.88f, cx + r * 0.88f, cy + r * 0.88f)
                    strokePaint.color = Color.argb(45, 255, 255, 255)
                    strokePaint.strokeWidth = r * 0.045f
                    canvas.drawArc(oval, -210f, 240f, false, strokePaint)
                    strokePaint.color = accent
                    canvas.drawArc(oval, -210f, 175f, false, strokePaint)
                }
                "activity_rings" -> {
                    val colors = intArrayOf(
                        Color.rgb(251, 113, 133),
                        Color.rgb(74, 222, 128),
                        accent
                    )
                    val radii = floatArrayOf(r * 0.88f, r * 0.77f, r * 0.66f)
                    val sweeps = floatArrayOf(255f, 220f, 190f)
                    strokePaint.strokeWidth = r * 0.055f
                    for (i in 0..2) {
                        oval.set(cx - radii[i], cy - radii[i], cx + radii[i], cy + radii[i])
                        strokePaint.color = Color.argb(45, Color.red(colors[i]), Color.green(colors[i]), Color.blue(colors[i]))
                        canvas.drawArc(oval, 0f, 360f, false, strokePaint)
                        strokePaint.color = colors[i]
                        canvas.drawArc(oval, -90f, sweeps[i], false, strokePaint)
                    }
                }
                "dashboard_pro" -> {
                    strokePaint.color = Color.argb(35, 255, 255, 255)
                    strokePaint.strokeWidth = 2f
                    canvas.drawCircle(cx, cy, r * 0.91f, strokePaint)
                    canvas.drawLine(cx - r * 0.75f, cy, cx + r * 0.75f, cy, strokePaint)
                    canvas.drawLine(cx, cy - r * 0.75f, cx, cy + r * 0.75f, strokePaint)
                }
                "numeric_duo" -> {
                    strokePaint.color = Color.argb(95, Color.red(accent), Color.green(accent), Color.blue(accent))
                    strokePaint.strokeWidth = r * 0.02f
                    canvas.drawCircle(cx, cy, r * 0.94f, strokePaint)
                }
            }
            return bmp
        }
    }
}
