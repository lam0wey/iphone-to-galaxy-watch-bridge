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
import android.graphics.Typeface
import java.nio.ByteBuffer
import java.util.Locale
import kotlin.math.min

/**
 * High-DPI 360x360 RGB_565 Canvas renderer for Wear OS Tiles.
 * Produces crisp AMOLED cards, ambient glows, hatched normal bands,
 * gradient progress bars with notch markers, and concentric activity rings.
 */
object TileCanvasRenderer {
    const val SIZE_PX = 360

    private val BG_COLOR = Color.parseColor("#080A0F")
    private val CARD_BG = Color.parseColor("#141821")
    private val CARD_STROKE = Color.parseColor("#262D3D")
    private val TEXT_SECONDARY = Color.parseColor("#94A3B8")

    fun renderVitalsTile(snapshot: WatchTileSnapshot): ByteArray {
        val (bitmap, canvas) = createCanvas()
        val hasData = snapshot.vitalsItems.isNotEmpty()
        val outCount = snapshot.vitalsOutOfRange
        val glowColor = if (outCount > 0) Color.parseColor("#EA580C") else Color.parseColor("#2563EB")
        drawAmbientGlow(canvas, glowColor, if (outCount > 0) 95 else 75)

        val titlePaint = textPaint(22f, Color.WHITE, bold = true, align = Paint.Align.CENTER)
        val accentColor = when {
            !hasData -> Color.parseColor("#60A5FA")
            outCount > 0 -> Color.parseColor("#FB923C")
            else -> Color.parseColor("#60A5FA")
        }
        titlePaint.color = accentColor
        val header = when {
            !hasData -> "Показатели"
            outCount > 0 -> "$outCount вне нормы"
            else -> "В норме"
        }
        canvas.drawText(header, SIZE_PX / 2f, 56f, titlePaint)

        val slots = listOf(
            Triple("ЧСС", listOf("v_hr", "hr"), 0),
            Triple("HRV", listOf("v_hrv", "hrv"), 1),
            Triple("Дых", listOf("v_resp", "resp"), 2),
            Triple("Темп", listOf("v_temp", "temp"), 3),
            Triple("SpO2", listOf("v_spo2", "spo2"), 4)
        )

        val trackW = 42f
        val trackH = 186f
        val gap = 14f
        val totalW = slots.size * trackW + (slots.size - 1) * gap
        val startX = (SIZE_PX - totalW) / 2f
        val topY = 82f

        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val hatchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(36, 255, 255, 255)
            strokeWidth = 2f
        }
        val labelPaint = textPaint(15f, TEXT_SECONDARY, bold = false, align = Paint.Align.CENTER)

        slots.forEach { (label, keys, idx) ->
            val match = snapshot.vitalsItems.firstOrNull { it.id in keys }
            val left = startX + idx * (trackW + gap)
            val right = left + trackW
            val rect = RectF(left, topY, right, topY + trackH)

            trackPaint.color = when {
                match == null -> Color.parseColor("#141821")
                match.inRange -> Color.parseColor("#132033")
                else -> Color.parseColor("#2B1912")
            }
            canvas.drawRoundRect(rect, trackW / 2f, trackW / 2f, trackPaint)

            // Normal band (30%..70% of track)
            val bandTop = topY + trackH * 0.28f
            val bandBottom = topY + trackH * 0.72f
            canvas.save()
            val clipPath = Path().apply { addRoundRect(rect, trackW / 2f, trackW / 2f, Path.Direction.CW) }
            canvas.clipPath(clipPath)
            var y = bandTop - 16f
            while (y < bandBottom + 16f) {
                canvas.drawLine(left, y, right, y + 14f, hatchPaint)
                y += 9f
            }
            canvas.restore()

            val pos = match?.position ?: 0.5f
            val cy = topY + trackH * (1f - pos.coerceIn(0.12f, 0.88f))
            val cx = left + trackW / 2f

            if (match != null) {
                val bubbleColor = if (match.inRange) Color.parseColor("#38BDF8") else Color.parseColor("#FB923C")
                val bubbleGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        cx, cy, 24f,
                        intArrayOf(Color.argb(120, Color.red(bubbleColor), Color.green(bubbleColor), Color.blue(bubbleColor)), Color.TRANSPARENT),
                        null,
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawCircle(cx, cy, 24f, bubbleGlow)

                val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bubbleColor }
                canvas.drawCircle(cx, cy, 15f, bubblePaint)
                drawVitalSymbol(canvas, idx, cx, cy)
            } else {
                val dimBubble = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#2A3244")
                    style = Paint.Style.STROKE
                    strokeWidth = 2f
                }
                canvas.drawCircle(cx, cy, 13f, dimBubble)
            }
            canvas.drawText(label, cx, topY + trackH + 24f, labelPaint)
        }

        return bitmapToRgb565Bytes(bitmap)
    }

    fun renderRecoverySleepTile(snapshot: WatchTileSnapshot): ByteArray {
        val (bitmap, canvas) = createCanvas()
        drawAmbientGlow(canvas, Color.parseColor("#10B981"), 55)

        val cardLeft = 36f
        val cardRight = SIZE_PX - 36f

        // Top Card: Energy / Recovery
        val topRect = RectF(cardLeft, 52f, cardRight, 174f)
        drawGlassCard(canvas, topRect)
        canvas.drawText("Готовность", cardLeft + 18f, 80f, textPaint(15f, TEXT_SECONDARY, bold = true))
        canvas.drawText(
            snapshot.energyLabel,
            cardRight - 18f,
            80f,
            textPaint(13.5f, Color.parseColor("#4ADE80"), bold = true, align = Paint.Align.RIGHT)
        )

        val energyText = if (snapshot.energyScore > 0) "${snapshot.energyScore}" else "—"
        canvas.drawText(energyText, cardLeft + 18f, 126f, textPaint(42f, Color.WHITE, bold = true))
        canvas.drawText("/ 100", cardLeft + 92f, 124f, textPaint(15f, TEXT_SECONDARY))

        drawGradientBarWithMarker(
            canvas = canvas,
            left = cardLeft + 18f,
            top = 142f,
            right = cardRight - 18f,
            bottom = 158f,
            progress = (snapshot.energyScore / 100f).coerceIn(0f, 1f),
            colors = intArrayOf(Color.parseColor("#F59E0B"), Color.parseColor("#22C55E"), Color.parseColor("#10B981"))
        )

        // Bottom Card: Sleep
        val botRect = RectF(cardLeft, 190f, cardRight, 312f)
        drawGlassCard(canvas, botRect)
        canvas.drawText("Сон", cardLeft + 18f, 218f, textPaint(15f, TEXT_SECONDARY, bold = true))

        val scoreText = if (snapshot.sleepScore > 0) "Оценка ${snapshot.sleepScore}" else "Нет сна"
        canvas.drawText(
            scoreText,
            cardRight - 18f,
            218f,
            textPaint(13.5f, Color.parseColor("#A78BFA"), bold = true, align = Paint.Align.RIGHT)
        )

        val sleepText = if (snapshot.sleepMinutes > 0) {
            "${snapshot.sleepMinutes / 60}ч ${snapshot.sleepMinutes % 60}м"
        } else {
            "—"
        }
        canvas.drawText(sleepText, cardLeft + 18f, 264f, textPaint(36f, Color.WHITE, bold = true))

        val sleepProgress = if (snapshot.sleepScore > 0) {
            (snapshot.sleepScore / 100f).coerceIn(0f, 1f)
        } else {
            (snapshot.sleepMinutes / 480f).coerceIn(0f, 1f)
        }
        drawGradientBarWithMarker(
            canvas = canvas,
            left = cardLeft + 18f,
            top = 280f,
            right = cardRight - 18f,
            bottom = 296f,
            progress = sleepProgress,
            colors = intArrayOf(Color.parseColor("#6366F1"), Color.parseColor("#8B5CF6"), Color.parseColor("#C084FC"))
        )

        return bitmapToRgb565Bytes(bitmap)
    }

    fun renderCardioTile(snapshot: WatchTileSnapshot): ByteArray {
        val (bitmap, canvas) = createCanvas()
        drawAmbientGlow(canvas, Color.parseColor("#22C55E"), 55)

        val left = 42f
        val right = SIZE_PX - 42f

        canvas.drawText("КАРДИО • VO2 MAX", SIZE_PX / 2f, 58f, textPaint(15f, Color.parseColor("#4ADE80"), bold = true, align = Paint.Align.CENTER))
        canvas.drawText(snapshot.vo2MaxLevel, SIZE_PX / 2f, 80f, textPaint(14f, Color.parseColor("#38BDF8"), bold = true, align = Paint.Align.CENTER))

        val vo2Text = if (snapshot.vo2Max > 0) String.format(Locale.US, "%.1f", snapshot.vo2Max) else "—"
        canvas.drawText(vo2Text, left, 128f, textPaint(46f, Color.WHITE, bold = true))
        canvas.drawText("мл/кг/мин", left + 116f, 126f, textPaint(15f, TEXT_SECONDARY))

        // 5-segment VO2max bar
        val segColors = intArrayOf(
            Color.parseColor("#F43F5E"),
            Color.parseColor("#F97316"),
            Color.parseColor("#22C55E"),
            Color.parseColor("#38BDF8"),
            Color.parseColor("#8B5CF6")
        )
        val barTop = 148f
        val barBottom = 166f
        val segGap = 4f
        val segW = ((right - left) - segGap * 4) / 5f
        val segPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        segColors.forEachIndexed { idx, c ->
            segPaint.color = c
            val sLeft = left + idx * (segW + segGap)
            canvas.drawRoundRect(RectF(sLeft, barTop, sLeft + segW, barBottom), 5f, 5f, segPaint)
        }
        val vo2Norm = if (snapshot.vo2Max > 0) ((snapshot.vo2Max - 25.0) / 40.0).toFloat().coerceIn(0.05f, 0.95f) else 0.5f
        val markerX = left + (right - left) * vo2Norm
        val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeWidth = 4f }
        canvas.drawLine(markerX, barTop - 4f, markerX, barBottom + 4f, markerPaint)

        // Divider
        val divPaint = Paint().apply { color = CARD_STROKE; strokeWidth = 1.5f }
        canvas.drawLine(left, 198f, right, 198f, divPaint)

        // Bottom split: Resting HR & Latest HR
        canvas.drawText("Пульс покоя", left, 232f, textPaint(15f, TEXT_SECONDARY, bold = true))
        val rhrText = if (snapshot.restingHrBpm > 0) "${snapshot.restingHrBpm}" else "—"
        canvas.drawText(rhrText, left, 276f, textPaint(38f, Color.WHITE, bold = true))
        canvas.drawText("уд/мин", left + 62f, 274f, textPaint(15f, Color.parseColor("#FB7185")))

        canvas.drawText("Текущий", right, 232f, textPaint(15f, TEXT_SECONDARY, bold = true, align = Paint.Align.RIGHT))
        val hrText = if (snapshot.latestHrBpm > 0) "${snapshot.latestHrBpm}" else "—"
        canvas.drawText(hrText, right, 276f, textPaint(38f, Color.WHITE, bold = true, align = Paint.Align.RIGHT))

        return bitmapToRgb565Bytes(bitmap)
    }

    fun renderActivityWaterTile(snapshot: WatchTileSnapshot): ByteArray {
        val (bitmap, canvas) = createCanvas()
        drawAmbientGlow(canvas, Color.parseColor("#0EA5E9"), 55)

        val cx = 112f
        val cy = 152f
        val radii = floatArrayOf(68f, 50f, 32f)
        val colors = intArrayOf(
            Color.parseColor("#22C55E"), // Steps
            Color.parseColor("#F43F5E"), // Calories
            Color.parseColor("#38BDF8")  // Water
        )
        val progresses = floatArrayOf(
            (snapshot.totalSteps.toFloat() / snapshot.stepsGoal.coerceAtLeast(1)).coerceIn(0f, 1f),
            (snapshot.activeCalories.toFloat() / snapshot.caloriesGoal.coerceAtLeast(1)).coerceIn(0f, 1f),
            (snapshot.waterMl.toFloat() / snapshot.waterGoalMl.coerceAtLeast(1)).coerceIn(0f, 1f)
        )

        val ringTrack = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 12f
            strokeCap = Paint.Cap.ROUND
        }
        val ringFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 12f
            strokeCap = Paint.Cap.ROUND
        }

        radii.forEachIndexed { idx, r ->
            val c = colors[idx]
            ringTrack.color = Color.argb(48, Color.red(c), Color.green(c), Color.blue(c))
            val oval = RectF(cx - r, cy - r, cx + r, cy + r)
            canvas.drawArc(oval, 0f, 360f, false, ringTrack)

            ringFill.color = c
            val sweep = (progresses[idx] * 360f).coerceAtLeast(if (progresses[idx] > 0f) 8f else 0f)
            if (sweep > 0f) {
                canvas.drawArc(oval, -90f, sweep, false, ringFill)
            }
        }

        // Right-side readouts
        val textX = 200f
        canvas.drawText("ШАГИ", textX, 98f, textPaint(13f, Color.parseColor("#4ADE80"), bold = true))
        canvas.drawText("${snapshot.totalSteps}", textX, 124f, textPaint(24f, Color.WHITE, bold = true))

        canvas.drawText("ККАЛ", textX, 152f, textPaint(13f, Color.parseColor("#FB7185"), bold = true))
        canvas.drawText("${snapshot.activeCalories}", textX, 178f, textPaint(24f, Color.WHITE, bold = true))

        canvas.drawText("ВОДА", textX, 206f, textPaint(13f, Color.parseColor("#38BDF8"), bold = true))
        val waterText = if (snapshot.waterMl >= 1000) {
            String.format(Locale.US, "%.2f л", snapshot.waterMl / 1000f)
        } else {
            "${snapshot.waterMl} мл"
        }
        canvas.drawText(waterText, textX, 232f, textPaint(22f, Color.WHITE, bold = true))

        // Bottom pill button graphic (+250 мл)
        val pillRect = RectF(84f, 266f, SIZE_PX - 84f, 314f)
        val pillFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0C4A6E") }
        val pillStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            color = Color.parseColor("#38BDF8")
        }
        canvas.drawRoundRect(pillRect, 24f, 24f, pillFill)
        canvas.drawRoundRect(pillRect, 24f, 24f, pillStroke)
        canvas.drawText("+250 мл воды", SIZE_PX / 2f, 297f, textPaint(18f, Color.WHITE, bold = true, align = Paint.Align.CENTER))

        return bitmapToRgb565Bytes(bitmap)
    }

    private fun createCanvas(): Pair<Bitmap, Canvas> {
        val bitmap = Bitmap.createBitmap(SIZE_PX, SIZE_PX, Bitmap.Config.RGB_565)
        val canvas = Canvas(bitmap)
        canvas.drawColor(BG_COLOR)
        return bitmap to canvas
    }

    private fun drawAmbientGlow(canvas: Canvas, color: Int, alpha: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                SIZE_PX / 2f, SIZE_PX / 2f, SIZE_PX * 0.52f,
                intArrayOf(Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color)), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, SIZE_PX.toFloat(), SIZE_PX.toFloat(), paint)
    }

    private fun drawGlassCard(canvas: Canvas, rect: RectF) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CARD_BG }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            color = CARD_STROKE
        }
        canvas.drawRoundRect(rect, 22f, 22f, fill)
        canvas.drawRoundRect(rect, 22f, 22f, stroke)
    }

    private fun drawGradientBarWithMarker(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        progress: Float,
        colors: IntArray
    ) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1E2433") }
        canvas.drawRoundRect(RectF(left, top, right, bottom), 8f, 8f, bgPaint)

        val fillW = (right - left) * progress.coerceIn(0f, 1f)
        if (fillW > 4f) {
            val grad = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(left, top, right, top, colors, null, Shader.TileMode.CLAMP)
            }
            canvas.drawRoundRect(RectF(left, top, left + fillW, bottom), 8f, 8f, grad)
        }

        val markerX = (left + fillW).coerceIn(left + 4f, right - 4f)
        val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeWidth = 4f }
        canvas.drawLine(markerX, top - 3f, markerX, bottom + 3f, markerPaint)
    }

    private fun drawVitalSymbol(canvas: Canvas, idx: Int, cx: Float, cy: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#080A0F")
            style = Paint.Style.STROKE
            strokeWidth = 2.2f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        when (idx) {
            0 -> { // Heart
                val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#080A0F") }
                val path = Path().apply {
                    moveTo(cx, cy + 5.5f)
                    cubicTo(cx - 8f, cy, cx - 7f, cy - 6f, cx, cy - 2.2f)
                    cubicTo(cx + 7f, cy - 6f, cx + 8f, cy, cx, cy + 5.5f)
                }
                canvas.drawPath(path, fill)
            }
            1 -> { // HRV wave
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
            2 -> { // Resp
                canvas.drawLine(cx - 5f, cy - 3f, cx + 4f, cy - 3f, p)
                canvas.drawLine(cx - 6f, cy + 1f, cx + 6f, cy + 1f, p)
                canvas.drawLine(cx - 4f, cy + 5f, cx + 3f, cy + 5f, p)
            }
            3 -> { // Temp
                canvas.drawLine(cx, cy - 6f, cx, cy + 3f, p)
                val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#080A0F") }
                canvas.drawCircle(cx, cy + 4.5f, 3f, dot)
            }
            else -> { // SpO2 droplet
                val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#080A0F") }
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
    ): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
