package com.parsleyj.vektor.core.internal.outbound

import com.parsleyj.vektor.core.DecodedImage
import com.parsleyj.vektor.core.ImageDecoder
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.internal.domain.AssetRead
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertSame

/** The compatibility bindings from the public resolver and decoder to the outbound contracts. */
class AssetBindingsTest {
    private val payload = byteArrayOf(1, 2, 3)

    @Test
    fun `resolved bytes read as Found`() =
        runTest {
            val read = ResolverAssetSource { payload }.bytes("a.png").first()
            assertSame(payload, assertIs<AssetRead.Found>(read).bytes)
        }

    @Test
    fun `a null resolution reads as Missing`() =
        runTest {
            assertSame(AssetRead.Missing, ResolverAssetSource { null }.bytes("a.png").first())
        }

    @Test
    fun `a resolver exception reads as Failed with that exception`() =
        runTest {
            val failure = IllegalStateException("disk gone")
            val read = ResolverAssetSource { throw failure }.bytes("a.png").first()
            assertSame(failure, assertIs<AssetRead.Failed>(read).reason)
        }

    @Test
    fun `a resolver's own cancellation propagates instead of reading as Failed`() =
        runTest {
            val thrown = CancellationException("stop")
            val source = ResolverAssetSource { throw thrown }
            assertSame(thrown, assertFailsWith<CancellationException> { source.bytes("a.png").first() })
        }

    @Test
    fun `a read that ends after its caller is cancelled emits nothing`() =
        runTest {
            val reads = mutableListOf<AssetRead>()
            var failure: Throwable? = null
            launch {
                val source =
                    ResolverAssetSource {
                        currentCoroutineContext().cancel()
                        throw IllegalStateException("late failure")
                    }
                failure = runCatching { reads += source.bytes("a.png").first() }.exceptionOrNull()
            }.join()
            assertIs<CancellationException>(failure)
            assertEquals(emptyList(), reads)
        }

    @Test
    fun `each collection calls the resolver once and emits once`() =
        runTest {
            val calls = mutableListOf<String>()
            val source =
                ResolverAssetSource { href ->
                    calls += href
                    payload
                }
            val feed = source.bytes("a.png")
            val reads = mutableListOf<AssetRead>()
            feed.collect { reads += it }
            assertEquals(1, reads.size)
            assertEquals(listOf("a.png"), calls)
            feed.first()
            assertEquals(listOf("a.png", "a.png"), calls)
        }

    @Test
    fun `a collector exception escapes unchanged and is not read as Failed`() =
        runTest {
            val calls = mutableListOf<String>()
            val sentinel = IllegalStateException("collector broke")
            val source =
                ResolverAssetSource { href ->
                    calls += href
                    payload
                }
            val thrown = assertFailsWith<IllegalStateException> { source.bytes("a.png").collect { throw sentinel } }
            assertSame(sentinel, thrown)
            assertEquals(listOf("a.png"), calls)
        }

    @Test
    fun `codec delegates to the given decoder`() =
        runTest {
            val decoded = DecodedImage(width = 4, height = 2, key = TestKey)
            val seen = mutableListOf<ByteArray>()
            val decoder =
                object : ImageDecoder {
                    override suspend fun decode(bytes: ByteArray): DecodedImage {
                        seen += bytes
                        return decoded
                    }
                }
            assertSame(decoded, DecoderImageCodec(decoder).decode(payload))
            assertEquals(listOf(payload), seen)
        }

    private object TestKey : ImageRef.CustomKey
}
