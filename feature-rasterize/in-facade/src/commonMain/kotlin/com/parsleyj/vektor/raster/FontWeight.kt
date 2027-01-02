package com.parsleyj.vektor.raster

import kotlin.jvm.JvmInline

private const val NORMAL_WEIGHT: Int = 400
private const val BOLD_WEIGHT: Int = 700

/** A CSS numeric font weight, such as 400 for normal or 700 for bold. */
@JvmInline
public value class FontWeight(
    public val weight: Int,
) {
    /** Common weights. */
    public companion object {
        /** Normal weight (400). */
        public val NORMAL: FontWeight = FontWeight(weight = NORMAL_WEIGHT)

        /** Bold weight (700). */
        public val BOLD: FontWeight = FontWeight(weight = BOLD_WEIGHT)
    }
}
