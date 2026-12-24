package dev.asanchezbl.tarn.place

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import android.os.CancellationSignal
import dev.asanchezbl.tarn.forecast.Finder
import dev.asanchezbl.tarn.forecast.Found
import dev.asanchezbl.tarn.forecast.Nominatim
import dev.asanchezbl.tarn.forecast.Snapshot
import dev.asanchezbl.tarn.shared.R
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Position and place names from Android itself, the same on the phone and the watch. */
class Places(private val context: Context, private val names: Nominatim) {
    private val manager = context.getSystemService(LocationManager::class.java)

    /**
     * Where the device is. With [quietly], for work in the background, it settles for a position the system already
     * has from the last two hours, and otherwise asks once for a rough one that does not need the satellites.
     */
    @SuppressLint("MissingPermission")
    suspend fun current(quietly: Boolean = false): Location? {
        if (!granted(context)) return null
        val providers = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
        val recent = providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
        if (recent != null && System.currentTimeMillis() - recent.time < (if (quietly) 120 else 20) * 60_000L) return recent
        // An older position is better than a long wait. Without any, every provider gets its chance.
        val patience = if (recent != null) 5_000L else 12_000L
        val able = providers.filter { !quietly || it != LocationManager.GPS_PROVIDER }.let { if (recent != null) it.take(1) else it }
        for (p in able) withTimeoutOrNull(patience) { fix(p, quietly) }?.let { return it }
        return recent
    }

    @SuppressLint("MissingPermission")
    private suspend fun fix(provider: String, quietly: Boolean): Location? = suspendCancellableCoroutine { c ->
        val cancel = CancellationSignal()
        c.invokeOnCancellation { cancel.cancel() }
        try {
            val request = LocationRequest.Builder(0).setDurationMillis(12_000)
                .setQuality(if (quietly) LocationRequest.QUALITY_LOW_POWER else LocationRequest.QUALITY_BALANCED_POWER_ACCURACY).build()
            manager.getCurrentLocation(provider, request, cancel, context.mainExecutor) { if (c.isActive) c.resume(it) }
        } catch (_: SecurityException) {
            if (c.isActive) c.resume(null)
        }
    }

    suspend fun name(latitude: Double, longitude: Double, last: Snapshot?): String {
        // Still within a kilometre or two: keep the name instead of asking again every hour.
        if (last != null && abs(last.latitude - latitude) < 0.015 && abs(last.longitude - longitude) < 0.02) return last.place
        return system(latitude, longitude)
            ?: try {
                names.name(latitude, longitude, context.resources.configuration.locales[0])
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            ?: context.getString(R.string.here)
    }

    /** The name maps give this spot, when it only differs from [picked] by a letter or two. */
    suspend fun spelling(picked: Found): Found = picked.copy(name = Finder.spelling(picked.name, system(picked.latitude, picked.longitude)))

    private suspend fun system(latitude: Double, longitude: Double): String? {
        if (!Geocoder.isPresent()) return null
        val coder = Geocoder(context)
        val found = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) withTimeoutOrNull(6_000) {
                suspendCancellableCoroutine { c ->
                    coder.getFromLocation(latitude, longitude, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<android.location.Address>) { if (c.isActive) c.resume(addresses.firstOrNull()) }
                        override fun onError(message: String?) { if (c.isActive) c.resume(null) }
                    })
                }
            } else withContext(Dispatchers.IO) {
                @Suppress("DEPRECATION") coder.getFromLocation(latitude, longitude, 1)?.firstOrNull()
            }
        }.getOrNull()
        return found?.run { locality ?: subAdminArea ?: adminArea }
    }

    companion object {
        fun granted(context: Context) =
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        fun background(context: Context) =
            context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
    }
}
