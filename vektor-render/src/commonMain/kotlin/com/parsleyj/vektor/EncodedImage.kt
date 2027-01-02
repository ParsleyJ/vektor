package com.parsleyj.vektor

private const val ENCODED_IMAGE_DESCRIPTION: String = "EncodedImage(size="

/**
 * An encoded image in a wrapper that keeps its bytes private.
 *
 * The wrapped bytes cannot be mutated from outside: [toByteArray] returns a fresh copy on every
 * call.
 */
public class EncodedImage internal constructor(
    private val data: ByteArray,
) {
    /** Number of encoded bytes. */
    public val size: Int get() = data.size

    /** A fresh copy of the encoded bytes. */
    public val bytes: ByteArray get() = data.copyOf()

    /** A fresh copy of the encoded bytes. */
    public fun toByteArray(): ByteArray = data.copyOf()

    override fun equals(other: Any?): Boolean = other is EncodedImage && data.contentEquals(other = other.data)

    override fun hashCode(): Int = data.contentHashCode()

    override fun toString(): String = "$ENCODED_IMAGE_DESCRIPTION$size)"
}
