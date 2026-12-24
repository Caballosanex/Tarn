package dev.asanchezbl.tarn.watch

/** How the moving lake is laid out on its sheet. The watch face reads it by the second and the eighth of a second. */
object Film {
    /** Every row is one second. */
    const val ACROSS = 8

    /** Five seconds suit the waves best, and go into a minute without a rest. */
    const val DOWN = 5
    const val SECONDS = DOWN
    const val FRAMES = ACROSS * DOWN
}
