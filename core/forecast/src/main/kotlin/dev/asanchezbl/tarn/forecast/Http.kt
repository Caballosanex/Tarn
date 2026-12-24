package dev.asanchezbl.tarn.forecast

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun interface Http {
    suspend fun get(url: String): String

    /** Both MET Norway and Nominatim refuse anonymous clients, so [agent] must identify the app. */
    class Url(private val agent: String) : Http {
        override suspend fun get(url: String): String = withContext(Dispatchers.IO) {
            val c = URI(url).toURL().openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 10_000
                c.readTimeout = 10_000
                c.setRequestProperty("User-Agent", agent)
                c.setRequestProperty("Accept", "application/json")
                val code = c.responseCode
                if (code !in 200..299) throw IOException("HTTP $code from ${URI(url).host}")
                c.inputStream.bufferedReader().use { it.readText() }
            } finally {
                c.disconnect()
            }
        }
    }
}

/** Two decimals is about a kilometre: plenty for weather, and it keeps the exact position on the phone. */
internal fun coarse(v: Double): String = "%.2f".format(java.util.Locale.ROOT, v)
