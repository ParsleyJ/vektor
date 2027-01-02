package com.parsleyj.vektor.core.writer.internal.inbound

/** The last row of both matrices below, which leaves the alpha as it is. */
private val ALPHA_ROW: List<Float> = listOf(0f, 0f, 0f, 1f, 0f)

/** The matrix that `grayscale(1)` stands for. */
internal val GRAYSCALE: List<Float> = List(size = 3) { listOf(0.2126f, 0.7152f, 0.0722f, 0f, 0f) }.flatten() + ALPHA_ROW

/** The matrix that `sepia(1)` stands for. */
internal val SEPIA: List<Float> =
    listOf(0.393f, 0.769f, 0.189f, 0f, 0f) + listOf(0.349f, 0.686f, 0.168f, 0f, 0f) +
        listOf(0.272f, 0.534f, 0.131f, 0f, 0f) +
        ALPHA_ROW
