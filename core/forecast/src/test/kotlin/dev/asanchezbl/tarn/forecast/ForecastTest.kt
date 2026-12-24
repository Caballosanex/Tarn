package dev.asanchezbl.tarn.forecast

import dev.asanchezbl.tarn.scene.Sky
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ForecastTest {
    private val madrid = ZoneId.of("Europe/Madrid")

    private fun meteo(hours: IntRange = 0..23): String {
        val t = hours.joinToString(",") { "\"2026-12-23T%02d:00\"".format(it) }
        fun row(f: (Int) -> Any) = hours.joinToString(",") { f(it).toString() }
        return """{"timezone":"Europe/Madrid","hourly":{"time":[$t],"temperature_2m":[${row { 4 + it * 0.5 }}],
            "weather_code":[${row { if (it == 15) 65 else 0 }}],"cloud_cover":[${row { 40 }}],"precipitation":[${row { if (it == 15) 5.2 else 0 }}]},
            "daily":{"time":["2026-12-23"],"sunrise":["2026-12-23T08:14"],"sunset":["2026-12-23T17:26"]}}"""
    }

    @Test fun openMeteoBecomesADay() {
        val d = OpenMeteo.parse(meteo(), 0).single()
        assertEquals("2026-12-23", d.date)
        assertEquals(17.433f, d.sunset, 0.01f)
        assertEquals(Sky.HeavyRain, d.hours[15].sky)
        assertEquals(1f, d.toScene().airs[15].rain, 0f)
    }

    @Test fun shortDayWhenClocksChangeStillHas24Hours() {
        val body = meteo().replace("\"2026-12-23T02:00\",", "\"2026-12-23T01:00\",")
        assertEquals(24, OpenMeteo.parse(body, 0).single().hours.size)
    }

    @Test fun metNorwayFillsThePast() {
        val steps = (12..30).joinToString(",") {
            val day = 23 + it / 24
            """{"time":"2026-12-%02dT%02d:00:00Z","data":{"instant":{"details":{"air_temperature":$it,"cloud_area_fraction":90}},
               "next_1_hours":{"summary":{"symbol_code":"lightrain_day"},"details":{"precipitation_amount":0.4}}}}""".format(day, it % 24)
        }
        val now = LocalDate.of(2026, 12, 23).atTime(13, 5).atZone(madrid).toInstant().toEpochMilli()
        val d = MetNorway.parse("""{"properties":{"timeseries":[$steps]}}""", 41.5, 2.2, madrid, now).first()
        assertEquals(12f, d.hours[0].temperature, 0f)
        assertEquals(12f, d.hours[13].temperature, 0f)
        assertEquals(22f, d.hours[23].temperature, 0f)
        assertEquals(Sky.Drizzle, d.hours[20].sky)
    }

    @Test fun earlierHoursSurviveARefresh() {
        val morning = OpenMeteo.parse(meteo(), 1).single()
        val later = morning.copy(hours = List(24) { HourForecast(30f, Sky.Clear, 0f, 0f) }, fetchedAt = 2)
        val merged = later.keepingPast(morning, 13)
        assertEquals(morning.hours[12], merged.hours[12])
        assertEquals(30f, merged.hours[13].temperature, 0f)
        assertEquals(later, later.keepingPast(morning.copy(date = "2026-12-22"), 13))
    }

    @Test fun sunTimesMatchTheAlmanac() {
        // Barcelona, 21 June 2026: sunrise 06:18, sunset 21:28 local time
        val (rise, set) = Sun.times(LocalDate.of(2026, 6, 21), 41.39, 2.17, madrid)
        assertTrue("sunrise $rise", abs(rise - 6.30f) < 0.06f)
        assertTrue("sunset $set", abs(set - 21.47f) < 0.06f)
    }

    @Test fun moonPhaseMatchesTheAlmanac() {
        // full moon on 24 December 2026, new moon on 9 December 2026
        assertTrue(abs(Moon.phase(LocalDate.of(2026, 12, 24)) - 0.5f) < 0.03f)
        val new = Moon.phase(LocalDate.of(2026, 12, 9))
        assertTrue("new moon $new", new < 0.03f || new > 0.97f)
    }

    @Test fun fallsBackWhenTheFirstProviderFails() = runBlocking {
        val broken = OpenMeteo({ error("offline") })
        val good = object : WeatherProvider {
            override val name = "good"
            override suspend fun week(latitude: Double, longitude: Double, zone: ZoneId) = OpenMeteo.parse(meteo(), 1)
        }
        assertEquals(1L, FallbackProvider(listOf(broken, good)).week(0.0, 0.0, madrid).first().fetchedAt)
    }

    @Test fun nominatimPicksTheTown() {
        assertEquals("Reus", Nominatim.parse("""{"address":{"city":"Reus","county":"Vallès Occidental"}}"""))
        assertEquals(null, Nominatim.parse("""{"error":"Unable to geocode"}"""))
    }

    @Test fun metNorwayAnswersAWholeWeek() {
        // a real answer for the Barcelona area, 23 December 2026
        val body = javaClass.getResource("/met-norway.json")!!.readText()
        val now = LocalDate.of(2026, 12, 23).atTime(20, 5).atZone(madrid).toInstant().toEpochMilli()
        val days = MetNorway.parse(body, 41.54, 2.13, madrid, now)
        assertTrue("only ${days.size} days", days.size >= 8)
        assertEquals("2026-12-23", days.first().date)
        assertEquals("2026-12-24", days[1].date)
        for (d in days) for (h in d.hours) {
            assertTrue(h.temperature in -15f..30f)
            assertTrue(h.feelsLike in -25f..32f)
            assertTrue(h.humidity in 10..100)
            assertTrue(h.wind!! in 0f..120f)
        }
        // blocks of six hours are spread out, not repeated
        assertTrue(days[5].hours.map { it.temperature }.toSet().size > 8)
    }

    @Test fun aWeekFromOpenMeteoKeepsDaysApart() {
        val days = 23..30
        val times = days.flatMap { d -> (0..23).map { "\"2026-12-%02dT%02d:00\"".format(d, it) } }.joinToString(",")
        fun row(f: (Int) -> Any?) = days.flatMap { d -> (0..23).map { f(d) } }.joinToString(",")
        val body = """{"timezone":"Europe/Madrid","hourly":{"time":[$times],"temperature_2m":[${row { if (it == 30) null else it }}],
            "weather_code":[${row { 0 }}],"cloud_cover":[${row { 10 }}],"precipitation":[${row { 0 }}],"apparent_temperature":[${row { it - 3 }}],
            "relative_humidity_2m":[${row { 70 }}],"precipitation_probability":[${row { 5 }}],"wind_speed_10m":[${row { 30 }}],
            "wind_gusts_10m":[${row { 50 }}],"wind_direction_10m":[${row { 90 }}],"uv_index":[${row { 1.5 }}]},
            "daily":{"time":[${days.joinToString(",") { "\"2026-12-$it\"" }}],"sunrise":[${days.joinToString(",") { "\"2026-12-${it}T08:14\"" }}],
            "sunset":[${days.joinToString(",") { "\"2026-12-${it}T17:26\"" }}]}}"""
        val week = OpenMeteo.parse(body, 0)
        assertEquals("the empty last day is dropped", 7, week.size)
        assertEquals(24f, week[1].high, 0f)
        val h = week[1].hours[9]
        assertEquals(21f, h.feelsLike, 0f)
        assertEquals("an east wind blows to the left", -0.5f, h.air().wind, 0.001f)
    }

    @Test fun snapshotsSurviveMidnightAndTheOldFormat() {
        val s = Sample.snapshot(LocalDate.of(2026, 12, 23))
        assertEquals(s, Snapshot.decode(s.encode()))
        assertEquals("2026-12-24", s.from(LocalDate.of(2026, 12, 24)).first().date)
        assertEquals(1, s.from(LocalDate.of(2027, 2, 1)).size)
        val hours = List(24) { """{"temperature":$it,"sky":"Rain","cover":1.0,"rain":0.4}""" }.joinToString(",")
        val old = """{"place":"Reus","latitude":41.1,"longitude":1.1,"day":{"date":"2026-12-23","zone":"Europe/Madrid","sunrise":8.2,"sunset":17.4,"hours":[$hours],"source":"Open-Meteo","fetchedAt":5}}"""
        assertEquals("Reus", Snapshot.decode(old)!!.place)
        assertEquals(23f, Snapshot.decode(old)!!.days.single().high, 0f)
        assertEquals(null, Snapshot.decode("{}"))
    }

    @Test fun theDaySaysWhatMatters() {
        val week = Sample.week(LocalDate.of(2026, 12, 23))
        assertEquals(Sky.HeavyRain, week[0].sky)
        assertEquals(Sky.Clear, week[2].sky)
        assertEquals(Sky.Snow, week[4].sky)
        assertEquals(Sky.Thunder, week[5].sky)
        assertTrue(week[4].high < 6f)
    }

    @Test fun comfortFormulas() {
        assertEquals(9.3f, Comfort.dewPoint(20f, 50), 0.1f)
        assertTrue(Comfort.feels(5f, 70, 40f) < 0f)
        assertTrue(Comfort.feels(32f, 75, 5f) > 36f)
    }

    private fun found(name: String, lat: Double, lon: Double) = Found(name, "", lat, lon, null)

    @Test fun bothDevicesEndUpWithTheSamePlaces() {
        val start = Atlas().prefer(Atlas.LIVE, 10)
        val reus = found("Reus", 41.156, 1.107)
        val vic = found("Vic", 41.93, 2.25)
        // apart from each other, the phone adds one and the watch another and makes it home
        val phone = start.plus(reus, 20)
        val watch = start.plus(vic, 21).prefer(vic.id, 22)
        val a = phone.merge(watch, 30)
        val b = watch.merge(phone, 31)
        assertEquals(a, b)
        assertEquals(listOf("Reus", "Vic"), a.places.map { it.name })
        assertEquals(vic.id, a.home)
        assertEquals("nothing left to say", a, a.merge(b, 40))
        // removing it on one side removes it on the other, also when the old list arrives late
        val less = a.minus(vic.id, 50)
        assertEquals(listOf("Reus"), a.merge(less, 60).places.map { it.name })
        assertEquals(listOf("Reus"), less.merge(phone, 61).merge(watch, 62).places.map { it.name })
        assertEquals("home moves on to what is left", reus.id, less.home)
        // and adding it again brings it back
        assertEquals(2, less.merge(less.plus(vic, 70), 71).places.size)
        assertEquals(a, Atlas.decode(a.encode()))
        assertEquals(null, Atlas().home)
    }

    @Test fun anyOrderOfMergingGivesTheSameAnswer() {
        val towns = List(4) { found("Town $it", 40.0 + it, 1.0) }
        val rnd = java.util.Random(7)
        repeat(300) {
            val sides = List(3) {
                var a = Atlas()
                repeat(6) { k ->
                    val t = towns[rnd.nextInt(4)]
                    val at = rnd.nextInt(5).toLong()
                    a = when (rnd.nextInt(3)) { 0 -> a.plus(t, at); 1 -> a.minus(t.id, at); else -> a.prefer(t.id, at) }
                }
                a
            }
            val (x, y, z) = sides
            assertEquals(x.merge(y, 9).merge(z, 9), z.merge(x, 9).merge(y, 9))
            assertEquals(x.merge(y, 9), x.merge(y, 9).merge(y, 9).merge(x, 9))
        }
    }

    @Test fun placesAreFoundByName() {
        val towns = Finder.parse(
            """{"results":[{"id":1,"name":"Reus","latitude":41.15612,"longitude":1.10687,"feature_code":"PPLA3","timezone":"Europe/Madrid","country":"España",
            "admin1":"Comunidad Autónoma de Cataluña","admin2":"Provincia de Tarragona"},{"id":2,"name":"Reus Airport","latitude":41.1,"longitude":1.1,"feature_code":"AIRP"}]}""",
        )
        assertEquals("Tarragona, España", towns.single().region)
        assertEquals("p4116_111", towns.single().id)
        assertEquals(emptyList<Found>(), Finder.parse("""{"generationtime_ms":0.5}"""))
        val map = Finder.parseMap(
            """[{"lat":"41.5344597","lon":"2.1835236","name":"Santa Perpètua de Mogoda","address":{"town":"Santa Perpètua de Mogoda","province":"Barcelona","country":"España"}}]""",
        )
        assertEquals("Barcelona, España", map.single().region)
        assertEquals("Santa Perpètua de Mogoda", Finder.spelling("Santa Perpetua de Moguda", "Santa Perpètua de Mogoda"))
        assertEquals("Can Vinader", Finder.spelling("Can Vinader", "Sabadell"))
        assertEquals("Reus", Finder.spelling("Reus", "Reust".dropLast(1) + "a"))
    }
}
