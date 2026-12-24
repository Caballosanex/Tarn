package dev.asanchezbl.tarn.scene

/**
 * Pixel sprites. Legend for the cottage:
 * '#' trim, 'G' gable wall, 'g' gable under the eave, 'S' long wall, 's' long wall under the eave, 'P' window pane,
 * 'C' window cross, 'D' door, 'K' door knob, digits are roof boards (tone in tenths), 'c' chimney, 't' its cap.
 */
internal object Cottage {
    const val X = 178
    const val Y = 112
    val rows = arrayOf(
        ".............................ttttttt........", // 112
        ".............................######.........", // 113
        "...............................ccccc........", // 114
        "................................ccc.........", // 115
        ".........##.................................", // 116
        "........#####99999999999999999999999999999..", // 117
        ".......##GG##5555555555555555555555555555555", // 118
        ".......##GG##6666666666666666666666666666666", // 119
        "......##GGGG##999999999999999999999999999999", // 120
        ".....##GGGGGG##11111111111111111111111111111", // 121
        "....##GGGGGGGG##8888888888888888888888888888", // 122
        "...##GGGGPPGGGG##666666666666666666666666666", // 123
        "...##GGGPPPPGGG##555555555555555555555555555", // 124
        "..##GGGGGPPGGGGG##88888888888888888888888888", // 125
        ".##GGGGGGGGGGGGGG##9999999999999999999999999", // 126
        "##GGGGGGGGGGGGGGGG##########################", // 127
        "..ggggggggggggggggssssssssssssssssssssss....", // 128
        "..GGGGGGGGGGGGGGGGSSSSSSSSSSSSSSSSSSSSSS....", // 129
        "..GGGGGPPCPPGGGGGGSSSSPPCPPSSSSSSSSPPCPP....", // 130
        "..GGGGGPPCPPGGGGGGSSSSPPCPPSSDDDDSSPPCPP....", // 131
        "..GGGGGCCCCCGGGGGGSSSSCCCCCSSDDDDSSCCCCC....", // 132
        "..GGGGGPPCPPGGGGGGSSSSPPCPPSSDDDDSSPPCPP....", // 133
        "..GGGGGPPCPPGGGGGGSSSSPPCPPSSDDDKSSPPCPP....", // 134
        "..GGGGGGGGGGGGGGGGSSSSSSSSSSSDDDDSSSSSSS....", // 135
        "..GGGGGGGGGGGGGGGGSSSSSSSSSSSDDDDSSSSSSS....", // 136
        "..GGGGGGGGGGGGGGGGSSSSSSSSSSSDDDDSSSSSSS....", // 137
        ".#########################################..", // 138
        ".#########################################..", // 139
    )

    const val BOAT_X = 102
    const val BOAT_Y = 158
    /** 'L' lit rim, 'M' planks, '#' keel shadow. */
    val boat = arrayOf(
        "LL.......................LL",
        "LLL.....................LLL",
        ".LLLLLLLLLLLLLLLLLLLLLLLLL.",
        "..MMMMMMMMMMMMMMMMMMMMMMM..",
        "...LLLLLLLLLLLLLLLLLLLLL...",
        "....##################.....",
    )
}
