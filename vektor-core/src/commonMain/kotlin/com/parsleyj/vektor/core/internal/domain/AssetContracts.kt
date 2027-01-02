package com.parsleyj.vektor.core.internal.domain

import com.parsleyj.vektor.document.DecodedImage
import kotlinx.coroutines.flow.Flow

/**
 * Encoded bytes for image references, read as an outbound feed.
 *
 * Each collection of [bytes] emits exactly one [AssetRead] and completes.
 * Completing without an emission breaks the contract; callers treat it as
 * a failed read, not as [AssetRead.Missing]. Cancellation propagates and is
 * never reported as [AssetRead.Failed].
 */
internal fun interface AssetSource {
    /** One cold read of the bytes behind [href]. */
    public fun bytes(href: String): Flow<AssetRead>
}

/** The outcome of one [AssetSource.bytes] read. */
internal sealed interface AssetRead {
    /** The source produced the encoded [bytes]. */
    public class Found(
        public val bytes: ByteArray,
    ) : AssetRead

    /** The source does not handle the reference. */
    public data object Missing : AssetRead

    /** The source failed with [reason], which was not a cancellation. */
    public class Failed(
        public val reason: Exception,
    ) : AssetRead
}

/**
 * Decodes encoded image bytes. The decoded handle stays owned by the
 * backend that minted it.
 */
internal fun interface ImageCodec {
    /** Decode [bytes], or `null` when the payload is not a decodable image. */
    public suspend fun decode(bytes: ByteArray): DecodedImage?
}
