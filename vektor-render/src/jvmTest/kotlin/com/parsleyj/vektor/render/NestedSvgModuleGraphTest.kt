package com.parsleyj.vektor.render

import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.DecodedImage
import com.parsleyj.vektor.core.ImageDecoder
import com.parsleyj.vektor.render.internal.di.nestedSvgRasterizer
import com.parsleyj.vektor.render.internal.di.renderModule
import com.parsleyj.vektor.render.internal.di.renderNestedSvgModule
import com.parsleyj.vektor.render.internal.domain.EmbeddedPictureCount
import com.parsleyj.vektor.render.internal.domain.ResolveNestedSvg
import com.parsleyj.vektor.render.internal.outbound.VektorNestedSvgParser
import kotlinx.coroutines.test.runTest
import org.koin.dsl.koinApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame

/**
 * Graph check for [renderNestedSvgModule] (ADR-0030): resolves the one
 * stateless [ResolveNestedSvg] twice from a fresh container and runs it with
 * per-call ports, proving each call reaches its own resolver and its own
 * platform decoder.
 */
class NestedSvgModuleGraphTest {
    @Test
    fun `nested svg module binds one ResolveNestedSvg that reaches each call's own resolver and platform decoder`() =
        runTest {
            val koin = koinApplication { modules(renderModule, renderNestedSvgModule) }.koin
            val rasterizer = VektorRasterizer(koin.get(), koin.get(), koin.get(), koin.get())
            val first = SentinelResolver("first")
            val second = SentinelResolver("second")
            val firstPlatform = RecordingDecoder()
            val secondPlatform = RecordingDecoder()
            val firstResolve = koin.get<ResolveNestedSvg>()
            val secondResolve = koin.get<ResolveNestedSvg>()
            val parser = VektorNestedSvgParser { text -> rasterizer.parser.parse(text).doc }

            assertNotNull(
                secondResolve(
                    NESTED.encodeToByteArray(),
                    emptySet(),
                    parser,
                    nestedSvgRasterizer(rasterizer, secondPlatform, second, null, EmbeddedPictureCount()),
                ),
            )

            assertEquals(1, koin.getAll<ResolveNestedSvg>().size)
            assertSame(firstResolve, secondResolve)
            assertEquals(emptyList(), first.hrefs)
            assertEquals(listOf("file:a.png"), second.hrefs)
            assertEquals(emptyList(), firstPlatform.payloads)
            assertEquals(listOf("second"), secondPlatform.payloads)

            assertNotNull(
                firstResolve(
                    NESTED.encodeToByteArray(),
                    emptySet(),
                    parser,
                    nestedSvgRasterizer(rasterizer, firstPlatform, first, null, EmbeddedPictureCount()),
                ),
            )

            assertEquals(listOf("file:a.png"), first.hrefs)
            assertEquals(listOf("file:a.png"), second.hrefs)
            assertEquals(listOf("first"), firstPlatform.payloads)
            assertEquals(listOf("second"), secondPlatform.payloads)
        }
}

/** Records every href it is asked for and answers each with the bytes of [sentinel]. */
private class SentinelResolver(
    private val sentinel: String,
) : AssetResolver {
    val hrefs: MutableList<String> = mutableListOf()

    override suspend fun resolve(href: String): ByteArray {
        hrefs += href
        return sentinel.encodeToByteArray()
    }
}

/** Records every payload it is asked to decode, as text, and decodes none. */
private class RecordingDecoder : ImageDecoder {
    val payloads: MutableList<String> = mutableListOf()

    override suspend fun decode(bytes: ByteArray): DecodedImage? {
        payloads += bytes.decodeToString()
        return null
    }
}

private const val NESTED: String =
    """<svg xmlns="http://www.w3.org/2000/svg" width="4" height="4"><image href="file:a.png" width="1" height="1"/></svg>"""
