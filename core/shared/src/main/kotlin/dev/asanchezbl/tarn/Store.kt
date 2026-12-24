package dev.asanchezbl.tarn

import android.content.Context
import dev.asanchezbl.tarn.forecast.Atlas
import dev.asanchezbl.tarn.forecast.DayForecast
import dev.asanchezbl.tarn.forecast.Moon
import dev.asanchezbl.tarn.forecast.Snapshot
import dev.asanchezbl.tarn.forecast.Sun
import dev.asanchezbl.tarn.scene.Edge
import dev.asanchezbl.tarn.scene.SceneDay
import dev.asanchezbl.tarn.scene.SunClock
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Everything there is to show: the places, and the last forecast for each. */
data class Shown(val atlas: Atlas, val forecasts: Map<String, Snapshot>) {
    val home: String? get() = atlas.home

    fun place(id: String?): PlaceView {
        val saved = id?.let(atlas::find)
        return PlaceView(id, saved?.name ?: forecasts[id]?.place, saved?.region.orEmpty(), forecasts[id], saved?.zone, saved?.latitude, saved?.longitude)
    }
}

/** One place and what is known about it, which can be nothing yet. */
data class PlaceView(
    val id: String?, val name: String?, val region: String, val snapshot: Snapshot?,
    private val savedZone: String?, private val latitude: Double?, private val longitude: Double?,
) {
    val live: Boolean get() = id == Atlas.LIVE
    val zone: ZoneId get() = snapshot?.days?.first()?.zoneId ?: savedZone?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()

    /** Today and the days after it, at most a week. Empty while there is no forecast. */
    fun days(today: LocalDate = LocalDate.now(zone)): List<DayForecast> = snapshot?.from(today)?.take(7).orEmpty()

    /** True when even the newest day we have is over. */
    fun outdated(today: LocalDate = LocalDate.now(zone)): Boolean = snapshot != null && snapshot.days.last().localDate < today

    /** The light of the day over this place, for while there is nothing else. */
    fun empty(today: LocalDate = LocalDate.now(zone)): SceneDay {
        val (rise, set) = if (latitude != null && longitude != null) Sun.times(today, latitude, longitude, zone) else Sun.times(today, 41.0, zone.guess(), zone)
        return SceneDay.blank(SunClock(rise, set), Moon.phase(today))
    }

    /** Fifteen degrees an hour is close enough to know whether it is dark outside. */
    private fun ZoneId.guess(): Double = rules.getStandardOffset(java.time.Instant.now()).totalSeconds / 3600.0 * 15.0
}

/** A few small files and switches, shared by everything that draws. */
class Store private constructor(context: Context) {
    private val folder = File(context.filesDir, "forecasts").apply { mkdirs() }
    private val book = File(context.filesDir, "atlas.json")
    private val prefs = context.getSharedPreferences("tarn", Context.MODE_PRIVATE)
    private val state: MutableStateFlow<Shown>

    init {
        // Version 0.2 and the first 1.0 kept a single forecast, always for wherever the phone was.
        val old = File(context.filesDir, "forecast.json")
        if (old.exists()) old.renameTo(File(folder, "${Atlas.LIVE}.json"))
        val atlas = book.takeIf(File::exists)?.readText()?.let(Atlas::decode) ?: Atlas()
        val known = folder.listFiles().orEmpty().filter { it.name.endsWith(".json") }
            .mapNotNull { f -> Snapshot.decode(f.readText())?.let { f.name.removeSuffix(".json") to it } }.toMap()
        state = MutableStateFlow(Shown(atlas, known))
    }

    val shown: StateFlow<Shown> get() = state

    /** The guided start has been completed. */
    var welcomed: Boolean by Switch("welcomed", false)

    /** Whether the forecast may be fetched while the app is closed. */
    val background: Boolean get() = state.value.atlas.background

    /** When a forecast last arrived with the app closed. */
    var quietAt: Long
        get() = prefs.getLong("quiet", 0)
        set(at) = prefs.edit().putLong("quiet", at).apply()

    /** Whether Gemini Nano may write the summaries. */
    var nano: Boolean by Switch("nano", true)

    private val edges = MutableStateFlow(Edge.entries.firstOrNull { it.name == prefs.getString("edge", null) } ?: Edge.Line)

    /** How the widget ends against the wallpaper. */
    val edge: StateFlow<Edge> get() = edges

    fun choose(edge: Edge) {
        prefs.edit().putString("edge", edge.name).apply()
        edges.value = edge
    }

    private val moves = MutableStateFlow(prefs.getBoolean("moves", true))

    /** Whether the lake on the widget may move. */
    val moving: StateFlow<Boolean> get() = moves

    fun move(on: Boolean) {
        prefs.edit().putBoolean("moves", on).apply()
        moves.value = on
    }

    private inner class Switch(private val key: String, private val default: Boolean) {
        operator fun getValue(owner: Any?, property: Any?): Boolean = prefs.getBoolean(key, default)
        operator fun setValue(owner: Any?, property: Any?, on: Boolean) = prefs.edit().putBoolean(key, on).apply()
    }

    @Synchronized
    fun save(s: Snapshot) {
        // A place can be removed while its forecast is on the way.
        if (s.id != Atlas.LIVE && state.value.atlas.find(s.id) == null) return
        write(File(folder, "${s.id}.json"), s.encode())
        state.value = state.value.copy(forecasts = state.value.forecasts + (s.id to s))
    }

    /** Takes a forecast from the other device when it is newer than ours, or the same one with words added. */
    @Synchronized
    fun offer(other: Snapshot): Boolean {
        val mine = state.value.forecasts[other.id]
        val better = mine == null || other.fetchedAt > mine.fetchedAt || (other.fetchedAt == mine.fetchedAt && other.brief != null && mine.brief != other.brief)
        if (better) save(other)
        return better
    }

    @Synchronized
    fun brief(id: String, text: String, fetchedAt: Long) {
        val now = state.value.forecasts[id] ?: return
        if (now.fetchedAt == fetchedAt && now.brief != text) save(now.copy(brief = text))
    }

    /** Changes the places on this device. [Link.publish] tells the other one. */
    @Synchronized
    fun change(edit: (Atlas, Long) -> Atlas): Atlas = keep(edit(state.value.atlas, System.currentTimeMillis()))

    /** Brings in what the other device knows. True when that changed anything here. */
    @Synchronized
    fun merge(other: Atlas): Boolean {
        val before = state.value.atlas
        return keep(before.merge(other, System.currentTimeMillis())) != before
    }

    private fun keep(next: Atlas): Atlas {
        if (next == state.value.atlas) return next
        write(book, next.encode())
        val kept = state.value.forecasts.filterKeys { it == Atlas.LIVE || next.find(it) != null }
        for (id in state.value.forecasts.keys - kept.keys) File(folder, "$id.json").delete()
        state.value = Shown(next, kept)
        return next
    }

    private fun write(file: File, text: String) {
        val temp = File(file.path + ".tmp")
        temp.writeText(text)
        temp.renameTo(file)
    }

    companion object {
        @Volatile private var only: Store? = null
        fun of(context: Context): Store = only ?: synchronized(this) { only ?: Store(context.applicationContext).also { only = it } }
    }
}
