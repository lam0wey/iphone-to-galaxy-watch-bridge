package com.bridge.personal.wear.tiles

import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

class RecoverySleepTileService : TileService() {
    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val snap = WatchTileStore.load(this)
        return Futures.immediateFuture(
            BridgeTileHelper.buildImageTile(this, BridgeTileHelper.versionFor(snap))
        )
    }

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> {
        val snap = WatchTileStore.load(this)
        val bytes = TileCanvasRenderer.renderRecoverySleepTile(snap)
        return Futures.immediateFuture(
            BridgeTileHelper.buildRgb565Resources(BridgeTileHelper.versionFor(snap), bytes)
        )
    }
}
