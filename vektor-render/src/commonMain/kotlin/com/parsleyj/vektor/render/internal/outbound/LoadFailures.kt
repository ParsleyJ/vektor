package com.parsleyj.vektor.render.internal.outbound

import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.DecodedImage
import com.parsleyj.vektor.core.ImageDecoder

/**
 * Notes the calls of one load that threw. [com.parsleyj.vektor.core.loadAssets] turns such an exception
 * into a warning, so without this the render tier could not tell a failed
 * load, worth another try, from an image that is unknown or undecodable.
 * One instance serves one load, which loads its images one at a time.
 *
 * **Gotcha:** it must not hold the caller's `onIssue`. The watched resolver of a
 * nested SVG is part of its cache key, and the shared cache outlives the caller.
 */
internal class LoadFailures {
    private var noted: Int = 0
    private var reported: Int = 0

    /** True once a call has thrown: the loaded document is incomplete and must not be cached. */
    public val hasAny: Boolean
        get() = noted > 0

    public fun watch(resolver: AssetResolver): AssetResolver = AssetResolver { href -> noting { resolver.resolve(href) } }

    public fun watch(decoder: ImageDecoder): ImageDecoder =
        object : ImageDecoder {
            override suspend fun decode(bytes: ByteArray): DecodedImage? = noting { decoder.decode(bytes) }
        }

    /** Note an image that failed inside a nested SVG, which makes this load incomplete too. */
    public fun noteNested() {
        noted++
    }

    /** True once for each watched call that threw: the next issue is the warning reported for it. */
    public fun takeUnreported(): Boolean {
        if (reported < noted) {
            reported++
            return true
        }
        return false
    }

    private inline fun <T> noting(call: () -> T): T {
        noted++ // Taken back below, unless the call throws.
        val result = call()
        noted--
        return result
    }
}
