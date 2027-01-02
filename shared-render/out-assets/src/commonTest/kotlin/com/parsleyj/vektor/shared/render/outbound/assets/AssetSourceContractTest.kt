package com.parsleyj.vektor.shared.render.outbound.assets

import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.shared.render.domain.AssetRead
import com.parsleyj.vektor.shared.render.domain.AssetSource
import com.parsleyj.vektor.shared.render.domain.ImageCodec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame

/** Behaviour every [AssetSource] implementation shares: one read per collection, failures as data. */
abstract class AssetSourceContractTest {
    protected abstract fun createSource(resolver: AssetResolver): AssetSource

    @Test
    fun `found bytes emit one Found read`() =
        runTest {
            val bytes = byteArrayOf(1, 2, 3)
            val source = createSource(resolver = AssetResolver { bytes })

            val reads = source.bytes(href = "a.png").toList()

            assertEquals(expected = 1, actual = reads.size)
            assertEquals(expected = bytes.toList(), actual = assertIs<AssetRead.Found>(value = reads.single()).bytes.toList())
        }

    @Test
    fun `a null resolution emits one Missing read`() =
        runTest {
            val reads = createSource(resolver = AssetResolver { null }).bytes(href = "a.png").toList()

            assertEquals(expected = listOf(element = AssetRead.Missing), actual = reads)
        }

    @Test
    fun `a resolver exception emits one Failed read carrying it`() =
        runTest {
            val failure = IllegalStateException("disk gone")

            val read = createSource(resolver = AssetResolver { throw failure }).bytes(href = "a.png").first()

            assertSame(expected = failure, actual = assertIs<AssetRead.Failed>(value = read).reason)
        }

    @Test
    fun `resolver cancellation propagates`() =
        runTest {
            var failure: Throwable? = null
            launch {
                val source =
                    createSource(
                        resolver =
                            AssetResolver {
                                currentCoroutineContext().cancel()
                                byteArrayOf(1)
                            },
                    )
                failure = runCatching { source.bytes(href = "a.png").toList() }.exceptionOrNull()
            }.join()

            assertIs<CancellationException>(value = failure)
        }
}

class ResolverAssetSourceContractTest : AssetSourceContractTest() {
    override fun createSource(resolver: AssetResolver): AssetSource = ResolverAssetSource(resolver = resolver)
}

/** Behaviour every [ImageCodec] implementation shares. */
abstract class ImageCodecContractTest {
    protected abstract fun createCodec(decoder: ImageDecoder): ImageCodec

    @Test
    fun `codec returns the decoder's image`() =
        runTest {
            val image = DecodedImage(width = 1, height = 1, key = CodecKey())
            val codec = createCodec(decoder = object : ImageDecoder {
                override suspend fun decode(bytes: ByteArray): DecodedImage? = image
            })

            assertSame(expected = image, actual = codec.decode(bytes = byteArrayOf(1)))
        }

    @Test
    fun `codec returns null when the decoder rejects the payload`() =
        runTest {
            val codec = createCodec(decoder = object : ImageDecoder {
                override suspend fun decode(bytes: ByteArray): DecodedImage? = null
            })

            assertEquals(expected = null, actual = codec.decode(bytes = byteArrayOf(1)))
        }
}

class DecoderImageCodecContractTest : ImageCodecContractTest() {
    override fun createCodec(decoder: ImageDecoder): ImageCodec = DecoderImageCodec(decoder = decoder)
}

private class CodecKey : ImageRef.CustomKey
