package com.parsleyj.vektor.shared.render.outbound.assets

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.svg
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import com.parsleyj.vektor.build.document
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.ImageRef

/**
 * Pins how [loadAssets] treats a read that ends after its load was
 * cancelled: the load stops there. Keeping the late bytes would reach the
 * decoder; dropping them as a miss would warn and go on to the next image.
 */
class LoadAssetsCancellationTest {
    @Test
    fun `a load cancelled during a read stops before decoding or warning or reading on`() =
        runTest {
            val doc =
                Build.document {
                    svg(viewBox = null) {
                        image(href = "a.png", x = 0f, y = 0f, width = 4f, height = 4f)
                        image(href = "b.png", x = 0f, y = 0f, width = 4f, height = 4f)
                    }
                }
            val reads = mutableListOf<String>()
            val decoded = mutableListOf<ByteArray>()
            val issues = mutableListOf<SvgIssue>()
            val resolver =
                AssetResolver { href ->
                    reads += href
                    currentCoroutineContext().cancel()
                    byteArrayOf(1, 2, 3)
                }
            val decoder =
                object : ImageDecoder {
                    override suspend fun decode(bytes: ByteArray): DecodedImage {
                        decoded += bytes
                        return DecodedImage(width = 1, height = 1, key = LateKey)
                    }
                }
            var failure: Throwable? = null
            launch {
                failure =
                    runCatching {
                        loadAssets(
                            doc = doc,
                            resolver = resolver,
                            decoder = decoder,
                        ) { issues += it }
                    }.exceptionOrNull()
            }.join()
            assertIs<CancellationException>(value = failure)
            assertEquals(expected = listOf(element = "a.png"), actual = reads)
            assertEquals(expected = emptyList(), actual = decoded)
            assertEquals(expected = emptyList(), actual = issues)
        }

    private object LateKey : ImageRef.CustomKey
}
