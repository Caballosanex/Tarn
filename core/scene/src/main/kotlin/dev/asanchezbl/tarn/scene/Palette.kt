package dev.asanchezbl.tarn.scene

/**
 * Four inks per moment, dark to light, plus the page colour behind the card.
 * The first eleven are sampled from the reference film, Aaditya Chowdhury's Pixel weather. The rest extend the set to weather it does not show.
 */
class Palette(val name: String, ink: Int, deep: Int, mist: Int, light: Int, backdrop: Int) {
    internal val tones = intArrayOf(ink or OPAQUE, deep or OPAQUE, mist or OPAQUE, light or OPAQUE)
    val ink = tones[0]
    val deep = tones[1]
    val mist = tones[2]
    val light = tones[3]
    val backdrop = backdrop or OPAQUE

    operator fun get(tone: Int): Int = tones[tone]

    companion object {
        private const val OPAQUE = 0xFF shl 24

        val Dawn = Palette("dawn", 0x262E48, 0xC2535B, 0xF9A37F, 0xFEE9C2, 0xF4CAA8)
        val Gold = Palette("gold", 0x1C3F48, 0x4F9482, 0xF1C18C, 0xFFF0CA, 0xF2DAAE)
        val Teal = Palette("teal", 0x123D48, 0x158993, 0x85CEC1, 0xFBF2CE, 0xEFE3B8)
        val Noon = Palette("noon", 0x0F394B, 0x1475A7, 0x78C3CC, 0xFDF3D8, 0xE9E1BF)
        val Overcast = Palette("overcast", 0x16384A, 0x2B7091, 0x87B8C1, 0xF7EFD4, 0xD8D3B7)
        val Rain = Palette("rain", 0x122029, 0x36555E, 0x83A29E, 0xEAE5C6, 0x92A59A)
        val Clearing = Palette("clearing", 0x11252A, 0x395E5C, 0x96AD8B, 0xEDEAC4, 0xAEB68E)
        val Bright = Palette("bright", 0x1A2F36, 0x2C7871, 0xE9B45E, 0xFDF1C0, 0xEDCE91)
        val Sunset = Palette("sunset", 0x2A1920, 0xA7362A, 0xF2923C, 0xFDDE94, 0xF0B66F)
        val Dusk = Palette("dusk", 0x131B2E, 0x324E6D, 0xDB7B69, 0xFDD9A5, 0xC68671)
        val Night = Palette("night", 0x091527, 0x1A395D, 0x6092AD, 0xF7E6B3, 0x172D46)

        val NightRain = Palette("night-rain", 0x0A141D, 0x1E3745, 0x567484, 0xDEDCC2, 0x182A35)
        val Snow = Palette("snow", 0x22364A, 0x5F83A6, 0xB4CADB, 0xFDFAF0, 0xD3DEE4)
        val SnowNight = Palette("snow-night", 0x101B31, 0x2F4A70, 0x8AA3C2, 0xF6EFDC, 0x22355A)
        val Fog = Palette("fog", 0x2A3B41, 0x6B8788, 0xB6C3B6, 0xF5EED8, 0xCBD0C0)
        val Murk = Palette("murk", 0x23273B, 0x6C566B, 0xBE9A94, 0xF2DEC6, 0xC9ADA3)
    }
}
