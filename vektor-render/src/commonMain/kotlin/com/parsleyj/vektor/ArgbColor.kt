package com.parsleyj.vektor

import kotlin.jvm.JvmInline

private const val CHANNEL_MASK: Int = 0xFF
private const val RED_SHIFT: Int = 16
private const val GREEN_SHIFT: Int = 8

/**
 * A colour stored as one ARGB `Int`: alpha in bits 24..31, red in 16..23, green in 8..15,
 * blue in 0..7.
 */
@JvmInline
public value class ArgbColor(
    public val argb: Int,
) {
    /** The alpha channel in `0..255`. */
    public val alpha: Int get() = (argb ushr 24) and CHANNEL_MASK

    /** The red channel in `0..255`. */
    public val red: Int get() = (argb ushr RED_SHIFT) and CHANNEL_MASK

    /** The green channel in `0..255`. */
    public val green: Int get() = (argb ushr GREEN_SHIFT) and CHANNEL_MASK

    /** The blue channel in `0..255`. */
    public val blue: Int get() = argb and CHANNEL_MASK

    /** Common ARGB colours and factories. */
    public companion object {
        /** Fully transparent black. */
        public val Transparent: ArgbColor = ArgbColor(0x00000000)

        /** Opaque black. */
        public val Black: ArgbColor = ArgbColor(0xFF000000.toInt())

        /** Opaque white. */
        public val White: ArgbColor = ArgbColor(0xFFFFFFFF.toInt())
    }
}
