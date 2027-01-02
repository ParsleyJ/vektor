package com.parsleyj.vektor.core

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.internal.di.corePipeline
import com.parsleyj.vektor.core.internal.domain.LoadAssets
import com.parsleyj.vektor.core.internal.outbound.DecoderImageCodec
import com.parsleyj.vektor.core.internal.outbound.ResolverAssetSource
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The core factory builds a working pipeline and asset loader.
 */
class CoreModuleGraphTest {
    @Test
    fun `core modules provide everything VektorPipeline needs`() {
        val pipeline = corePipeline()
        val doc = Build.document { svg(viewBox = null) { rect(x = 0f, y = 0f, width = 1f, height = 1f) } }
        val tree = pipeline.toCanvas(pipeline.renderTree(doc), Affine.identity())
        assertEquals(1, tree.size)
    }

    @Test
    fun `assets module binds one LoadAssets that reaches each call's own resolver`() =
        runTest {
            val first = RecordingResolver(payload = byteArrayOf(1))
            val second = RecordingResolver(payload = byteArrayOf(2))
            val firstDecoder = RecordingDecoder()
            val secondDecoder = RecordingDecoder()
            val firstLoad = LoadAssets()
            val secondLoad = LoadAssets()
            val doc =
                Build.document {
                    svg(viewBox = null) { image(href = "file:a.png", x = 0f, y = 0f, width = 1f, height = 1f) }
                }

            secondLoad(doc, ResolverAssetSource(second), DecoderImageCodec(secondDecoder)) {}

            assertEquals(emptyList(), first.hrefs)
            assertEquals(listOf("file:a.png"), second.hrefs)
            assertEquals(emptyList(), firstDecoder.payloads)
            assertEquals(listOf(listOf<Byte>(2)), secondDecoder.payloads)

            firstLoad(doc, ResolverAssetSource(first), DecoderImageCodec(firstDecoder)) {}

            assertEquals(listOf("file:a.png"), first.hrefs)
            assertEquals(listOf("file:a.png"), second.hrefs)
            assertEquals(listOf(listOf<Byte>(1)), firstDecoder.payloads)
            assertEquals(listOf(listOf<Byte>(2)), secondDecoder.payloads)
        }
}

/** Records every href it is asked for and resolves each to its own [payload]. */
private class RecordingResolver(
    private val payload: ByteArray,
) : AssetResolver {
    val hrefs: MutableList<String> = mutableListOf()

    override suspend fun resolve(href: String): ByteArray {
        hrefs += href
        return payload
    }
}

/** Records every payload it is asked to decode and decodes none. */
private class RecordingDecoder : ImageDecoder {
    val payloads: MutableList<List<Byte>> = mutableListOf()

    override suspend fun decode(bytes: ByteArray): DecodedImage? {
        payloads += bytes.toList()
        return null
    }
}
