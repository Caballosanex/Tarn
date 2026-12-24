package dev.asanchezbl.tarn.watch

import dev.asanchezbl.tarn.scene.Vista

/** Writes the watch face, in the format the system reads. One screen pixel is one unit. */
object FaceDocument {
    private const val SIZE = Glance.FACE
    private const val SLOT = Vista.SLOT * 2
    private const val CREAM = "#FFFDF3D8"
    private const val APP = "dev.asanchezbl.tarn"

    /** Where the numerals go: a cell for each, and a narrow one for the colon. */
    const val CELL = 80
    const val COLON = 24
    const val TALL = 128
    private const val TIME = 4 * CELL + COLON
    private const val TIME_Y = 86

    /** The pictures the face has of its own, for the hours up to and including the number. */
    val HOURS = listOf("night" to 5, "dawn" to 7, "morning" to 10, "noon" to 14, "afternoon" to 17, "sunset" to 18, "dusk" to 20, "evening" to 22)

    /** What the watch offers of its own accord for each slot. The watch maker's other numbers have no public name. */
    private val FIRST = listOf("HEART_RATE" to "SHORT_TEXT", "STEP_COUNT" to "SHORT_TEXT", "EMPTY" to "EMPTY", "EMPTY" to "EMPTY")

    private const val BOX = """x="0" y="0" width="$SIZE" height="$SIZE""""
    private const val ACTIVE = """<Variant mode="AMBIENT" target="alpha" value="0" />"""
    private const val AMBIENT = """<Variant mode="AMBIENT" target="alpha" value="255" />"""

    fun write(): String = buildString {
        append("""<?xml version="1.0" encoding="utf-8"?>
<!-- Written by FaceDocument in the tests of the wear module. Change it there. -->
<WatchFace width="$SIZE" height="$SIZE" clipShape="CIRCLE">
<Metadata key="CLOCK_TYPE" value="DIGITAL" />
<Metadata key="PREVIEW_TIME" value="10:08:32" />
<BitmapFonts>
""")
        for (kind in listOf("digit", "rest")) {
            append("<BitmapFont name=\"$kind\">\n")
            for (d in 0..9) append("<Character name=\"$d\" resource=\"${kind}_$d\" width=\"$CELL\" height=\"$TALL\" />\n")
            append("<Character name=\":\" resource=\"${kind}_colon\" width=\"$COLON\" height=\"$TALL\" />\n</BitmapFont>\n")
        }
        append("</BitmapFonts>\n<Scene backgroundColor=\"#FF000000\">\n")

        append("<!-- The lake on its own, until the app has painted one. -->\n<Group name=\"painted\" $BOX>\n$ACTIVE\n<Condition>\n<Expressions>\n")
        for ((name, last) in HOURS) append("<Expression name=\"$name\"><![CDATA[[HOUR_0_23] <= $last]]></Expression>\n")
        append("</Expressions>\n")
        for ((name, _) in HOURS) append("<Compare expression=\"$name\">${picture("lake_$name")}</Compare>\n")
        append("<Default>${picture("lake_night")}</Default>\n</Condition>\n</Group>\n")

        append("""<!-- The lake with your weather. First, and with the lowest number, so the slots over it get their taps. -->
<ComplicationSlot name="lake" $BOX slotId="0" displayName="slot_lake" isCustomizable="TRUE" supportedTypes="PHOTO_IMAGE EMPTY">
$ACTIVE
<DefaultProviderPolicy primaryProvider="$APP/$APP.watch.FacePicture" primaryProviderType="PHOTO_IMAGE" defaultSystemProvider="EMPTY" defaultSystemProviderType="EMPTY" />
<BoundingBox $BOX />
<!-- A sheet of ${Film.FRAMES} pictures that slides past: a row for each second, a column for each eighth of it. -->
<Complication type="PHOTO_IMAGE">
<PartImage x="0" y="0" width="${SIZE * Film.ACROSS}" height="${SIZE * Film.DOWN}">
<Transform target="x" value="-$SIZE * (floor([SECOND_MILLISECOND] * ${Film.ACROSS}) % ${Film.ACROSS})" />
<Transform target="y" value="-$SIZE * (floor([SECOND_MILLISECOND]) % ${Film.DOWN})" />
<Image resource="[COMPLICATION.PHOTO_IMAGE]" />
</PartImage>
</Complication>
<Complication type="EMPTY" />
</ComplicationSlot>
<!-- At rest: little light, and only what the watch can keep right without waking anything. -->
<PartImage $BOX alpha="0">
$AMBIENT
<Image resource="rest_lake" />
</PartImage>
""")
        append(clock("digit", "", ACTIVE))
        append(clock("rest", " alpha=\"0\"", AMBIENT))
        append("""<PartText x="148" y="52" width="160" height="32">
<Variant mode="AMBIENT" target="alpha" value="120" />
<Text align="CENTER"><Font family="tarn_sans" size="22" color="$CREAM"><Shadow color="#B0060C16" offsetX="1.5" offsetY="1.5" radius="1"><Upper><Template>%s %s<Parameter expression="[DAY_OF_WEEK_S]" /><Parameter expression="[DAY]" /></Template></Upper></Shadow></Font></Text>
</PartText>
""")
        Vista.SLOTS.forEachIndexed { i, (cx, cy) -> append(slot(i + 1, cx * 2 - SLOT / 2, cy * 2 - SLOT / 2, FIRST[i])) }
        append("""<!-- The name of the city opens the app. -->
<Group name="open" x="108" y="0" width="240" height="50">
<Launch target="$APP/$APP.watch.WatchActivity" />
<PartDraw x="0" y="0" width="240" height="50"><Rectangle x="0" y="0" width="240" height="50"><Fill color="#00000000" /></Rectangle></PartDraw>
</Group>
</Scene>
</WatchFace>
""")
    }

    private fun picture(resource: String) = "<PartImage $BOX><Image resource=\"$resource\" /></PartImage>"

    private fun clock(font: String, alpha: String, variant: String) = """<DigitalClock x="${(SIZE - TIME) / 2}" y="$TIME_Y" width="$TIME" height="$TALL"$alpha>
$variant
<TimeText format="hh:mm" hourFormat="SYNC_TO_DEVICE" align="CENTER" x="0" y="0" width="$TIME" height="$TALL"><BitmapFont family="$font" size="$TALL" /></TimeText>
</DigitalClock>
"""

    private fun slot(id: Int, x: Int, y: Int, first: Pair<String, String>) = """<ComplicationSlot name="slot_$id" x="$x" y="$y" width="$SLOT" height="$SLOT" slotId="$id" displayName="slot_$id" isCustomizable="TRUE" supportedTypes="RANGED_VALUE GOAL_PROGRESS SHORT_TEXT MONOCHROMATIC_IMAGE SMALL_IMAGE EMPTY">
<DefaultProviderPolicy defaultSystemProvider="${first.first}" defaultSystemProviderType="${first.second}" />
<BoundingOval x="0" y="0" width="$SLOT" height="$SLOT" />
<Complication type="RANGED_VALUE">
${ring("(clamp([COMPLICATION.RANGED_VALUE_VALUE], [COMPLICATION.RANGED_VALUE_MIN], [COMPLICATION.RANGED_VALUE_MAX]) - [COMPLICATION.RANGED_VALUE_MIN]) / ([COMPLICATION.RANGED_VALUE_MAX] - [COMPLICATION.RANGED_VALUE_MIN])")}
${reading("[COMPLICATION.RANGED_VALUE_VALUE]")}
</Complication>
<Complication type="GOAL_PROGRESS">
${ring("clamp([COMPLICATION.GOAL_PROGRESS_VALUE], 0, [COMPLICATION.GOAL_PROGRESS_TARGET_VALUE]) / [COMPLICATION.GOAL_PROGRESS_TARGET_VALUE]")}
${reading("[COMPLICATION.GOAL_PROGRESS_VALUE]")}
</Complication>
<Complication type="SHORT_TEXT">
${reading(null)}
</Complication>
<Complication type="MONOCHROMATIC_IMAGE">
${icon("[COMPLICATION.MONOCHROMATIC_IMAGE]", 22, 22, 44, CREAM)}
</Complication>
<Complication type="SMALL_IMAGE">
${icon("[COMPLICATION.SMALL_IMAGE]", 20, 20, 48)}
</Complication>
<Complication type="EMPTY">
<PartImage x="32" y="32" width="24" height="24" alpha="150">$ACTIVE<Image resource="plus" /></PartImage>
</Complication>
</ComplicationSlot>
"""

    /** A picture over a number. When there is no picture its name, and when there is no text the bare value. */
    private fun reading(value: String?): String {
        val expressions = mutableListOf(
            "picture" to "[COMPLICATION.MONOCHROMATIC_IMAGE] != null",
            "photo" to "[COMPLICATION.SMALL_IMAGE] != null",
            "name" to "[COMPLICATION.TITLE] != null",
        )
        val text = text("%s", "[COMPLICATION.TEXT]", 16, 38, 56, 34, 28)
        val head = """<Condition>
<Expressions>
${expressions.joinToString("\n") { (n, e) -> "<Expression name=\"$n\"><![CDATA[$e]]></Expression>" }}
</Expressions>
<Compare expression="picture">${icon("[COMPLICATION.MONOCHROMATIC_IMAGE]", 32, 12, 24, CREAM)}</Compare>
<Compare expression="photo">${icon("[COMPLICATION.SMALL_IMAGE]", 32, 12, 24)}</Compare>
<Compare expression="name">${text("%s", "[COMPLICATION.TITLE]", 17, 14, 54, 22, 18)}</Compare>
</Condition>
"""
        if (value == null) return head + text
        return """$head<Condition>
<Expressions>
<Expression name="words"><![CDATA[[COMPLICATION.TEXT] != null]]></Expression>
</Expressions>
<Compare expression="words">$text</Compare>
<Default>${text("%s", "round($value)", 16, 38, 56, 34, 28)}</Default>
</Condition>"""
    }

    private fun text(format: String, expression: String, x: Int, y: Int, w: Int, h: Int, size: Int) =
        """<PartText x="$x" y="$y" width="$w" height="$h"><Variant mode="AMBIENT" target="alpha" value="150" /><Text align="CENTER" isAutoSize="TRUE" ellipsis="TRUE" maxLines="1"><Font family="tarn_sans" size="$size" color="$CREAM"><Template>$format<Parameter expression="$expression" /></Template></Font></Text></PartText>"""

    private fun icon(resource: String, x: Int, y: Int, size: Int, tint: String? = null) =
        """<PartImage x="$x" y="$y" width="$size" height="$size"${if (tint == null) "" else " tintColor=\"$tint\""}><Variant mode="AMBIENT" target="alpha" value="110" /><Image resource="$resource" /></PartImage>"""

    /** Short strokes, which suit the pixels better than a smooth line. */
    private fun ring(share: String): String {
        fun arc(color: String, transform: String) =
            """<Arc centerX="44" centerY="44" width="78" height="78" startAngle="-140" endAngle="140"><Stroke color="$color" thickness="4" dashIntervals="5 3" />$transform</Arc>"""
        return """<PartDraw x="0" y="0" width="$SLOT" height="$SLOT">$ACTIVE
${arc("#40FDF3D8", "")}
${arc(CREAM, "<Transform target=\"endAngle\" value=\"-140 + ($share) * 280\" />")}
</PartDraw>"""
    }
}
