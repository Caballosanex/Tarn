package dev.asanchezbl.tarn.watch

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Parcel
import android.support.wearable.complications.ComplicationData
import android.support.wearable.complications.IComplicationManager
import android.support.wearable.complications.IComplicationProvider
import java.io.File
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Robolectric

/** What the watch face gets from the app, asked for the way the watch does. */
class FacePictureTest : Wrist() {
    private val service = Robolectric.buildService(FacePicture::class.java).create().get()
    private val source = IComplicationProvider.Stub.asInterface(service.onBind(Intent("android.support.wearable.complications.ACTION_COMPLICATION_UPDATE_REQUEST")))
    private val images = ComplicationData.TYPE_LARGE_IMAGE
    private var bytes = 0

    /** Asks and waits. The answer goes through a parcel, as it does between two apps. */
    private fun ask(): ComplicationData {
        var answer: ComplicationData? = null
        source.onUpdate2(7, images, object : IComplicationManager.Stub() {
            override fun updateComplicationData(id: Int, data: ComplicationData?) { answer = data }
        }, null)
        for (i in 0 until 400) { if (answer != null) break; wait(1) }
        val parcel = Parcel.obtain()
        checkNotNull(answer) { "No answer" }.writeToParcel(parcel, 0)
        bytes = parcel.dataSize()
        parcel.setDataPosition(0)
        return ComplicationData.CREATOR.createFromParcel(parcel).also { parcel.recycle() }
    }

    private val ComplicationData.picture: Bitmap get() = (largeImage!!.loadDrawable(context) as BitmapDrawable).bitmap

    @Test fun picture() {
        val sample = source.getComplicationPreviewData(images)!!.picture
        assertEquals("The sample lets the face's own lake through", 0, sample.getPixel(sample.width / 2, sample.height / 2))

        // Before the first place there is still a lake.
        val early = ask().picture
        assertEquals("A sheet of pictures", listOf(Film.ACROSS * Glance.FACE, Film.DOWN * Glance.FACE), listOf(early.width, early.height))
        write(early, "picture-early")

        // The first answer is only this hour, so that it is quick.
        save("Barcelona")
        val quick = ask()
        assertFalse("The weather changes it", early.sameAs(quick.picture))
        assertTrue(quick.timelineEntries.isNullOrEmpty())
        val moving = quick.picture
        fun frame(k: Int) = Bitmap.createBitmap(moving, k % Film.ACROSS * Glance.FACE, k / Film.ACROSS * Glance.FACE, Glance.FACE, Glance.FACE)
        assertFalse("It moves", frame(0).sameAs(frame(1)))

        // Then the next hours too, without a gap.
        val folder = File(context.cacheDir, "face")
        for (i in 0 until 60) { if (!ask().timelineEntries.isNullOrEmpty()) break; wait(10) }
        for (i in 0 until 200) { if (folder.list()!!.size == 4) break; wait(1) }
        assertEquals("Older pictures are gone", 4, folder.list()!!.size)
        val stamps = folder.listFiles()!!.associate { it.name to it.lastModified() }
        val full = ask()
        val entries = full.timelineEntries!!
        val now = Instant.now().epochSecond
        val hour = 3600L
        assertTrue("${entries.size}", entries.size in 1..3)
        assertEquals("The next hour takes over", (now / hour + 1) * hour, entries.first().timelineStartEpochSecond!!)
        for ((a, b) in entries.zipWithNext()) assertEquals(a.timelineEndEpochSecond!!, b.timelineStartEpochSecond!!)
        assertTrue(entries.last().timelineEndEpochSecond!! > now + 20 * hour)
        assertTrue(moving.sameAs(full.picture))
        assertNotNull(full.contentDescription)
        assertEquals("Nothing is painted twice", stamps, folder.listFiles()!!.associate { it.name to it.lastModified() })

        // One message between apps carries half a megabyte at most.
        assertTrue("$bytes", bytes in 10_000..450_000)
    }
}
