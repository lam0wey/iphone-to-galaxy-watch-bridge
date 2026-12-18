package com.bridge.personal.wear.ui

import android.graphics.Rect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Icon
import com.bridge.personal.wear.watchface.BridgeWatchFaceRenderer
import com.bridge.personal.wear.watchface.WatchFaceConfigStore
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.time.ZonedDateTime

@Composable
fun WatchFaceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val config by WatchFaceConfigStore.configFlow.collectAsState()
    val renderer = remember { BridgeWatchFaceRenderer() }
    var now by remember { mutableStateOf(ZonedDateTime.now()) }
    var showControls by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        WatchFaceConfigStore.load(context)
    }

    LaunchedEffect(config.showSeconds, config.style) {
        while (true) {
            now = ZonedDateTime.now()
            val delayMs = if (config.showSeconds && config.style != "numeric_duo") 1000L else 15_000L
            delay(delayMs)
        }
    }

    fun cycleStyle(delta: Int) {
        val styles = BridgeWatchFaceRenderer.ALL_STYLES
        val idx = styles.indexOf(config.style).coerceAtLeast(0)
        val next = styles[(idx + delta + styles.size) % styles.size]
        val obj = JSONObject()
            .put("style", next)
            .put("theme", config.theme)
            .put("accentHex", config.accentHex)
            .put("font", config.font)
            .put("timeScale", config.timeScale.toDouble())
            .put("showSeconds", config.showSeconds)
            .put("use24Hour", config.use24Hour)
            .put("topSlot", config.topSlot)
            .put("leftSlot", config.leftSlot)
            .put("rightSlot", config.rightSlot)
        WatchFaceConfigStore.saveFromJson(context, obj)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable { showControls = !showControls }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val bounds = Rect(0, 0, size.width.toInt(), size.height.toInt())
            drawIntoCanvas { canvas ->
                renderer.render(
                    context = context,
                    canvas = canvas.nativeCanvas,
                    bounds = bounds,
                    zdt = now,
                    config = config,
                    isAmbient = false
                )
            }
        }

        if (showControls) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp, start = 24.dp, end = 24.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color.White.opacityCompat(0.18f))
                        .clickable { cycleStyle(-1) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "Prev", tint = Color.White, modifier = Modifier.size(18.dp))
                }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color.White.opacityCompat(0.22f))
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White, modifier = Modifier.size(18.dp))
                }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color.White.opacityCompat(0.18f))
                        .clickable { cycleStyle(1) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.ChevronRight, contentDescription = "Next", tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

private fun Color.opacityCompat(alpha: Float): Color = this.copy(alpha = alpha)
