package dev.asanchezbl.tarn.forecast

import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Names a position through OpenStreetMap's Nominatim, for phones without a system geocoder. */
class Nominatim(private val http: Http) {
    @Serializable private data class Reply(val address: Address = Address(), val name: String? = null)
    @Serializable private data class Address(
        val city: String? = null, val town: String? = null, val village: String? = null, val municipality: String? = null,
        val hamlet: String? = null, val suburb: String? = null, val county: String? = null,
    )

    suspend fun name(latitude: Double, longitude: Double, locale: Locale): String? {
        val body = http.get(
            "https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=12&lat=${coarse(latitude)}&lon=${coarse(longitude)}" +
                "&accept-language=${locale.toLanguageTag()}",
        )
        return parse(body)
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(body: String): String? = json.decodeFromString<Reply>(body).let { r ->
            r.address.run { city ?: town ?: village ?: municipality ?: hamlet ?: suburb ?: county } ?: r.name
        }
    }
}
