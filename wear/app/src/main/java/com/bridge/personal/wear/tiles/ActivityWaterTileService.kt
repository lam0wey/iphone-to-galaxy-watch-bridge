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
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

class ActivityWaterTileService : TileService() {

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        if (requestParams.currentState.lastClickableId == BridgeTileHelper.ACTION_ADD_WATER_250) {
            val svc = BridgeForegroundService.activeInstance
            if (svc != null) {
                svc.logWaterFromWatch(250, requestTileUpdate = false)
            } else {
                WatchTileStore.incrementLocalWater(this, 250)
            }
        }
        val snap = WatchTileStore.load(this)
        val waterTapZone = LayoutElementBuilders.Column.Builder()
            .setWidth(DimensionBuilders.expand())
            .setHeight(DimensionBuilders.expand())
            .addContent(
                LayoutElementBuilders.Spacer.Builder()
                    .setWidth(DimensionBuilders.expand())
                    .setHeight(DimensionBuilders.weight(2.6f))
                    .build()
            )
            .addContent(
                LayoutElementBuilders.Box.Builder()
                    .setWidth(DimensionBuilders.expand())
                    .setHeight(DimensionBuilders.weight(1.0f))
                    .setModifiers(
                        ModifiersBuilders.Modifiers.Builder()
                            .setClickable(
                                ModifiersBuilders.Clickable.Builder()
                                    .setId(BridgeTileHelper.ACTION_ADD_WATER_250)
                                    .setOnClick(ActionBuilders.LoadAction.Builder().build())
                                    .build()
                            )
                            .build()
                    )
                    .build()
            )
            .build()

        return Futures.immediateFuture(
            BridgeTileHelper.buildImageTile(
                context = this,
                resourcesVersion = BridgeTileHelper.versionFor(snap),
                bottomInteractiveOverlay = waterTapZone
            )
        )
    }

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> {
        val snap = WatchTileStore.load(this)
        val bytes = TileCanvasRenderer.renderActivityWaterTile(snap)
        return Futures.immediateFuture(
            BridgeTileHelper.buildRgb565Resources(BridgeTileHelper.versionFor(snap), bytes)
        )
    }
}
