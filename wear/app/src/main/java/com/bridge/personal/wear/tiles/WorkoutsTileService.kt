package com.bridge.personal.wear.tiles

import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.DimensionBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.bridge.personal.wear.ble.BridgeForegroundService
import com.bridge.personal.wear.ble.BridgeRepository
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

class WorkoutsTileService : TileService() {

    companion object {
        private const val ACT_RUN = "workout_running"
        private const val ACT_WALK = "workout_walking"
        private const val ACT_BIKE = "workout_cycling"
        private const val ACT_STRENGTH = "workout_strength"
    }

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val clicked = requestParams.currentState.lastClickableId
        val svc = BridgeForegroundService.activeInstance
        if (svc != null && clicked in listOf(ACT_RUN, ACT_WALK, ACT_BIKE, ACT_STRENGTH)) {
            if (BridgeRepository.isWorkoutActive.value) {
                svc.stopWorkout(measureRecovery = true)
            } else {
                val type = when (clicked) {
                    ACT_RUN -> "running"
                    ACT_WALK -> "walking"
                    ACT_BIKE -> "cycling"
                    else -> "strength"
                }
                svc.startWorkout(type)
            }
        }

        val snap = WatchTileStore.load(this)
        val gridOverlay = LayoutElementBuilders.Column.Builder()
            .setWidth(DimensionBuilders.expand())
            .setHeight(DimensionBuilders.expand())
            .addContent(spacer(1.0f))
            .addContent(
                LayoutElementBuilders.Row.Builder()
                    .setWidth(DimensionBuilders.expand())
                    .setHeight(DimensionBuilders.weight(1.4f))
                    .addContent(tapBox(ACT_RUN))
                    .addContent(tapBox(ACT_WALK))
                    .build()
            )
            .addContent(
                LayoutElementBuilders.Row.Builder()
                    .setWidth(DimensionBuilders.expand())
                    .setHeight(DimensionBuilders.weight(1.4f))
                    .addContent(tapBox(ACT_BIKE))
                    .addContent(tapBox(ACT_STRENGTH))
                    .build()
            )
            .addContent(spacer(0.9f))
            .build()

        val activeType = BridgeRepository.activeWorkoutType.value ?: ""
        val version = "${BridgeTileHelper.versionFor(snap)}_${BridgeRepository.isWorkoutActive.value}_$activeType"
        return Futures.immediateFuture(
            BridgeTileHelper.buildImageTile(this, version, bottomInteractiveOverlay = gridOverlay)
        )
    }

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> {
        val snap = WatchTileStore.load(this)
        val active = BridgeRepository.isWorkoutActive.value
        val activeType = BridgeRepository.activeWorkoutType.value
        val bytes = TileCanvasRenderer.renderWorkoutsTile(snap, active, activeType)
        val version = "${BridgeTileHelper.versionFor(snap)}_${active}_${activeType ?: ""}"
        return Futures.immediateFuture(
            BridgeTileHelper.buildRgb565Resources(version, bytes)
        )
    }

    private fun tapBox(id: String): LayoutElementBuilders.LayoutElement =
        LayoutElementBuilders.Box.Builder()
            .setWidth(DimensionBuilders.weight(1f))
            .setHeight(DimensionBuilders.expand())
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setClickable(
                        ModifiersBuilders.Clickable.Builder()
                            .setId(id)
                            .setOnClick(ActionBuilders.LoadAction.Builder().build())
                            .build()
                    )
                    .build()
            )
            .build()

    private fun spacer(weight: Float): LayoutElementBuilders.LayoutElement =
        LayoutElementBuilders.Spacer.Builder()
            .setWidth(DimensionBuilders.expand())
            .setHeight(DimensionBuilders.weight(weight))
            .build()
}
