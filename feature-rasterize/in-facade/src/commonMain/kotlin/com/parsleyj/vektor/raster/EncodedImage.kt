package com.parsleyj.vektor.raster

import com.parsleyj.vektor.document.InternalVektorApi

private const val ENCODED_IMAGE_DESCRIPTION: String = "EncodedImage(size="

/** Wraps encoded bytes from an outbound encoder. */
@InternalVektorApi
public fun encodedImageOf(data: ByteArray): EncodedImage = EncodedImage(data = data)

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
