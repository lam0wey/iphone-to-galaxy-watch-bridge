package com.bridge.personal.wear.tiles

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import java.nio.ByteBuffer
import java.util.Locale

/**
 * Flagship 450x450 RGB_565 Canvas renderer inspired by One UI 6 Watch and watchOS 11.
 * Uses pure #000000 OLED background, bezel-hugging arcs, smooth gradients, and tabular typography.
 */
object TileCanvasRenderer {
    const val SIZE_PX = 450

    private val BG_OLED = Color.BLACK
    private val SURFACE_DARK = Color.parseColor("#13161E")
    private val SURFACE_STROKE = Color.parseColor("#242A38")
    private val TEXT_MUTED = Color.parseColor("#8E9AAF")

    fun renderVitalsTile(snapshot: WatchTileSnapshot): ByteArray {
        val (bitmap, canvas) = createCanvas()
        val hasData = snapshot.vitalsItems.isNotEmpty()
        val outCount = snapshot.vitalsOutOfRange
        val accent = if (outCount > 0) Color.parseColor("#FB923C") else Color.parseColor("#60A5FA")

        // Soft top-bezel radial wash
        val wash = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            shader = RadialGradient(
                SIZE_PX / 2f, 60f, 240f,
                intArrayOf(Color.argb(if (outCount > 0) 75 else 60, Color.red(accent), Color.green(accent), Color.blue(accent)), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, SIZE_PX.toFloat(), SIZE_PX.toFloat(), wash)

        // Top status dot + header
        val headerText = when {
            !hasData -> "Показатели"
            outCount > 0 -> "$outCount вне нормы"
            else -> "В норме"
        }
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        val hPaint = textPaint(24f, Color.WHITE, bold = true, align = Paint.Align.CENTER)
        val textW = hPaint.measureText(headerText)
        canvas.drawCircle(SIZE_PX / 2f - textW / 2f - 14f, 65f, 5f, dotPaint)
        canvas.drawText(headerText, SIZE_PX / 2f + 4f, 73f, hPaint)

        val slots = listOf(
            Triple("ЧСС", listOf("v_hr", "hr"), 0),
            Triple("ВСР", listOf("v_hrv", "hrv"), 1),
            Triple("Дых", listOf("v_resp", "resp"), 2),
            Triple("Темп", listOf("v_temp", "temp"), 3),
            Triple("SpO2", listOf("v_spo2", "spo2"), 4)
        )

        val trackW = 46f
        val trackH = 224f
        val gap = 16f
        val totalW = slots.size * trackW + (slots.size - 1) * gap
        val startX = (SIZE_PX - totalW) / 2f
        val topY = 108f

        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val labelPaint = textPaint(16f, TEXT_MUTED, bold = false, align = Paint.Align.CENTER)

        slots.forEach { (label, keys, idx) ->
            val match = snapshot.vitalsItems.firstOrNull { it.id in keys }
            val left = startX + idx * (trackW + gap)
            val right = left + trackW
            val rect = RectF(left, topY, right, topY + trackH)

            trackPaint.color = when {
                match == null -> Color.parseColor("#11141C")
                match.inRange -> Color.parseColor("#101D2E")
                else -> Color.parseColor("#291710")
            }
            canvas.drawRoundRect(rect, trackW / 2f, trackW / 2f, trackPaint)

            // Translucent typical-range band (no noisy hatch)
            val bandRect = RectF(left + 4f, topY + trackH * 0.30f, right - 4f, topY + trackH * 0.72f)
            bandPaint.color = when {
                match == null -> Color.argb(18, 255, 255, 255)
                match.inRange -> Color.argb(42, 56, 189, 248)
                else -> Color.argb(38, 251, 146, 60)
            }
            canvas.drawRoundRect(bandRect, 18f, 18f, bandPaint)

            // Top icon inside capsule
            val cx = left + trackW / 2f
            drawVitalSymbol(canvas, idx, cx, topY + 24f, Color.parseColor("#CBD5E1"))

            // Glowing ring indicator dot
            val pos = match?.position ?: 0.5f
            val cy = topY + 46f + (trackH - 64f) * (1f - pos.coerceIn(0.10f, 0.90f))
            if (match != null) {
                val bubbleColor = if (match.inRange) Color.parseColor("#38BDF8") else Color.parseColor("#FB923C")
                val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        cx, cy, 26f,
                        intArrayOf(Color.argb(130, Color.red(bubbleColor), Color.green(bubbleColor), Color.blue(bubbleColor)), Color.TRANSPARENT),
                        null,
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawCircle(cx, cy, 26f, glow)
                val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = bubbleColor
                    style = Paint.Style.STROKE
                    strokeWidth = 5f
                }
                val centerDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
                canvas.drawCircle(cx, cy, 11f, ring)
                canvas.drawCircle(cx, cy, 4f, centerDot)
            } else {
                val dimRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#2A3244")
                    style = Paint.Style.STROKE
                    strokeWidth = 2.5f
                }
                canvas.drawCircle(cx, cy, 9f, dimRing)
            }
            canvas.drawText(label, cx, topY + trackH + 26f, labelPaint)
        }

        return bitmapToRgb565Bytes(bitmap)
    }

    fun renderRecoverySleepTile(snapshot: WatchTileSnapshot): ByteArray {
        val (bitmap, canvas) = createCanvas()
        val cx = SIZE_PX / 2f
        val cy = SIZE_PX / 2f
        val radius = 196f
        val oval = RectF(cx - radius, cy - radius, cx + radius, cy + radius)

        // 270-degree bezel-hugging arc track (135° to 405°)
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#141C24")
            style = Paint.Style.STROKE
            strokeWidth = 18f
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawArc(oval, 135f, 270f, false, trackPaint)

        val progress = (snapshot.energyScore / 100f).coerceIn(0f, 1f)
        if (progress > 0f) {
            val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 18f
                strokeCap = Paint.Cap.ROUND
                shader = SweepGradient(
                    cx, cy,
                    intArrayOf(
                        Color.parseColor("#2DD4BF"),
                        Color.parseColor("#22C55E"),
                        Color.parseColor("#10B981"),
                        Color.parseColor("#2DD4BF")
                    ),
                    null
                )
            }
            canvas.drawArc(oval, 135f, (270f * progress).coerceAtLeast(8f), false, arcPaint)
        }

        // Huge centered Energy Score
        val scoreText = if (snapshot.energyScore > 0) "${snapshot.energyScore}" else "—"
        canvas.drawText(scoreText, cx, 198f, textPaint(92f, Color.WHITE, bold = true, align = Paint.Align.CENTER))

        // Tinted pill badge
        val badgeText = if (snapshot.energyScore > 0) snapshot.energyLabel else "Готовность"
        val badgePaint = textPaint(18f, Color.parseColor("#4ADE80"), bold = true, align = Paint.Align.CENTER)
        val bw = (badgePaint.measureText(badgeText) + 34f).coerceAtLeast(130f)
        val badgeRect = RectF(cx - bw / 2f, 218f, cx + bw / 2f, 254f)
        val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0D281E") }
        canvas.drawRoundRect(badgeRect, 18f, 18f, badgeBg)
        canvas.drawText(badgeText, cx, 242f, badgePaint)

        // Bottom curved Sleep Stadium Pill with 4-color stage bar
        val pillRect = RectF(86f, 286f, SIZE_PX - 86f, 366f)
        val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SURFACE_DARK }
        val pillStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = SURFACE_STROKE
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        canvas.drawRoundRect(pillRect, 40f, 40f, pillBg)
        canvas.drawRoundRect(pillRect, 40f, 40f, pillStroke)

        // Moon icon
        val moonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#818CF8") }
        canvas.drawCircle(122f, 326f, 12f, moonPaint)
        val cutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SURFACE_DARK }
        canvas.drawCircle(127f, 322f, 10f, cutPaint)

        val sleepStr = if (snapshot.sleepMinutes > 0) {
            "${snapshot.sleepMinutes / 60}ч ${snapshot.sleepMinutes % 60}м"
        } else {
            "Нет сна"
        }
        canvas.drawText(sleepStr, 148f, 320f, textPaint(22f, Color.WHITE, bold = true))

        // 4-color sleep stage mini-bar
        val barLeft = 148f
        val barRight = SIZE_PX - 114f
        val barTop = 334f
        val barBot = 344f
        val barW = barRight - barLeft
        val deep = if (snapshot.sleepDeepPct > 0f) snapshot.sleepDeepPct else 0.22f
        val light = if (snapshot.sleepLightPct > 0f) snapshot.sleepLightPct else 0.48f
        val rem = if (snapshot.sleepRemPct > 0f) snapshot.sleepRemPct else 0.22f
        val awake = if (snapshot.sleepAwakePct > 0f) snapshot.sleepAwakePct else 0.08f
        val stageSpecs = listOf(
            deep to Color.parseColor("#6366F1"),
            light to Color.parseColor("#38BDF8"),
            rem to Color.parseColor("#A855F7"),
            awake to Color.parseColor("#FB923C")
        )
        var sx = barLeft
        val stagePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        stageSpecs.forEach { (pct, col) ->
            val sw = (barW * pct).coerceAtLeast(6f)
            stagePaint.color = col
            canvas.drawRoundRect(RectF(sx, barTop, (sx + sw - 3f).coerceAtMost(barRight), barBot), 4f, 4f, stagePaint)
            sx += sw
        }

        return bitmapToRgb565Bytes(bitmap)
    }

    fun renderCardioTile(snapshot: WatchTileSnapshot): ByteArray {
        val (bitmap, canvas) = createCanvas()
        val cx = SIZE_PX / 2f
        val cy = SIZE_PX / 2f
        val radius = 196f
        val oval = RectF(cx - radius, cy - radius, cx + radius, cy + radius)

        // 5-segment curved bezel arc along top 210° (165° to 375°)
        val segColors = intArrayOf(
            Color.parseColor("#F43F5E"),
            Color.parseColor("#F97316"),
            Color.parseColor("#22C55E"),
            Color.parseColor("#38BDF8"),
            Color.parseColor("#A855F7")
        )
        val segPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 14f
            strokeCap = Paint.Cap.ROUND
        }
        val totalSweep = 210f
        val segGap = 6f
        val segSweep = (totalSweep - segGap * 4) / 5f
        segColors.forEachIndexed { idx, col ->
            segPaint.color = col
            val startAngle = 165f + idx * (segSweep + segGap)
            canvas.drawArc(oval, startAngle, segSweep, false, segPaint)
        }

        // Glowing white marker dot on the arc
        val vo2Norm = if (snapshot.vo2Max > 0) ((snapshot.vo2Max - 25.0) / 40.0).toFloat().coerceIn(0.05f, 0.95f) else 0.5f
        val markerDeg = 165f + totalSweep * vo2Norm
        val markerRad = Math.toRadians(markerDeg.toDouble())
        val mx = (cx + radius * kotlin.math.cos(markerRad)).toFloat()
        val my = (cy + radius * kotlin.math.sin(markerRad)).toFloat()
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(mx, my, 18f, intArrayOf(Color.argb(170, 255, 255, 255), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
        }
        canvas.drawCircle(mx, my, 18f, glow)
        canvas.drawCircle(mx, my, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })

        // Center VO2 Max
        val vo2Text = if (snapshot.vo2Max > 0) String.format(Locale.US, "%.1f", snapshot.vo2Max) else "—"
        canvas.drawText(vo2Text, cx, 212f, textPaint(76f, Color.WHITE, bold = true, align = Paint.Align.CENTER))
        canvas.drawText("VO2 MAX • мл/кг/мин", cx, 242f, textPaint(16f, TEXT_MUTED, bold = true, align = Paint.Align.CENTER))

        // Two sleek bottom pill sub-cards
        val pillY1 = 276f
        val pillY2 = 348f
        drawSubPill(
            canvas = canvas,
            rect = RectF(66f, pillY1, cx - 8f, pillY2),
            label = "Покой",
            value = if (snapshot.restingHrBpm > 0) "${snapshot.restingHrBpm}" else "—",
            accent = Color.parseColor("#FB7185"),
            isHeart = true
        )
        drawSubPill(
            canvas = canvas,
            rect = RectF(cx + 8f, pillY1, SIZE_PX - 66f, pillY2),
            label = "Пульс",
            value = if (snapshot.latestHrBpm > 0) "${snapshot.latestHrBpm}" else "—",
            accent = Color.parseColor("#38BDF8"),
            isHeart = false
        )

        return bitmapToRgb565Bytes(bitmap)
    }

    fun renderActivityWaterTile(snapshot: WatchTileSnapshot): ByteArray {
        val (bitmap, canvas) = createCanvas()
        val cx = 142f
        val cy = 194f
        val radii = floatArrayOf(82f, 60f, 38f)
        val colors = intArrayOf(
            Color.parseColor("#22C55E"),
            Color.parseColor("#F43F5E"),
            Color.parseColor("#38BDF8")
        )
        val progresses = floatArrayOf(
            (snapshot.totalSteps.toFloat() / snapshot.stepsGoal.coerceAtLeast(1)).coerceIn(0f, 1f),
            (snapshot.activeCalories.toFloat() / snapshot.caloriesGoal.coerceAtLeast(1)).coerceIn(0f, 1f),
            (snapshot.waterMl.toFloat() / snapshot.waterGoalMl.coerceAtLeast(1)).coerceIn(0f, 1f)
        )

        val ringTrack = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 14f
            strokeCap = Paint.Cap.ROUND
        }
        val ringFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 14f
            strokeCap = Paint.Cap.ROUND
        }

        radii.forEachIndexed { idx, r ->
            val c = colors[idx]
            ringTrack.color = Color.argb(46, Color.red(c), Color.green(c), Color.blue(c))
            val oval = RectF(cx - r, cy - r, cx + r, cy + r)
            canvas.drawArc(oval, 0f, 360f, false, ringTrack)

            ringFill.color = c
            val sweep = (progresses[idx] * 360f).coerceAtLeast(if (progresses[idx] > 0f) 10f else 0f)
            if (sweep > 0f) {
                canvas.drawArc(oval, -90f, sweep, false, ringFill)
            }
        }

        // Right-side tabular numbers
        val tx = 252f
        canvas.drawText("ШАГИ", tx, 126f, textPaint(14f, Color.parseColor("#4ADE80"), bold = true))
        canvas.drawText("${snapshot.totalSteps}", tx, 158f, textPaint(30f, Color.WHITE, bold = true))

        canvas.drawText("ККАЛ", tx, 192f, textPaint(14f, Color.parseColor("#FB7185"), bold = true))
        canvas.drawText("${snapshot.activeCalories}", tx, 224f, textPaint(30f, Color.WHITE, bold = true))

        canvas.drawText("ВОДА", tx, 258f, textPaint(14f, Color.parseColor("#38BDF8"), bold = true))
        val waterText = if (snapshot.waterMl >= 1000) {
            String.format(Locale.US, "%.2f л", snapshot.waterMl / 1000f)
        } else {
            "${snapshot.waterMl} мл"
        }
        canvas.drawText(waterText, tx, 290f, textPaint(26f, Color.WHITE, bold = true))

        // Tactile bottom pill (+250 мл)
        val pillRect = RectF(132f, 336f, SIZE_PX - 132f, 386f)
        val pillFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0D2336") }
        val pillStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            color = Color.parseColor("#38BDF8")
        }
        canvas.drawRoundRect(pillRect, 25f, 25f, pillFill)
        canvas.drawRoundRect(pillRect, 25f, 25f, pillStroke)
        canvas.drawText("+250 мл", SIZE_PX / 2f, 368f, textPaint(20f, Color.WHITE, bold = true, align = Paint.Align.CENTER))

        return bitmapToRgb565Bytes(bitmap)
    }

    fun renderWorkoutsTile(
        snapshot: WatchTileSnapshot,
        isActive: Boolean,
        activeType: String?
    ): ByteArray {
        val (bitmap, canvas) = createCanvas()
        val cx = SIZE_PX / 2f

        val title = if (isActive) "АКТИВНА • ${localizeWorkout(activeType)}" else "ТРЕНИРОВКИ"
        val titleCol = if (isActive) Color.parseColor("#4ADE80") else TEXT_MUTED
        canvas.drawText(title, cx, 66f, textPaint(17f, titleCol, bold = true, align = Paint.Align.CENTER))

        val buttons = listOf(
            Triple("Бег", "running", Color.parseColor("#22C55E")),
            Triple("Ходьба", "walking", Color.parseColor("#38BDF8")),
            Triple("Вело", "cycling", Color.parseColor("#F59E0B")),
            Triple("Силовая", "strength", Color.parseColor("#F43F5E"))
        )

        val btnW = 148f
        val btnH = 88f
        val gap = 16f
        val startX = cx - btnW - gap / 2f
        val startY = 104f

        buttons.forEachIndexed { idx, (label, type, col) ->
            val colIdx = idx % 2
            val rowIdx = idx / 2
            val left = startX + colIdx * (btnW + gap)
            val top = startY + rowIdx * (btnH + gap)
            val rect = RectF(left, top, left + btnW, top + btnH)
            val selected = isActive && activeType == type

            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (selected) Color.argb(55, Color.red(col), Color.green(col), Color.blue(col)) else SURFACE_DARK
            }
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = if (selected) 2.5f else 1.5f
                color = if (selected) col else SURFACE_STROKE
            }
            canvas.drawRoundRect(rect, 28f, 28f, fill)
            canvas.drawRoundRect(rect, 28f, 28f, stroke)

            val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col }
            canvas.drawCircle(left + 26f, top + btnH / 2f, 7f, dot)
            val sub = if (selected) "Стоп" else label
            canvas.drawText(sub, left + 44f, top + btnH / 2f + 7f, textPaint(21f, Color.WHITE, bold = true))
        }

        // Bottom last workout pill
        val lastText = if (snapshot.lastWorkoutMins > 0) {
            val t = localizeWorkout(snapshot.lastWorkoutType)
            val hrPart = if (snapshot.lastWorkoutAvgHr > 0) " • ♥${snapshot.lastWorkoutAvgHr}" else ""
            "$t: ${snapshot.lastWorkoutMins}м • ${snapshot.lastWorkoutKcal}ккал$hrPart"
        } else {
            "Нажмите для старта"
        }
        val botRect = RectF(74f, 326f, SIZE_PX - 74f, 372f)
        canvas.drawRoundRect(botRect, 23f, 23f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SURFACE_DARK })
        canvas.drawText(lastText, cx, 355f, textPaint(16f, TEXT_MUTED, bold = true, align = Paint.Align.CENTER))

        return bitmapToRgb565Bytes(bitmap)
    }

    private fun localizeWorkout(type: String?): String = when (type) {
        "running" -> "Бег"
        "walking" -> "Ходьба"
        "cycling" -> "Вело"
        "strength" -> "Силовая"
        else -> "Спорт"
    }

    private fun drawSubPill(
        canvas: Canvas,
        rect: RectF,
        label: String,
        value: String,
        accent: Int,
        isHeart: Boolean
    ) {
        canvas.drawRoundRect(rect, 28f, 28f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SURFACE_DARK })
        canvas.drawRoundRect(
            rect, 28f, 28f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = SURFACE_STROKE
                style = Paint.Style.STROKE
                strokeWidth = 1.5f
            }
        )
        val ix = rect.left + 28f
        val iy = rect.centerY()
        if (isHeart) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
            val path = Path().apply {
                moveTo(ix, iy + 7f)
                cubicTo(ix - 10f, iy, ix - 9f, iy - 8f, ix, iy - 3f)
                cubicTo(ix + 9f, iy - 8f, ix + 10f, iy, ix, iy + 7f)
            }
            canvas.drawPath(path, p)
        } else {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accent
                style = Paint.Style.STROKE
                strokeWidth = 2.5f
                strokeCap = Paint.Cap.ROUND
            }
            val path = Path().apply {
                moveTo(ix - 9f, iy)
                lineTo(ix - 4f, iy)
                lineTo(ix - 1f, iy - 7f)
                lineTo(ix + 2f, iy + 7f)
                lineTo(ix + 5f, iy)
                lineTo(ix + 9f, iy)
            }
            canvas.drawPath(path, p)
        }
        canvas.drawText(label, rect.left + 50f, rect.top + 26f, textPaint(14f, TEXT_MUTED, bold = true))
        canvas.drawText(value, rect.left + 50f, rect.top + 56f, textPaint(26f, Color.WHITE, bold = true))
    }

    private fun createCanvas(): Pair<Bitmap, Canvas> {
        val bitmap = Bitmap.createBitmap(SIZE_PX, SIZE_PX, Bitmap.Config.RGB_565)
        val canvas = Canvas(bitmap)
        canvas.drawColor(BG_OLED)
        return bitmap to canvas
    }

    private fun drawVitalSymbol(canvas: Canvas, idx: Int, cx: Float, cy: Float, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = 2.2f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        when (idx) {
            0 -> {
                val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
                val path = Path().apply {
                    moveTo(cx, cy + 6f)
                    cubicTo(cx - 8f, cy, cx - 7f, cy - 6f, cx, cy - 2f)
                    cubicTo(cx + 7f, cy - 6f, cx + 8f, cy, cx, cy + 6f)
                }
                canvas.drawPath(path, fill)
            }
            1 -> {
                val path = Path().apply {
                    moveTo(cx - 7f, cy)
                    lineTo(cx - 3f, cy)
                    lineTo(cx - 1f, cy - 5f)
                    lineTo(cx + 2f, cy + 5f)
                    lineTo(cx + 4f, cy)
                    lineTo(cx + 7f, cy)
                }
                canvas.drawPath(path, p)
            }
            2 -> {
                canvas.drawLine(cx - 5f, cy - 3f, cx + 4f, cy - 3f, p)
                canvas.drawLine(cx - 6f, cy + 1f, cx + 6f, cy + 1f, p)
                canvas.drawLine(cx - 4f, cy + 5f, cx + 3f, cy + 5f, p)
            }
            3 -> {
                canvas.drawLine(cx, cy - 6f, cx, cy + 3f, p)
                canvas.drawCircle(cx, cy + 4.5f, 3f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
            }
            else -> {
                val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
                val path = Path().apply {
                    moveTo(cx, cy - 6.5f)
                    cubicTo(cx + 6f, cy + 1f, cx + 5f, cy + 6.5f, cx, cy + 6.5f)
                    cubicTo(cx - 5f, cy + 6.5f, cx - 6f, cy + 1f, cx, cy - 6.5f)
                }
                canvas.drawPath(path, fill)
            }
        }
    }

    private fun textPaint(
        size: Float,
        color: Int,
        bold: Boolean = false,
        align: Paint.Align = Paint.Align.LEFT
    ): Paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
        textSize = size
        this.color = color
        textAlign = align
        typeface = if (bold) Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) else Typeface.SANS_SERIF
    }

    private fun bitmapToRgb565Bytes(bitmap: Bitmap): ByteArray {
        val buf = ByteBuffer.allocate(bitmap.byteCount)
        bitmap.copyPixelsToBuffer(buf)
        bitmap.recycle()
        return buf.array()
    }
}
