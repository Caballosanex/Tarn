package dev.asanchezbl.tarn.watch

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.util.Log
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.PhotoImageComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import androidx.wear.watchface.complications.datasource.ComplicationDataTimeline
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingTimelineComplicationDataSourceService
import androidx.wear.watchface.complications.datasource.TimeInterval
import androidx.wear.watchface.complications.datasource.TimelineEntry
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Hands the lake to the watch face. A face may not contain code any more, but it can show a picture from an app,
 * and this is that picture: the weather at the default place, hour by hour.
 */
class FacePicture : SuspendingTimelineComplicationDataSourceService() {
    /**
     * The watch asks for a sample once and shows it for as long as there is no real picture. Any landscape would be wrong
     * at most hours, so the sample is clear glass: the face has a lake of its own behind it, in the light of the hour.
     */
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        if (type == ComplicationType.PHOTO_IMAGE) photo(Icon.createWithResource(this, R.drawable.clear), getString(R.string.face_picture)) else null

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationDataTimeline? {
        if (request.complicationType != ComplicationType.PHOTO_IMAGE) return null
        return withContext(Dispatchers.Default) {
            val context = applicationContext
            Glance.freshen(context)
            val album = FaceAlbum(context)
            // Somebody is looking when even this hour is missing, so it goes out alone and the next ones follow.
            val waiting = !album.has(album.hours.first())
            val pages = (if (waiting) album.hours.take(1) else album.hours).map(album::page)
            if (waiting) later.launch {
                album.hours.forEach(album::page)
                // The place or the forecast may have changed meanwhile, so what is kept is decided anew.
                FaceAlbum(context).tidy()
                renew(context)
            }
            // The watch changes the picture on the hour by itself. The last one stays until this is asked again. All of
            // them travel in one message, which only holds so much: rain takes more room than a clear night.
            var room = ROOM - pages.first().picture.size
            val next = pages.drop(1).takeWhile { room -= it.picture.size; room >= 0 }
            ComplicationDataTimeline(
                pages.first().photo(),
                next.mapIndexed { i, page ->
                    val from = page.hour.toInstant()
                    TimelineEntry(TimeInterval(from, from + if (i == next.lastIndex) Duration.ofDays(1) else Duration.ofHours(1)), page.photo())
                },
            )
        }
    }

    private fun FaceAlbum.Page.photo() = photo(Icon.createWithData(picture, 0, picture.size), spoken)

    private fun photo(icon: Icon, spoken: String): ComplicationData =
        PhotoImageComplicationData.Builder(icon, PlainComplicationText.Builder(spoken).build()).build()

    companion object {
        /** Bytes. Android hands over half a megabyte at a time at most, and some of that may be taken. */
        private const val ROOM = 400_000
        private val later = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /** Has the face fetch its picture again, if it is on. */
        fun renew(context: Context) {
            runCatching { ComplicationDataSourceUpdateRequester.create(context, ComponentName(context, FacePicture::class.java)).requestUpdateAll() }
                .onFailure { Log.i("Tarn", "no face: ${it.message}") }
        }
    }
}
