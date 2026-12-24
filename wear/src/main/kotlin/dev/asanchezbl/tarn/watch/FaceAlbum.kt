package dev.asanchezbl.tarn.watch

import android.content.Context
import android.graphics.Bitmap
import dev.asanchezbl.tarn.Store
import java.io.File
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** The pictures for the watch face, or the films, one an hour, kept until the forecast changes so that asking again costs nothing. */
class FaceAlbum(private val context: Context) {
    class Page(val hour: ZonedDateTime, val picture: ByteArray, val spoken: String)

    /** The first version of the face can only show a picture that stands still. */
    private val moving = runCatching { context.packageManager.getPackageInfo(FACE, 0).longVersionCode >= 2 }.getOrDefault(true)
    private val folder = File(context.cacheDir, "face").apply { mkdirs() }
    private val place = Store.of(context).shown.value.run { place(home) }
    private val edition = listOf(
        moving, place.id, place.name, place.snapshot?.fetchedAt,
        context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime,
    ).hashCode().toUInt().toString(16)

    /** This hour and the [AHEAD] after it. */
    val hours: List<ZonedDateTime> = ZonedDateTime.now(place.zone).truncatedTo(ChronoUnit.HOURS).let { now -> (0..AHEAD).map { now.plusHours(it.toLong()) } }

    private fun file(hour: ZonedDateTime) = File(folder, "$edition-${hour.toEpochSecond()}")

    fun has(hour: ZonedDateTime) = file(hour).exists()

    /** Takes the picture for [hour] out, and paints it first if need be. */
    fun page(hour: ZonedDateTime): Page = synchronized(FaceAlbum) {
        val glance = Glance.of(context, hour.toLocalDateTime())
        val file = file(hour)
        if (!file.exists()) {
            val wet = File(folder, "wet")
            if (moving) wet.writeBytes(glance.film(context))
            else wet.outputStream().use { glance.face(context).compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 40, it) }
            wet.renameTo(file)
        }
        Page(hour, file.readBytes(), glance.spoken)
    }

    /** Throws away what is over or out of date. */
    fun tidy() = synchronized(FaceAlbum) {
        val kept = hours.map { file(it).name }.toSet()
        for (f in folder.listFiles().orEmpty()) if (f.name !in kept) f.delete()
    }

    companion object {
        /** Hours painted in advance. */
        private const val AHEAD = 3
        private const val FACE = "dev.asanchezbl.tarn.face"
    }
}
