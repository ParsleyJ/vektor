package com.parsleyj.vektor.shared.render.inbound.facade

import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.ImageDecoder

/**
 * Notes the calls of one load that threw. `loadAssets` turns such an exception
 * into a warning, so without this the render tier could not tell a failed
 * load, worth another try, from an image that is unknown or undecodable.
 * One instance serves one load, which loads its images one at a time.
 */
public class LoadFailures {
    private var noted: Int = 0
    private var reported: Int = 0

    /** True once a call has thrown: the loaded document is incomplete and must not be cached. */
    public val hasAny: Boolean
        get() = noted > 0

    /** A resolver that notes whenever [resolver] throws. */
    public fun watch(resolver: AssetResolver): AssetResolver =
        AssetResolver { href ->
            noting {
                resolver.resolve(href = href)
            }
        }

    /** A decoder that notes whenever [decoder] throws. */
    public fun watch(decoder: ImageDecoder): ImageDecoder =
        object : ImageDecoder {
            override suspend fun decode(bytes: ByteArray): DecodedImage? = noting { decoder.decode(bytes = bytes) }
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
