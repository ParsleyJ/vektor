package com.parsleyj.vektor.raster

private const val HASH_MULTIPLIER: Int = 31
private const val FONT_DATA_DESCRIPTION: String = "FontData(identity="
private const val FONT_DATA_SIZE: String = ", size="

/**
 * A font face returned by [RasterFontResolver]: a stable [identity] plus the font file's bytes in a
 * wrapper that cannot be mutated from outside.
 *
 * @property identity a stable name for this face, used as its font cache identity.
 */
public class FontData(
    public val identity: String,
    data: ByteArray,
) {
    private val data: ByteArray = data.copyOf()

    /** Number of font bytes. */
    public val size: Int get() = data.size

    /** A fresh copy of the font bytes. */
    public val bytes: ByteArray get() = data.copyOf()

    /** A fresh copy of the font bytes. */
    public fun toByteArray(): ByteArray = data.copyOf()

    override fun equals(other: Any?): Boolean =
        other is FontData && identity == other.identity && data.contentEquals(other = other.data)

    override fun hashCode(): Int = HASH_MULTIPLIER * identity.hashCode() + data.contentHashCode()

    override fun toString(): String = "$FONT_DATA_DESCRIPTION$identity$FONT_DATA_SIZE$size)"
}
