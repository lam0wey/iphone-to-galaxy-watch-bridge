package com.bridge.personal.wear.tiles

import android.content.Context
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.DimensionBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import com.bridge.personal.wear.MainActivity

internal object BridgeTileHelper {
    const val IMAGE_ID = "tile_canvas_img"
    const val ACTION_OPEN_APP = "open_main_app"
    const val ACTION_ADD_WATER_250 = "add_water_250"

    fun buildOpenAppClickable(context: Context): ModifiersBuilders.Clickable {
        val launch = ActionBuilders.LaunchAction.Builder()
            .setAndroidActivity(
                ActionBuilders.AndroidActivity.Builder()
                    .setPackageName(context.packageName)
                    .setClassName(MainActivity::class.java.name)
                    .build()
            )
            .build()
        return ModifiersBuilders.Clickable.Builder()
            .setId(ACTION_OPEN_APP)
            .setOnClick(launch)
            .build()
    }

    fun buildImageTile(
        context: Context,
        resourcesVersion: String,
        bottomInteractiveOverlay: LayoutElementBuilders.LayoutElement? = null
    ): TileBuilders.Tile {
        val rootBox = LayoutElementBuilders.Box.Builder()
            .setWidth(DimensionBuilders.expand())
            .setHeight(DimensionBuilders.expand())
            .addContent(
                LayoutElementBuilders.Image.Builder()
                    .setResourceId(IMAGE_ID)
                    .setWidth(DimensionBuilders.expand())
                    .setHeight(DimensionBuilders.expand())
                    .setContentScaleMode(LayoutElementBuilders.CONTENT_SCALE_MODE_FIT)
                    .build()
            )
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setClickable(buildOpenAppClickable(context))
                    .build()
            )

        if (bottomInteractiveOverlay != null) {
            rootBox.addContent(bottomInteractiveOverlay)
        }

        val layout = LayoutElementBuilders.Layout.Builder()
            .setRoot(rootBox.build())
            .build()

        val timeline = TimelineBuilders.Timeline.Builder()
            .addTimelineEntry(
                TimelineBuilders.TimelineEntry.Builder()
                    .setLayout(layout)
                    .build()
            )
            .build()

        return TileBuilders.Tile.Builder()
            .setResourcesVersion(resourcesVersion)
            .setFreshnessIntervalMillis(900_000L)
            .setTileTimeline(timeline)
            .build()
    }

    fun buildRgb565Resources(version: String, bytes: ByteArray): ResourceBuilders.Resources {
        return ResourceBuilders.Resources.Builder()
            .setVersion(version)
            .addIdToImageMapping(
                IMAGE_ID,
                ResourceBuilders.ImageResource.Builder()
                    .setInlineResource(
                        ResourceBuilders.InlineImageResource.Builder()
                            .setData(bytes)
                            .setWidthPx(TileCanvasRenderer.SIZE_PX)
                            .setHeightPx(TileCanvasRenderer.SIZE_PX)
                            .setFormat(ResourceBuilders.IMAGE_FORMAT_RGB_565)
                            .build()
                    )
                    .build()
            )
            .build()
    }

    fun versionFor(snapshot: WatchTileSnapshot): String =
        "v_${snapshot.updatedAtMs}_${snapshot.totalSteps}_${snapshot.energyScore}_${snapshot.waterMl}_${snapshot.latestHrBpm}"
}
