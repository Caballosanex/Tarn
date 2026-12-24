package dev.asanchezbl.tarn.scene

/**
 * Lighting for one moment. Tones run from 0 (ink) to 3 (light); fractions become dither.
 * Numbers for the clear, clouding, rain and clearing looks were fitted to the reference film,
 * the video of Aaditya Chowdhury's Pixel weather for chatcn.
 */
internal data class Look(
    // sky
    val top: Float, val low: Float, val from: Float = 40f, val to: Float = 125f,
    val halo: Float = 0f, val haloReach: Float = 11f, val haloCap: Float = 2.3f, val haloWide: Float = 0f,
    // fair weather cloud, evening cloud, storm deck
    val day: Float = 0f, val dayLit: Float = 3f, val dayShade: Float = 0.05f,
    val eve: Float = 0f, val eveLit: Float = 2.8f, val eveShade: Float = 0.8f,
    val deck: Float = 0f, val deckTone: Float = 0f,
    // mountain
    val rock: Float, val haze: Float, val left: Float, val right: Float, val shade: Float = 0f, val flank: Float = 1f,
    // land
    val hill: Float, val woods: Float, val trees: Float, val mist: Float = 0f,
    // cottage and boat
    val wall: Float = 2.72f, val side: Float = 2.12f, val roof: Float = 1f, val lamp: Float = 0f,
    // water
    val glitter: Float = 0f, val water: Float = 0.88f, val stars: Float = 0f, val birds: Float = 0f, val smoke: Float = 0f,
) {
    fun to(o: Look, t: Float): Look = if (t <= 0f) this else if (t >= 1f) o else Look(
        mix(top, o.top, t), mix(low, o.low, t), mix(from, o.from, t), mix(to, o.to, t),
        mix(halo, o.halo, t), mix(haloReach, o.haloReach, t), mix(haloCap, o.haloCap, t), mix(haloWide, o.haloWide, t),
        mix(day, o.day, t), mix(dayLit, o.dayLit, t), mix(dayShade, o.dayShade, t),
        mix(eve, o.eve, t), mix(eveLit, o.eveLit, t), mix(eveShade, o.eveShade, t),
        mix(deck, o.deck, t), mix(deckTone, o.deckTone, t),
        mix(rock, o.rock, t), mix(haze, o.haze, t), mix(left, o.left, t), mix(right, o.right, t), mix(shade, o.shade, t), mix(flank, o.flank, t),
        mix(hill, o.hill, t), mix(woods, o.woods, t), mix(trees, o.trees, t), mix(mist, o.mist, t),
        mix(wall, o.wall, t), mix(side, o.side, t), mix(roof, o.roof, t), if (t < 0.5f) lamp else o.lamp,
        mix(glitter, o.glitter, t), mix(water, o.water, t), mix(stars, o.stars, t), mix(birds, o.birds, t), mix(smoke, o.smoke, t),
    )

    companion object {
        val Night = Look(
            top = 0.05f, low = 1.5f, from = 36f, to = 130f, halo = 1.15f, haloReach = 13f, haloCap = 1.3f,
            rock = 0.42f, haze = 1.2f, left = 1.68f, right = 0.55f, hill = 1.0f, woods = 0.47f, trees = 0.62f,
            wall = 0.98f, side = 0.86f, roof = 0.6f, lamp = 1f, glitter = 1f, water = 0.84f, stars = 1f, smoke = 1f,
        )
        val PreDawn = Look(
            top = 0.6f, low = 1.85f, from = 40f, to = 125f, halo = 2f, haloReach = 15f, haloCap = 2.12f,
            day = 0.35f, dayLit = 1.7f, dayShade = 0.6f, rock = 0.8f, haze = 1.1f, left = 1.15f, right = 0.8f, hill = 0.95f,
            woods = 0.66f, trees = 0.8f, mist = 0.35f, wall = 1.2f, side = 1f, roof = 0.8f, lamp = 1f, glitter = 0.7f,
            stars = 0.35f, smoke = 0.8f, haloWide = 1f,
        )
        val Dawn = Look(
            top = 1f, low = 2.0f, halo = 2.2f, haloReach = 12f, haloCap = 2.04f, day = 0.42f, dayLit = 3f, dayShade = 0f,
            rock = 1.3f, haze = 1.92f, left = 2.12f, right = 1.42f, shade = 0.42f, hill = 1.55f, woods = 1.36f, trees = 1.1f,
            mist = 1f, glitter = 1f, birds = 1f, smoke = 0.35f, haloWide = 1f, flank = 0.05f, wall = 2.8f,
        )
        val Gold = Look(
            top = 1f, low = 2.0f, halo = 1.7f, haloReach = 18.5f, haloCap = 2.02f, day = 0.72f, dayLit = 3f, dayShade = 0.05f,
            rock = 1.6f, haze = 1.92f, left = 2.42f, right = 1.7f, shade = 0.4f, hill = 1.7f, woods = 1.06f, trees = 1.1f,
            mist = 0.1f, glitter = 1f, birds = 1f, water = 0.86f, haloWide = 1f, flank = 0.1f, wall = 2.8f,
        )
        val Teal = Look(
            top = 1f, low = 2.0f, halo = 1.6f, haloReach = 13f, day = 1f,
            rock = 1.66f, haze = 1.94f, left = 2.64f, right = 1.7f, hill = 1.75f, woods = 1.2f, trees = 1.1f, glitter = 1f, haloWide = 0.2f, flank = 0.3f, wall = 2.8f,
        )
        val Noon = Look(
            top = 1f, low = 2.0f, halo = 1.45f, haloReach = 10.5f, day = 1f,
            rock = 1.4f, haze = 1.92f, left = 2.58f, right = 1.6f, hill = 1.6f, woods = 1.25f, trees = 1f, glitter = 1f, wall = 2.8f,
        )
        val Bright = Look(
            top = 1f, low = 2.0f, halo = 3f, haloReach = 10.5f, haloCap = 2.07f, eve = 1f, eveLit = 2.95f, eveShade = 0.7f,
            rock = 1.33f, haze = 1.38f, left = 1.55f, right = 1.98f, hill = 1.2f, woods = 1.08f, trees = 1f,
            glitter = 1f, birds = 1f, haloWide = 1f, wall = 2.8f,
        )
        val Sunset = Look(
            top = 1f, low = 2.0f, halo = 3f, haloReach = 16.3f, haloCap = 2.1f, eve = 1f, eveLit = 2.75f, eveShade = 0.85f,
            rock = 1.02f, haze = 1.05f, left = 1.22f, right = 1.62f, hill = 1.02f, woods = 0.92f, trees = 1f,
            wall = 1f, side = 0.97f, roof = 0.85f, lamp = 1f, glitter = 1f, birds = 1f, haloWide = 1f,
        )
        val Dusk = Look(
            top = 0.78f, low = 2f, from = 44f, to = 122f, halo = 2.4f, haloReach = 15f, haloCap = 2.05f,
            eve = 1f, eveLit = 1.75f, eveShade = 0.65f, rock = 0.84f, haze = 0.9f, left = 1.05f, right = 1.16f,
            hill = 0.86f, woods = 0.62f, trees = 0.8f, wall = 0.95f, side = 0.86f, roof = 0.7f, lamp = 1f,
            glitter = 1f, stars = 0.45f, birds = 0.6f, smoke = 0.8f, haloWide = 1f,
        )

        // ---- weather
        val Overcast = Look(
            top = 0.7f, low = 1.8f, deck = 1f, deckTone = 0.27f, day = 0.2f, dayLit = 2.0f,
            rock = 1.1f, haze = 1.62f, left = 1.6f, right = 1.5f, hill = 1.33f, woods = 1.17f, trees = 0.9f,
            wall = 2.6f, side = 2.05f, roof = 0.85f, water = 0.9f, smoke = 0.3f,
        )
        val Rain = Look(
            top = 0.3f, low = 1.6f, deck = 1f, deckTone = 0f,
            rock = 0.98f, haze = 1.33f, left = 1.2f, right = 1.28f, hill = 1.24f, woods = 1f, trees = 0.75f,
            wall = 2.55f, side = 2.05f, roof = 0.72f, lamp = 1f, water = 0.86f,
        )
        val Clearing = Look(
            top = 0.8f, low = 2f, deck = 0.85f, deckTone = 0.42f, eve = 0.2f, eveLit = 2.2f,
            rock = 1.2f, haze = 1.54f, left = 1.42f, right = 1.55f, hill = 1.36f, woods = 1.05f, trees = 0.82f,
            wall = 2.55f, side = 2.05f, roof = 0.8f, lamp = 1f, water = 0.9f,
        )
        val NightRain = Look(
            top = 0.1f, low = 1.3f, deck = 1f, deckTone = -0.18f,
            rock = 0.6f, haze = 1f, left = 0.75f, right = 0.72f, hill = 0.85f, woods = 0.55f, trees = 0.5f,
            wall = 1.05f, side = 0.92f, roof = 0.6f, lamp = 1f, water = 0.84f, smoke = 0.6f,
        )
        val Snow = Look(
            top = 1.35f, low = 2.2f, deck = 0.7f, deckTone = 0.95f,
            rock = 1.45f, haze = 2f, left = 2.6f, right = 2.3f, hill = 1.9f, woods = 1.5f, trees = 1.15f, mist = 0.25f,
            wall = 2.7f, side = 2.2f, roof = 2.7f, lamp = 1f, water = 0.86f, smoke = 1f,
        )
        val Fog = Look(
            top = 1.55f, low = 2.1f, from = 0f, to = 90f, deck = 0.35f, deckTone = 0.9f,
            rock = 1.75f, haze = 2.05f, left = 1.9f, right = 1.85f, hill = 1.8f, woods = 1.62f, trees = 1.5f, mist = 1.3f,
            wall = 2.6f, side = 2.2f, roof = 1.1f, lamp = 1f, water = 0.92f,
        )
    }
}
