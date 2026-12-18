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
import com.bridge.personal.wear.tiles.WatchTileSnapshot
import com.bridge.personal.wear.tiles.WatchTileStore
import org.json.JSONObject
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class BridgeWatchFaceRenderer {

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val handPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val reusableOval = RectF()
    private var cachedGradientKey: String = ""
    private var cachedGradient: RadialGradient? = null
    private var lastBatCheckMs = 0L
    private var cachedWatchBat = -1
    private var lastWeatherCheckMs = 0L
    private var cachedWeatherTemp: Int? = null

    fun render(
        context: Context,
        canvas: Canvas,
        bounds: Rect,
        zdt: ZonedDateTime,
        config: WatchFaceConfig,
        isAmbient: Boolean,
        hasBurnInProtection: Boolean = false,
        hasLowBitAmbient: Boolean = false
    ) {
        val aa = !(isAmbient && hasLowBitAmbient)
        bgPaint.isAntiAlias = aa
        cardPaint.isAntiAlias = aa
        strokePaint.isAntiAlias = aa
        textPaint.isAntiAlias = aa
        handPaint.isAntiAlias = aa

        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        val cx = bounds.exactCenterX()
        val cy = bounds.exactCenterY()
        val radius = min(w, h) * 0.5f

        val accent = runCatching { Color.parseColor(config.accentHex) }.getOrDefault(DEFAULT_ACCENT)
        bgPaint.shader = null
        bgPaint.color = if (isAmbient) Color.BLACK else themeBackgroundColor(config.theme)
        canvas.drawRect(bounds, bgPaint)

        val needsShift = isAmbient && hasBurnInProtection
        if (needsShift) {
            val dx = ((zdt.minute % 5) - 2) * 1.5f
            val dy = (((zdt.minute / 5) % 5) - 2) * 1.5f
            canvas.save()
            canvas.translate(dx, dy)
        }

        val typeface = resolveTypeface(config.font)
        val needsTileSnap = slotNeedsTileStore(config.topSlot) ||
            slotNeedsTileStore(config.leftSlot) ||
            slotNeedsTileStore(config.rightSlot)
        val snap = if (needsTileSnap) WatchTileStore.load(context) else null

        val topText = resolveSlot(context, config.topSlot, zdt, snap)
        val leftText = resolveSlot(context, config.leftSlot, zdt, snap)
        val rightText = resolveSlot(context, config.rightSlot, zdt, snap)

        when (config.style) {
            "california" -> drawCalifornia(canvas, cx, cy, radius, zdt, config, accent, typeface, topText, leftText, rightText, isAmbient)
            "infograph" -> drawInfograph(canvas, cx, cy, radius, zdt, config, accent, typeface, topText, leftText, rightText, isAmbient)
            "numeric_duo" -> drawNumericDuo(canvas, cx, cy, radius, zdt, config, accent, typeface, topText, isAmbient)
            "solar_glow" -> drawSolarGlow(canvas, cx, cy, radius, zdt, config, accent, typeface, topText, leftText, rightText, isAmbient)
            "minimal_analog" -> drawMinimalAnalog(canvas, cx, cy, radius, zdt, config, accent, typeface, topText, leftText, rightText, isAmbient)
            "chronograph" -> drawChronograph(canvas, cx, cy, radius, zdt, config, accent, typeface, topText, isAmbient)
            "metropolitan" -> drawMetropolitan(canvas, cx, cy, radius, zdt, config, accent, typeface, topText, leftText, rightText, isAmbient)
            "activity_rings" -> drawActivityRings(canvas, cx, cy, radius, zdt, config, accent, typeface, topText, snap, isAmbient)
            "dashboard_pro" -> drawDashboardPro(canvas, cx, cy, radius, zdt, config, accent, typeface, topText, leftText, rightText, isAmbient)
            else -> drawModular(canvas, cx, cy, radius, zdt, config, accent, typeface, topText, leftText, rightText, isAmbient)
        }

        if (needsShift) {
            canvas.restore()
        }
    }

    private fun configureAmbientTextPaint(radius: Float, isAmbient: Boolean) {
        if (isAmbient) {
            textPaint.style = Paint.Style.STROKE
            textPaint.strokeWidth = (radius * 0.016f).coerceAtLeast(1.5f)
        } else {
            textPaint.style = Paint.Style.FILL
        }
    }

    private fun drawModular(
        canvas: Canvas, cx: Float, cy: Float, r: Float, zdt: ZonedDateTime,
        cfg: WatchFaceConfig, accent: Int, tf: Typeface,
        topText: String, leftText: String, rightText: String, ambient: Boolean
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
        configureAmbientTextPaint(r, ambient)
        canvas.drawText(timeStr, cx, cy + r * 0.12f, textPaint)
        textPaint.style = Paint.Style.FILL

        if (!ambient) {
            if (leftText.isNotEmpty()) drawPill(canvas, cx - r * 0.36f, cy + r * 0.46f, r * 0.60f, r * 0.22f, leftText, accent, tf, false)
            if (rightText.isNotEmpty()) drawPill(canvas, cx + r * 0.36f, cy + r * 0.46f, r * 0.60f, r * 0.22f, rightText, accent, tf, false)
        }
    }

    private fun drawInfograph(
        canvas: Canvas, cx: Float, cy: Float, r: Float, zdt: ZonedDateTime,
        cfg: WatchFaceConfig, accent: Int, tf: Typeface,
        topText: String, leftText: String, rightText: String, ambient: Boolean
    ) {
        if (!ambient) {
            reusableOval.set(cx - r * 0.88f, cy - r * 0.88f, cx + r * 0.88f, cy + r * 0.88f)
            strokePaint.color = Color.argb(40, 255, 255, 255)
            strokePaint.strokeWidth = r * 0.045f
            canvas.drawArc(reusableOval, -210f, 240f, false, strokePaint)
            strokePaint.color = accent
            canvas.drawArc(reusableOval, -210f, 175f, false, strokePaint)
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
        configureAmbientTextPaint(r, ambient)
        canvas.drawText(timeStr, cx, cy + r * 0.10f, textPaint)
        textPaint.style = Paint.Style.FILL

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
        canvas: Canvas, cx: Float, cy: Float, r: Float, zdt: ZonedDateTime,
        cfg: WatchFaceConfig, accent: Int, tf: Typeface, topText: String, ambient: Boolean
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
        configureAmbientTextPaint(r, ambient)
        textPaint.color = if (ambient) Color.LTGRAY else Color.WHITE
        canvas.drawText(hh, cx, cy - r * 0.04f, textPaint)
        textPaint.color = if (ambient) Color.GRAY else accent
        canvas.drawText(mm, cx, cy + r * 0.54f, textPaint)
        textPaint.style = Paint.Style.FILL
    }

    private fun drawSolarGlow(
        canvas: Canvas, cx: Float, cy: Float, r: Float, zdt: ZonedDateTime,
        cfg: WatchFaceConfig, accent: Int, tf: Typeface,
        topText: String, leftText: String, rightText: String, ambient: Boolean
    ) {
        if (!ambient) {
            val key = "${cx.toInt()}_${cy.toInt()}_${r.toInt()}_$accent"
            if (cachedGradient == null || cachedGradientKey != key) {
                cachedGradientKey = key
                cachedGradient = RadialGradient(
                    cx, cy + r * 0.25f, r * 0.95f,
                    intArrayOf(Color.argb(120, Color.red(accent), Color.green(accent), Color.blue(accent)), Color.TRANSPARENT),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            bgPaint.shader = cachedGradient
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
        configureAmbientTextPaint(r, ambient)
        canvas.drawText(timeStr, cx, cy + r * 0.10f, textPaint)
        textPaint.style = Paint.Style.FILL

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
        canvas: Canvas, cx: Float, cy: Float, r: Float, zdt: ZonedDateTime,
        cfg: WatchFaceConfig, accent: Int, tf: Typeface,
        topText: String, leftText: String, rightText: String, ambient: Boolean
    ) {
        textPaint.typeface = Typeface.create(tf, Typeface.BOLD)
        textPaint.textSize = r * 0.14f
        textPaint.color = if (ambient) Color.GRAY else Color.WHITE
        for (i in 0 until 12) {
            val angle = Math.toRadians((i * 30 - 90).toDouble())
            val tx = cx + (r * 0.77f * cos(angle)).toFloat()
            val ty = cy + (r * 0.77f * sin(angle)).toFloat() + r * 0.05f
            canvas.drawText(CALI_LABELS[i], tx, ty, textPaint)
        }
        drawAnalogSlotsAndHands(canvas, cx, cy, r, zdt, cfg, accent, tf, topText, leftText, rightText, ambient)
    }

    private fun drawMinimalAnalog(
        canvas: Canvas, cx: Float, cy: Float, r: Float, zdt: ZonedDateTime,
        cfg: WatchFaceConfig, accent: Int, tf: Typeface,
        topText: String, leftText: String, rightText: String, ambient: Boolean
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
        canvas: Canvas, cx: Float, cy: Float, r: Float, zdt: ZonedDateTime,
        cfg: WatchFaceConfig, accent: Int, tf: Typeface,
        topText: String, leftText: String, rightText: String, ambient: Boolean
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
        canvas: Canvas, cx: Float, cy: Float, w: Float, h: Float,
        text: String, accent: Int, tf: Typeface, ambient: Boolean
    ) {
        if (!ambient) {
            cardPaint.color = Color.argb(38, 255, 255, 255)
            reusableOval.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
            canvas.drawRoundRect(reusableOval, h / 2f, h / 2f, cardPaint)
        }
        textPaint.typeface = Typeface.create(tf, Typeface.BOLD)
        textPaint.textSize = h * 0.52f
        textPaint.color = if (ambient) Color.GRAY else accent
        canvas.drawText(text, cx, cy + h * 0.18f, textPaint)
    }

    private fun formatTime(zdt: ZonedDateTime, use24Hour: Boolean, showSeconds: Boolean): String {
        val fmt = when {
            use24Hour && showSeconds -> FMT_24_SEC
            use24Hour -> FMT_24
            showSeconds -> FMT_12_SEC
            else -> FMT_12
        }
        return zdt.format(fmt)
    }

    private fun themeBackgroundColor(theme: String): Int = when (theme) {
        "graphite" -> COLOR_GRAPHITE
        "deep_blue" -> COLOR_DEEP_BLUE
        "warm_obsidian" -> COLOR_OBSIDIAN
        else -> Color.BLACK
    }

    private fun resolveTypeface(font: String): Typeface = when (font) {
        "mono" -> Typeface.MONOSPACE
        "serif" -> Typeface.SERIF
        "sans" -> Typeface.SANS_SERIF
        else -> TYPEFACE_ROUNDED
    }

    private fun slotNeedsTileStore(key: String): Boolean =
        key == "steps" || key == "hr" || key == "energy" || key == "water" || key == "sleep"

    private fun resolveSlot(context: Context, key: String, zdt: ZonedDateTime, snap: WatchTileSnapshot?): String {
        val now = System.currentTimeMillis()
        return when (key) {
            "date" -> zdt.format(FMT_DATE_RU)
            "steps" -> "${snap?.totalSteps ?: 0} ш"
            "hr" -> {
                val hr = snap?.latestHrBpm ?: 0
                if (hr > 0) "♥ $hr" else "♥ —"
            }
            "watch_bat" -> {
                if (now - lastBatCheckMs > 60_000L || cachedWatchBat < 0) {
                    lastBatCheckMs = now
                    val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
                    cachedWatchBat = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
                }
                if (cachedWatchBat in 0..100) "⌚ $cachedWatchBat%" else "⌚ —"
            }
            "iphone_bat" -> {
                val pct = BridgeRepository.iphoneBattery.value.percent
                if (pct in 0..100) "📱 $pct%" else "📱 —"
            }
            "energy" -> {
                val e = snap?.energyScore ?: 0
                if (e > 0) "⚡ $e" else "⚡ —"
            }
            "water" -> "💧 ${snap?.waterMl ?: 0}м"
            "sleep" -> {
                val m = snap?.sleepMinutes ?: 0
                if (m > 0) "🌙 ${m / 60}ч${m % 60}м" else "🌙 —"
            }
            "weather" -> {
                if (now - lastWeatherCheckMs > 60_000L) {
                    lastWeatherCheckMs = now
                    val raw = context.getSharedPreferences("bridge_lifestyle", Context.MODE_PRIVATE)
                        .getString("weather_json", null)
                    cachedWeatherTemp = raw?.let {
                        runCatching { JSONObject(it).optDouble("tempC", Double.NaN).takeIf { d -> !d.isNaN() }?.toInt() }.getOrNull()
                    }
                }
                cachedWeatherTemp?.let { "☀ $it°C" } ?: "☀ —"
            }
            else -> ""
        }
    }

    private fun drawChronograph(
        canvas: Canvas, cx: Float, cy: Float, r: Float, zdt: ZonedDateTime,
        cfg: WatchFaceConfig, accent: Int, tf: Typeface, topText: String, ambient: Boolean
    ) {
        if (!ambient) {
            strokePaint.color = Color.argb(120, 148, 163, 184)
            for (i in 0 until 60) {
                val angle = Math.toRadians((i * 6 - 90).toDouble())
                val inner = if (i % 5 == 0) r * 0.80f else r * 0.86f
                strokePaint.strokeWidth = if (i % 5 == 0) r * 0.020f else r * 0.008f
                canvas.drawLine(
                    cx + (inner * cos(angle)).toFloat(), cy + (inner * sin(angle)).toFloat(),
                    cx + (r * 0.92f * cos(angle)).toFloat(), cy + (r * 0.92f * sin(angle)).toFloat(),
                    strokePaint
                )
            }
            cardPaint.color = Color.argb(30, 255, 255, 255)
            canvas.drawCircle(cx, cy + r * 0.42f, r * 0.22f, cardPaint)
            textPaint.typeface = tf
            textPaint.textSize = r * 0.11f
            textPaint.color = accent
            canvas.drawText(String.format(Locale.US, "%02d", zdt.second), cx, cy + r * 0.46f, textPaint)
        }
        drawAnalogSlotsAndHands(canvas, cx, cy, r, zdt, cfg, accent, tf, topText, "", "", ambient)
    }

    private fun drawMetropolitan(
        canvas: Canvas, cx: Float, cy: Float, r: Float, zdt: ZonedDateTime,
        cfg: WatchFaceConfig, accent: Int, tf: Typeface,
        topText: String, leftText: String, rightText: String, ambient: Boolean
    ) {
        textPaint.typeface = Typeface.create(tf, Typeface.BOLD)
        textPaint.textSize = r * 0.22f
        textPaint.color = if (ambient) Color.GRAY else accent
        canvas.drawText("12", cx, cy - r * 0.64f, textPaint)
        canvas.drawText("6", cx, cy + r * 0.80f, textPaint)
        canvas.drawText("9", cx - r * 0.72f, cy + r * 0.08f, textPaint)
        canvas.drawText("3", cx + r * 0.72f, cy + r * 0.08f, textPaint)
        drawAnalogSlotsAndHands(canvas, cx, cy, r, zdt, cfg, accent, tf, topText, leftText, rightText, ambient)
    }

    private fun drawActivityRings(
        canvas: Canvas, cx: Float, cy: Float, r: Float, zdt: ZonedDateTime,
        cfg: WatchFaceConfig, accent: Int, tf: Typeface,
        topText: String, snap: WatchTileSnapshot?, ambient: Boolean
    ) {
        if (!ambient) {
            val stepsPct = ((snap?.totalSteps ?: 0).toFloat() / (snap?.stepsGoal ?: 10000).coerceAtLeast(1000)).coerceIn(0.05f, 1f)
            val kcalPct = ((snap?.activeCalories ?: 0).toFloat() / (snap?.caloriesGoal ?: 500).coerceAtLeast(100)).coerceIn(0.05f, 1f)
            val waterPct = ((snap?.waterMl ?: 0).toFloat() / (snap?.waterGoalMl ?: 2200).coerceAtLeast(500)).coerceIn(0.05f, 1f)
            val rings = listOf(
                Triple(r * 0.86f, Color.parseColor("#FB7185"), stepsPct),
                Triple(r * 0.74f, Color.parseColor("#A3E635"), kcalPct),
                Triple(r * 0.62f, Color.parseColor("#38BDF8"), waterPct)
            )
            strokePaint.strokeCap = Paint.Cap.ROUND
            strokePaint.strokeWidth = r * 0.055f
            for ((rad, col, pct) in rings) {
                reusableOval.set(cx - rad, cy - rad, cx + rad, cy + rad)
                strokePaint.color = Color.argb(40, Color.red(col), Color.green(col), Color.blue(col))
                canvas.drawArc(reusableOval, -90f, 360f, false, strokePaint)
                strokePaint.color = col
                canvas.drawArc(reusableOval, -90f, 360f * pct, false, strokePaint)
            }
        }
        if (topText.isNotEmpty()) {
            textPaint.typeface = tf
            textPaint.textSize = r * 0.095f
            textPaint.color = if (ambient) Color.GRAY else Color.WHITE
            canvas.drawText(topText, cx, cy - r * 0.24f, textPaint)
        }
        val timeStr = formatTime(zdt, cfg.use24Hour, false)
        textPaint.typeface = Typeface.create(tf, Typeface.BOLD)
        textPaint.textSize = r * 0.34f * cfg.timeScale
        textPaint.color = if (ambient) Color.LTGRAY else Color.WHITE
        configureAmbientTextPaint(r, ambient)
        canvas.drawText(timeStr, cx, cy + r * 0.14f, textPaint)
        textPaint.style = Paint.Style.FILL
    }

    private fun drawDashboardPro(
        canvas: Canvas, cx: Float, cy: Float, r: Float, zdt: ZonedDateTime,
        cfg: WatchFaceConfig, accent: Int, tf: Typeface,
        topText: String, leftText: String, rightText: String, ambient: Boolean
    ) {
        if (topText.isNotEmpty()) {
            drawPill(canvas, cx, cy - r * 0.50f, r * 0.90f, r * 0.20f, topText, accent, tf, ambient)
        }
        val timeStr = formatTime(zdt, cfg.use24Hour, cfg.showSeconds && !ambient)
        textPaint.typeface = Typeface.create(tf, Typeface.BOLD)
        textPaint.textSize = r * 0.36f * cfg.timeScale
        textPaint.color = if (ambient) Color.LTGRAY else accent
        configureAmbientTextPaint(r, ambient)
        canvas.drawText(timeStr, cx, cy + r * 0.04f, textPaint)
        textPaint.style = Paint.Style.FILL
        if (!ambient) {
            if (leftText.isNotEmpty()) drawPill(canvas, cx - r * 0.35f, cy + r * 0.36f, r * 0.58f, r * 0.20f, leftText, accent, tf, false)
            if (rightText.isNotEmpty()) drawPill(canvas, cx + r * 0.35f, cy + r * 0.36f, r * 0.58f, r * 0.20f, rightText, accent, tf, false)
        }
    }

    companion object {
        val ALL_STYLES = listOf(
            "modular", "california", "infograph", "numeric_duo", "solar_glow",
            "minimal_analog", "chronograph", "metropolitan", "activity_rings", "dashboard_pro"
        )
        private val DEFAULT_ACCENT = Color.parseColor("#38BDF8")
        private val COLOR_GRAPHITE = Color.parseColor("#10131A")
        private val COLOR_DEEP_BLUE = Color.parseColor("#091326")
        private val COLOR_OBSIDIAN = Color.parseColor("#171110")
        private val TYPEFACE_ROUNDED = Typeface.create("sans-serif-rounded", Typeface.NORMAL)
        private val CALI_LABELS = arrayOf("12", "I", "II", "3", "IV", "V", "6", "VII", "VIII", "9", "X", "XI")
        private val FMT_24_SEC = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)
        private val FMT_24 = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
        private val FMT_12_SEC = DateTimeFormatter.ofPattern("h:mm:ss", Locale.US)
        private val FMT_12 = DateTimeFormatter.ofPattern("h:mm", Locale.US)
        private val FMT_DATE_RU = DateTimeFormatter.ofPattern("EEE, d MMM", Locale("ru"))
    }
}
