package com.parsleyj.vektor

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
        other is FontData && identity == other.identity && data.contentEquals(other.data)

    override fun hashCode(): Int = 31 * identity.hashCode() + data.contentHashCode()

    override fun toString(): String = "FontData(identity=$identity, size=$size)"
}
