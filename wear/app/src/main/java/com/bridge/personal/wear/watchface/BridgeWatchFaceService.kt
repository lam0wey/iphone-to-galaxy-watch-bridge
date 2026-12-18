package com.bridge.personal.wear.watchface

import android.graphics.Canvas
import android.graphics.Rect
import android.view.SurfaceHolder
import androidx.wear.watchface.CanvasType
import androidx.wear.watchface.ComplicationSlotsManager
import androidx.wear.watchface.DrawMode
import androidx.wear.watchface.Renderer
import androidx.wear.watchface.WatchFace
import androidx.wear.watchface.WatchFaceService
import androidx.wear.watchface.WatchFaceType
import androidx.wear.watchface.WatchState
import androidx.wear.watchface.style.CurrentUserStyleRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

class BridgeWatchFaceService : WatchFaceService() {

    override suspend fun createWatchFace(
        surfaceHolder: SurfaceHolder,
        watchState: WatchState,
        complicationSlotsManager: ComplicationSlotsManager,
        currentUserStyleRepository: CurrentUserStyleRepository
    ): WatchFace {
        val renderer = BridgeCanvasRenderer(
            surfaceHolder = surfaceHolder,
            currentUserStyleRepository = currentUserStyleRepository,
            watchState = watchState
        )
        return WatchFace(
            watchFaceType = WatchFaceType.DIGITAL,
            renderer = renderer
        )
    }

    private class EmptySharedAssets : Renderer.SharedAssets {
        override fun onDestroy() {}
    }

    private inner class BridgeCanvasRenderer(
        surfaceHolder: SurfaceHolder,
        currentUserStyleRepository: CurrentUserStyleRepository,
        private val watchState: WatchState
    ) : Renderer.CanvasRenderer2<EmptySharedAssets>(
        surfaceHolder = surfaceHolder,
        currentUserStyleRepository = currentUserStyleRepository,
        watchState = watchState,
        canvasType = CanvasType.HARDWARE,
        interactiveDrawModeUpdateDelayMillis = 60_000L,
        clearWithBackgroundTintBeforeRenderingHighlightLayer = false
    ) {
        private val rendererEngine = BridgeWatchFaceRenderer()
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        init {
            scope.launch {
                WatchFaceConfigStore.configFlow.collect {
                    if (renderParameters.drawMode == DrawMode.INTERACTIVE) {
                        invalidate()
                    }
                }
            }
            scope.launch {
                while (isActive) {
                    delay(1000L)
                    val cfg = WatchFaceConfigStore.load(applicationContext)
                    val needsSeconds = cfg.showSeconds && cfg.style != "numeric_duo"
                    val isVisible = watchState.isVisible.value != false
                    if (needsSeconds && isVisible && renderParameters.drawMode == DrawMode.INTERACTIVE) {
                        invalidate()
                    }
                }
            }
        }

        override suspend fun createSharedAssets(): EmptySharedAssets = EmptySharedAssets()

        override fun onDestroy() {
            scope.cancel()
            super.onDestroy()
        }

        override fun render(
            canvas: Canvas,
            bounds: Rect,
            zonedDateTime: ZonedDateTime,
            sharedAssets: EmptySharedAssets
        ) {
            val cfg = WatchFaceConfigStore.load(applicationContext)
            val isAmbient = renderParameters.drawMode == DrawMode.AMBIENT
            rendererEngine.render(
                context = applicationContext,
                canvas = canvas,
                bounds = bounds,
                zdt = zonedDateTime,
                config = cfg,
                isAmbient = isAmbient,
                hasBurnInProtection = watchState.hasBurnInProtection,
                hasLowBitAmbient = watchState.hasLowBitAmbient
            )
        }

        override fun renderHighlightLayer(
            canvas: Canvas,
            bounds: Rect,
            zonedDateTime: ZonedDateTime,
            sharedAssets: EmptySharedAssets
        ) {
        }
    }
}
