package dev.asanchezbl.tarn.forecast

import java.net.URLEncoder
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Finds places by name. */
class Finder(private val http: Http) {
    /**
     * Towns whose name starts like [query], for a list that changes while somebody types. From Open-Meteo, which
     * allows that and whose data comes from GeoNames.
     */
    suspend fun suggest(query: String, locale: Locale): List<Found> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        return parse(http.get("https://geocoding-api.open-meteo.com/v1/search?name=${encode(q)}&count=8&format=json&language=${locale.language}"))
    }

    /**
     * The same, and a look in OpenStreetMap when it finds nothing. Their rules ask not to search on every letter, so
     * this is for when somebody has finished typing.
     */
    suspend fun search(query: String, locale: Locale): List<Found> {
        val quick = try {
            suggest(query, locale)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        if (quick.isNotEmpty() || query.isBlank()) return quick
        return parseMap(
            http.get(
                "https://nominatim.openstreetmap.org/search?q=${encode(query.trim())}&format=jsonv2&addressdetails=1&limit=8" +
                    "&accept-language=${locale.toLanguageTag()}",
            ),
        )
    }

    private fun encode(q: String) = URLEncoder.encode(q, "UTF-8")

    @Serializable private data class Reply(val results: List<Town> = emptyList())
    @Serializable private data class Town(
        val name: String, val latitude: Double, val longitude: Double, val timezone: String? = null,
        val country: String? = null, val admin1: String? = null, val admin2: String? = null,
        @SerialName("feature_code") val kind: String? = null,
    )

    @Serializable private data class Spot(val lat: String, val lon: String, val name: String = "", val address: Address = Address())
    @Serializable private data class Address(
        val city: String? = null, val town: String? = null, val village: String? = null, val hamlet: String? = null,
        val province: String? = null, val county: String? = null, val state: String? = null, val country: String? = null,
    )

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** Words that official names carry and nobody says. */
        private val formal = Regex("^(Comunidad (Autónoma|Foral) de(l)? |Comunidad de |Provincia (de(l)? |di )?|Província de |Región de |Province of |Autonomous Community of )")

        fun parse(body: String): List<Found> = json.decodeFromString<Reply>(body).results
            .filter { it.kind == null || it.kind.startsWith("PPL") || it.kind.startsWith("ADM") || it.kind.startsWith("ISL") || it.kind == "MT" || it.kind == "PK" }
            .map { Found(it.name, region(it.name, it.admin2 ?: it.admin1, it.country), it.latitude, it.longitude, it.timezone) }
            .distinctBy { it.id }

        fun parseMap(body: String): List<Found> = json.decodeFromString<List<Spot>>(body).mapNotNull { s ->
            val a = s.address
            val name = s.name.ifEmpty { a.city ?: a.town ?: a.village ?: a.hamlet ?: return@mapNotNull null }
            Found(name, region(name, a.province ?: a.county ?: a.state, a.country), s.lat.toDoubleOrNull() ?: return@mapNotNull null, s.lon.toDoubleOrNull() ?: return@mapNotNull null, null)
        }.distinctBy { it.id }

        /**
         * GeoNames misspells some towns. When the map calls the same spot something almost identical, the map is right;
         * when it says something else, such as the town around a hamlet, what was picked stays.
         */
        fun spelling(picked: String, official: String?): String {
            if (official == null || official == picked) return picked
            fun plain(t: String) = java.text.Normalizer.normalize(t.lowercase(), java.text.Normalizer.Form.NFD).filter { it.isLetterOrDigit() }
            val a = plain(picked)
            val b = plain(official)
            var row = IntArray(b.length + 1) { it }
            for (i in a.indices) {
                val next = IntArray(b.length + 1)
                next[0] = i + 1
                for (j in b.indices) next[j + 1] = minOf(next[j] + 1, row[j + 1] + 1, row[j] + if (a[i] == b[j]) 0 else 1)
                row = next
            }
            return if (row.last() <= maxOf(a.length, b.length) / 8) official else picked
        }

        internal fun region(name: String, area: String?, country: String?): String =
            listOfNotNull(area?.replace(formal, "")?.takeIf { it != name }, country?.takeIf { it != name }).distinct().joinToString(", ").replaceFirstChar { it.uppercase() }
    }
}
