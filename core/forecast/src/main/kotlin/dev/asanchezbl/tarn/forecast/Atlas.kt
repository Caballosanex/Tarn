package dev.asanchezbl.tarn.forecast

import kotlin.math.roundToInt
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A place somebody chose by name. */
@Serializable
data class Saved(
    val id: String,
    val name: String,
    /** Something to tell two towns with the same name apart, such as "Tarragona, España". */
    val region: String,
    val latitude: Double,
    val longitude: Double,
    val zone: String? = null,
    /** When it was first added, which is also its order in the list. */
    val added: Long = 0,
    /** When this entry last changed. */
    val at: Long = 0,
    /** Removed. It stays for a while, so the other device learns about it. */
    val gone: Boolean = false,
)

/**
 * The places on every device, and which of them is home: the one the widget, the watch and the background updates use.
 *
 * The phone and the watch both change it, also while they cannot reach each other. Every entry carries the moment it
 * changed and the later change wins, so [merge] gives the same answer on both sides in any order.
 */
@Serializable
data class Atlas(
    val saved: List<Saved> = emptyList(), val choice: String? = null, val chosenAt: Long = 0,
    /** Whether the forecast may be fetched while the app is closed. [allowedAt] is 0 while nobody has been asked. */
    val background: Boolean = false, val allowedAt: Long = 0,
) {
    val places: List<Saved> get() = saved.filter { !it.gone }.sortedWith(compareBy({ it.added }, { it.id }))

    /** [LIVE], the id of a saved place, or null while nothing has been chosen. */
    val home: String? get() = when {
        choice == null || choice == LIVE -> choice
        saved.any { it.id == choice && !it.gone } -> choice
        else -> places.firstOrNull()?.id
    }

    fun find(id: String): Saved? = saved.firstOrNull { it.id == id && !it.gone }

    /** Every id there is something to show for, home first. */
    val shown: List<String> get() = listOfNotNull(home) + places.map { it.id }.filter { it != home }

    fun plus(found: Found, now: Long): Atlas {
        val id = found.id
        val old = saved.firstOrNull { it.id == id }
        if (old != null && !old.gone) return this
        val entry = Saved(id, found.name, found.region, found.latitude, found.longitude, found.zone, now, now)
        return copy(saved = saved.filter { it.id != id } + entry)
    }

    fun minus(id: String, now: Long): Atlas = copy(saved = saved.map { if (it.id == id && !it.gone) it.copy(gone = true, at = now) else it })

    fun prefer(id: String, now: Long): Atlas = if (choice == id) this else copy(choice = id, chosenAt = now)

    fun allow(on: Boolean, now: Long): Atlas = if (allowedAt > 0 && background == on) this else copy(background = on, allowedAt = now)

    fun merge(other: Atlas, now: Long): Atlas {
        val all = (saved + other.saved).groupBy { it.id }.values.map { same ->
            same.maxWith(compareBy<Saved>({ it.at }, { it.gone }, { it.added }, { it.name }, { it.region }))
        }.filter { !it.gone || now - it.at < FORGET }.sortedBy { it.id }
        val mine = maxOf(this, other, compareBy({ it.chosenAt }, { it.choice ?: "" }))
        val rule = maxOf(this, other, compareBy({ it.allowedAt }, { it.background }))
        return Atlas(all, mine.choice, mine.chosenAt, rule.background, rule.allowedAt)
    }

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        /** Follows the device instead of staying in one place. */
        const val LIVE = "live"
        private const val FORGET = 90L * 24 * 3_600_000

        private val json = Json { ignoreUnknownKeys = true }
        fun decode(text: String): Atlas? = runCatching { json.decodeFromString(serializer(), text) }.getOrNull()
    }
}

/** A place a search came up with. */
data class Found(val name: String, val region: String, val latitude: Double, val longitude: Double, val zone: String?) {
    /** Two searches that lead to the same kilometre are the same place. It is safe in a file name and a path. */
    val id: String get() = "p${(latitude * 100).roundToInt()}_${(longitude * 100).roundToInt()}"
}
