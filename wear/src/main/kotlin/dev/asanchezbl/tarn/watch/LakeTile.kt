package dev.asanchezbl.tarn.watch

import android.graphics.Bitmap
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import dev.asanchezbl.tarn.Store
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime
import java.util.concurrent.Executors

/**
 * The lake as a tile, one swipe from the watch face. A picture, redrawn when the hour or the forecast changes.
 * It uses the plain image builders, because the newer ones only add scopes for layouts with many parts.
 */
@Suppress("DEPRECATION")
class LakeTile : TileService() {
    override fun onTileRequest(request: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> = soon {
        Glance.freshen(this)
        val open = ActionBuilders.LaunchAction.Builder().setAndroidActivity(
            ActionBuilders.AndroidActivity.Builder().setPackageName(packageName).setClassName(WatchActivity::class.java.name).build(),
        ).build()
        val picture = LayoutElementBuilders.Image.Builder()
            .setResourceId(PICTURE).setWidth(expand()).setHeight(expand())
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setClickable(ModifiersBuilders.Clickable.Builder().setId("open").setOnClick(open).build())
                    .setSemantics(ModifiersBuilders.Semantics.Builder().setContentDescription(Glance.of(this).spoken).build())
                    .build(),
            ).build()
        TileBuilders.Tile.Builder()
            .setResourcesVersion(stamp())
            .setFreshnessIntervalMillis(30 * 60_000L)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(picture))
            .build()
    }

    override fun onTileResourcesRequest(request: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> = soon {
        val d = request.deviceConfiguration
        val size = (minOf(d.screenWidthDp, d.screenHeightDp) * d.screenDensity).toInt().coerceIn(300, 600)
        val png = ByteArrayOutputStream().also { Glance.of(this).round(this, size).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        ResourceBuilders.Resources.Builder().setVersion(request.version).addIdToImageMapping(
            PICTURE,
            ResourceBuilders.ImageResource.Builder().setInlineResource(
                ResourceBuilders.InlineImageResource.Builder().setData(png).setWidthPx(size).setHeightPx(size)
                    .setFormat(ResourceBuilders.IMAGE_FORMAT_UNDEFINED).build(),
            ).build(),
        ).build()
    }

    private fun stamp(): String {
        val s = Store.of(this).shown.value.run { place(home) }
        val now = LocalDateTime.now(s.zone)
        return "${s.id}-${s.snapshot?.fetchedAt}-${s.snapshot?.brief?.hashCode()}-${now.dayOfYear}-${now.hour}"
    }

    private fun <T> soon(work: () -> T): ListenableFuture<T> = CallbackToFutureAdapter.getFuture { c ->
        painter.execute { try { c.set(work()) } catch (e: Exception) { c.setException(e) } }
        "tile"
    }

    private companion object {
        const val PICTURE = "lake"
        val painter = Executors.newSingleThreadExecutor()
    }
}
