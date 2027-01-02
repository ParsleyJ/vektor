package com.parsleyj.vektor

import kotlin.jvm.JvmInline

/** A CSS numeric font weight, such as 400 for normal or 700 for bold. */
@JvmInline
public value class FontWeight(
    public val weight: Int,
) {
    /** Common weights. */
    public companion object {
        /** Normal weight (400). */
        public val Normal: FontWeight = FontWeight(400)

        /** Bold weight (700). */
        public val Bold: FontWeight = FontWeight(700)
    }
}
