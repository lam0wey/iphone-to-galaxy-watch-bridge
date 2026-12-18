package com.bridge.personal.wear.watchface

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.BatteryManager
import com.bridge.personal.wear.ble.BridgeRepository
import com.bridge.personal.wear.tiles.WatchTileStore
import org.json.JSONObject
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

object BridgeWatchFaceRenderer {

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val handPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    fun render(
        context: Context,
        canvas: Canvas,
        bounds: Rect,
        zdt: ZonedDateTime,
        config: WatchFaceConfig,
        isAmbient: Boolean
    ) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        val cx = bounds.exactCenterX()
        val cy = bounds.exactCenterY()
        val radius = min(w, h) * 0.5f

        val accent = runCatching { Color.parseColor(config.accentHex) }.getOrDefault(Color.parseColor("#38BDF8"))
        val bgColor = if (isAmbient) Color.BLACK else themeBackgroundColor(config.theme)
        bgPaint.color = bgColor
        canvas.drawRect(bounds, bgPaint)

        val typeface = resolveTypeface(config.font)
        val topText = resolveSlot(context, config.topSlot, zdt)
        val leftText = resolveSlot(context, config.leftSlot, zdt)
        val rightText = resolveSlot(context, config.rightSlot, zdt)

        when (config.style) {
            "california" -> drawCalifornia(canvas, cx, cy, radius, zdt, config, accent, typeface, topText, leftText, rightText, isAmbient)
            "infograph" -> drawInfograph(canvas, cx, cy, radius, zdt, config, accent, typeface, topText, leftText, rightText, isAmbient)
            "numeric_duo" -> drawNumericDuo(canvas, cx, cy, radius, zdt, config, accent, typeface, topText, isAmbient)
            "solar_glow" -> drawSolarGlow(canvas, cx, cy, radius, zdt, config, accent, typeface, topText, leftText, rightText, isAmbient)
            "minimal_analog" -> drawMinimalAnalog(canvas, cx, cy, radius, zdt, config, accent, typeface, topText, leftText, rightText, isAmbient)
            else -> drawModular(canvas, cx, cy, radius, zdt, config, accent, typeface, topText, leftText, rightText, isAmbient)
        }
    }

    private fun drawModular(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        zdt: ZonedDateTime,
        cfg: WatchFaceConfig,
        accent: Int,
        tf: Typeface,
        topText: String,
        leftText: String,
        rightText: String,
        ambient: Boolean
    ) {
        if (!ambient) {
            strokePaint.color = Color.argb(65, Color.red(accent), Color.green(accent), Color.blue(accent))
            strokePaint.strokeWidth = r * 0.025f
            canvas.drawCircle(cx, cy, r * 0.92f, strokePaint)
        }

        if (topText.isNotEmpty()) {
            drawPill(canvas, cx, cy - r * 0.45f, r * 0.95f, r * 0.22f, topText, accent, tf, ambient)
        }

        val timeStr = formatTime(zdt, cfg.use24Hour, cfg.showSeconds && !ambient)
        textPaint.typeface = Typeface.create(tf, Typeface.BOLD)
        textPaint.textSize = r * 0.40f * cfg.timeScale
        textPaint.color = if (ambient) Color.LTGRAY else Color.WHITE
        canvas.drawText(timeStr, cx, cy + r * 0.12f, textPaint)

        if (!ambient) {
            if (leftText.isNotEmpty()) {
                drawPill(canvas, cx - r * 0.36f, cy + r * 0.46f, r * 0.60f, r * 0.22f, leftText, accent, tf, false)
            }
            if (rightText.isNotEmpty()) {
                drawPill(canvas, cx + r * 0.36f, cy + r * 0.46f, r * 0.60f, r * 0.22f, rightText, accent, tf, false)
            }
        }
    }

    private fun drawInfograph(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        zdt: ZonedDateTime,
        cfg: WatchFaceConfig,
        accent: Int,
        tf: Typeface,
        topText: String,
        leftText: String,
        rightText: String,
        ambient: Boolean
    ) {
        if (!ambient) {
            val oval = RectF(cx - r * 0.88f, cy - r * 0.88f, cx + r * 0.88f, cy + r * 0.88f)
            strokePaint.color = Color.argb(40, 255, 255, 255)
            strokePaint.strokeWidth = r * 0.045f
            canvas.drawArc(oval, -210f, 240f, false, strokePaint)

            strokePaint.color = accent
            canvas.drawArc(oval, -210f, 175f, false, strokePaint)
        }

        if (topText.isNotEmpty()) {
            textPaint.typeface = Typeface.create(tf, Typeface.BOLD)
            textPaint.textSize = r * 0.11f
            textPaint.color = if (ambient) Color.GRAY else accent
            canvas.drawText(topText, cx, cy - r * 0.36f, textPaint)
        }

        val timeStr = formatTime(zdt, cfg.use24Hour, cfg.showSeconds && !ambient)
        textPaint.typeface = Typeface.create(tf, Typeface.BOLD)
        textPaint.textSize = r * 0.38f * cfg.timeScale
        textPaint.color = if (ambient) Color.LTGRAY else Color.WHITE
        canvas.drawText(timeStr, cx, cy + r * 0.10f, textPaint)

        if (!ambient) {
            val sub = listOf(leftText, rightText).filter { it.isNotEmpty() }.joinToString("  •  ")
            if (sub.isNotEmpty()) {
                textPaint.typeface = tf
                textPaint.textSize = r * 0.11f
                textPaint.color = Color.argb(215, 226, 232, 240)
                canvas.drawText(sub, cx, cy + r * 0.44f, textPaint)
            }
        }
    }

    private fun drawNumericDuo(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        zdt: ZonedDateTime,
        cfg: WatchFaceConfig,
        accent: Int,
        tf: Typeface,
        topText: String,
        ambient: Boolean
    ) {
        val hour = if (cfg.use24Hour) zdt.hour else ((zdt.hour + 11) % 12) + 1
        val hh = String.format(Locale.US, "%02d", hour)
        val mm = String.format(Locale.US, "%02d", zdt.minute)

        if (topText.isNotEmpty()) {
            textPaint.typeface = tf
            textPaint.textSize = r * 0.105f
            textPaint.color = if (ambient) Color.GRAY else Color.argb(200, 203, 213, 225)
            canvas.drawText(topText, cx, cy - r * 0.62f, textPaint)
        }

        textPaint.typeface = Typeface.create(tf, Typeface.BOLD)
        textPaint.textSize = r * 0.62f * cfg.timeScale
        textPaint.color = if (ambient) Color.LTGRAY else Color.WHITE
        canvas.drawText(hh, cx, cy - r * 0.04f, textPaint)

        textPaint.color = if (ambient) Color.GRAY else accent
        canvas.drawText(mm, cx, cy + r * 0.54f, textPaint)
    }

    private fun drawSolarGlow(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        zdt: ZonedDateTime,
        cfg: WatchFaceConfig,
        accent: Int,
        tf: Typeface,
        topText: String,
        leftText: String,
        rightText: String,
        ambient: Boolean
    ) {
        if (!ambient) {
            bgPaint.shader = RadialGradient(
                cx,
                cy + r * 0.25f,
                r * 0.95f,
                intArrayOf(
                    Color.argb(120, Color.red(accent), Color.green(accent), Color.blue(accent)),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, r, bgPaint)
            bgPaint.shader = null
        }

        if (topText.isNotEmpty()) {
            textPaint.typeface = tf
            textPaint.textSize = r * 0.11f
            textPaint.color = if (ambient) Color.GRAY else Color.WHITE
            canvas.drawText(topText, cx, cy - r * 0.42f, textPaint)
        }

        val timeStr = formatTime(zdt, cfg.use24Hour, cfg.showSeconds && !ambient)
        textPaint.typeface = Typeface.create(tf, Typeface.BOLD)
        textPaint.textSize = r * 0.42f * cfg.timeScale
        textPaint.color = if (ambient) Color.LTGRAY else Color.WHITE
        canvas.drawText(timeStr, cx, cy + r * 0.10f, textPaint)

        if (!ambient) {
            val bottom = listOf(leftText, rightText).filter { it.isNotEmpty() }.joinToString("   ")
            if (bottom.isNotEmpty()) {
                textPaint.typeface = tf
                textPaint.textSize = r * 0.115f
                textPaint.color = Color.argb(225, 241, 245, 249)
                canvas.drawText(bottom, cx, cy + r * 0.46f, textPaint)
            }
        }
    }

    private fun drawCalifornia(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        zdt: ZonedDateTime,
        cfg: WatchFaceConfig,
        accent: Int,
        tf: Typeface,
        topText: String,
        leftText: String,
        rightText: String,
        ambient: Boolean
    ) {
        val labels = arrayOf("12", "I", "II", "3", "IV", "V", "6", "VII", "VIII", "9", "X", "XI")
        textPaint.typeface = Typeface.create(tf, Typeface.BOLD)
        textPaint.textSize = r * 0.14f
        textPaint.color = if (ambient) Color.GRAY else Color.WHITE
        for (i in 0 until 12) {
            val angle = Math.toRadians((i * 30 - 90).toDouble())
            val tx = cx + (r * 0.77f * cos(angle)).toFloat()
            val ty = cy + (r * 0.77f * sin(angle)).toFloat() + r * 0.05f
            canvas.drawText(labels[i], tx, ty, textPaint)
        }
        drawAnalogSlotsAndHands(canvas, cx, cy, r, zdt, cfg, accent, tf, topText, leftText, rightText, ambient)
    }

    private fun drawMinimalAnalog(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        zdt: ZonedDateTime,
        cfg: WatchFaceConfig,
        accent: Int,
        tf: Typeface,
        topText: String,
        leftText: String,
        rightText: String,
        ambient: Boolean
    ) {
        strokePaint.color = if (ambient) Color.DKGRAY else Color.argb(170, 226, 232, 240)
        for (i in 0 until 12) {
            val angle = Math.toRadians((i * 30 - 90).toDouble())
            val inner = if (i % 3 == 0) r * 0.80f else r * 0.85f
            val outer = r * 0.92f
            strokePaint.strokeWidth = if (i % 3 == 0) r * 0.025f else r * 0.012f
            canvas.drawLine(
                cx + (inner * cos(angle)).toFloat(),
                cy + (inner * sin(angle)).toFloat(),
                cx + (outer * cos(angle)).toFloat(),
                cy + (outer * sin(angle)).toFloat(),
                strokePaint
            )
        }
        drawAnalogSlotsAndHands(canvas, cx, cy, r, zdt, cfg, accent, tf, topText, leftText, rightText, ambient)
    }

    private fun drawAnalogSlotsAndHands(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        zdt: ZonedDateTime,
        cfg: WatchFaceConfig,
        accent: Int,
        tf: Typeface,
        topText: String,
        leftText: String,
        rightText: String,
        ambient: Boolean
    ) {
        if (!ambient) {
            textPaint.typeface = tf
            textPaint.textSize = r * 0.105f
            textPaint.color = Color.argb(200, 203, 213, 225)
            if (topText.isNotEmpty()) canvas.drawText(topText, cx, cy - r * 0.34f, textPaint)
            val sub = listOf(leftText, rightText).filter { it.isNotEmpty() }.joinToString(" • ")
            if (sub.isNotEmpty()) canvas.drawText(sub, cx, cy + r * 0.42f, textPaint)
        }

        val sec = zdt.second + zdt.nano / 1_000_000_000f
        val minAngle = Math.toRadians(((zdt.minute + sec / 60f) * 6f - 90f).toDouble())
        val hourAngle = Math.toRadians((((zdt.hour % 12) + zdt.minute / 60f) * 30f - 90f).toDouble())

        handPaint.color = if (ambient) Color.LTGRAY else Color.WHITE
        handPaint.strokeWidth = r * 0.042f
        canvas.drawLine(cx, cy, cx + (r * 0.48f * cos(hourAngle)).toFloat(), cy + (r * 0.48f * sin(hourAngle)).toFloat(), handPaint)

        handPaint.strokeWidth = r * 0.028f
        canvas.drawLine(cx, cy, cx + (r * 0.70f * cos(minAngle)).toFloat(), cy + (r * 0.70f * sin(minAngle)).toFloat(), handPaint)

        if (cfg.showSeconds && !ambient) {
            val secAngle = Math.toRadians((zdt.second * 6f - 90f).toDouble())
            handPaint.color = accent
            handPaint.strokeWidth = r * 0.012f
            canvas.drawLine(cx, cy, cx + (r * 0.78f * cos(secAngle)).toFloat(), cy + (r * 0.78f * sin(secAngle)).toFloat(), handPaint)
        }

        bgPaint.color = if (ambient) Color.LTGRAY else accent
        canvas.drawCircle(cx, cy, r * 0.045f, bgPaint)
    }

    private fun drawPill(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        w: Float,
        h: Float,
        text: String,
        accent: Int,
        tf: Typeface,
        ambient: Boolean
    ) {
        if (!ambient) {
            cardPaint.color = Color.argb(38, 255, 255, 255)
            val rect = RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
            canvas.drawRoundRect(rect, h / 2f, h / 2f, cardPaint)
        }
        textPaint.typeface = Typeface.create(tf, Typeface.BOLD)
        textPaint.textSize = h * 0.52f
        textPaint.color = if (ambient) Color.GRAY else accent
        canvas.drawText(text, cx, cy + h * 0.18f, textPaint)
    }

    private fun formatTime(zdt: ZonedDateTime, use24Hour: Boolean, showSeconds: Boolean): String {
        val pattern = when {
            use24Hour && showSeconds -> "HH:mm:ss"
            use24Hour -> "HH:mm"
            showSeconds -> "h:mm:ss"
            else -> "h:mm"
        }
        return zdt.format(DateTimeFormatter.ofPattern(pattern, Locale.US))
    }

    private fun themeBackgroundColor(theme: String): Int = when (theme) {
        "graphite" -> Color.parseColor("#10131A")
        "deep_blue" -> Color.parseColor("#091326")
        "warm_obsidian" -> Color.parseColor("#171110")
        else -> Color.BLACK
    }

    private fun resolveTypeface(font: String): Typeface = when (font) {
        "mono" -> Typeface.MONOSPACE
        "serif" -> Typeface.SERIF
        "sans" -> Typeface.SANS_SERIF
        else -> Typeface.create("sans-serif-rounded", Typeface.NORMAL)
    }

    private fun resolveSlot(context: Context, key: String, zdt: ZonedDateTime): String {
        val snap = WatchTileStore.load(context)
        return when (key) {
            "date" -> zdt.format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale("ru")))
            "steps" -> "${snap.totalSteps} ш"
            "hr" -> if (snap.latestHrBpm > 0) "♥ ${snap.latestHrBpm}" else "♥ —"
            "watch_bat" -> {
                val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
                val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
                if (pct in 0..100) "⌚ $pct%" else "⌚ —"
            }
            "iphone_bat" -> {
                val pct = BridgeRepository.iphoneBattery.value.percent
                if (pct in 0..100) "📱 $pct%" else "📱 —"
            }
            "energy" -> if (snap.energyScore > 0) "⚡ ${snap.energyScore}" else "⚡ —"
            "water" -> "💧 ${snap.waterMl}м"
            "sleep" -> if (snap.sleepMinutes > 0) "🌙 ${snap.sleepMinutes / 60}ч${snap.sleepMinutes % 60}м" else "🌙 —"
            "weather" -> {
                val raw = context.getSharedPreferences("bridge_lifestyle", Context.MODE_PRIVATE)
                    .getString("weather_json", null)
                val temp = raw?.let { runCatching { JSONObject(it).optDouble("tempC", Double.NaN) }.getOrNull() }
                if (temp != null && !temp.isNaN()) "☀ ${temp.toInt()}°C" else "☀ —"
            }
            else -> ""
        }
    }
}
