package com.parsleyj.vektor.core

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.internal.domain.LoadAssets
import kotlinx.coroutines.test.runTest
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame

/**
 * Graph check for [corePipelineModule] and [coreToCanvasModule] (ADR-0030):
 * resolves every dependency of [VektorPipeline] from a fresh container
 * holding only those modules and runs the pipeline built from it. Fails if
 * a binding is removed. [coreAssetsModule] is checked the same way, by
 * resolving [LoadAssets] with its per-call parameters and running it.
 *
 * Koin's reflective `verify()` cannot do this: it only inspects public
 * constructors, and [VektorPipeline]'s is internal while its dependencies
 * are interfaces.
 */
class CoreModuleGraphTest {
    @Test
    fun `core modules provide everything VektorPipeline needs`() {
        val koin = koinApplication { modules(corePipelineModule, coreToCanvasModule) }.koin
        val pipeline = VektorPipeline(koin.get(), koin.get(), koin.get(), koin.get())
        val doc = Build.document { svg(viewBox = null) { rect(x = 0f, y = 0f, width = 1f, height = 1f) } }
        val tree = pipeline.toCanvas(pipeline.renderTree(doc), Affine.identity())
        assertEquals(1, tree.size)
    }

    @Test
    fun `assets module builds a LoadAssets per lookup wired to its own resolver`() =
        runTest {
            val koin = koinApplication { modules(coreAssetsModule) }.koin
            val first = RecordingResolver()
            val second = RecordingResolver()
            val decoder = NullDecoder()
            val firstLoad = koin.get<LoadAssets> { parametersOf(first, decoder) }
            val secondLoad = koin.get<LoadAssets> { parametersOf(second, decoder) }
            val doc =
                Build.document {
                    svg(viewBox = null) { image(href = "file:a.png", x = 0f, y = 0f, width = 1f, height = 1f) }
                }

            secondLoad(doc) {}

            assertNotSame(firstLoad, secondLoad)
            assertEquals(emptyList(), first.hrefs)
            assertEquals(listOf("file:a.png"), second.hrefs)

            firstLoad(doc) {}

            assertEquals(listOf("file:a.png"), first.hrefs)
            assertEquals(listOf("file:a.png"), second.hrefs)
        }
}

/** Records every href it is asked for and resolves none. */
private class RecordingResolver : AssetResolver {
    val hrefs: MutableList<String> = mutableListOf()

    override suspend fun resolve(href: String): ByteArray? {
        hrefs += href
        return null
    }
}

/** Decodes nothing; the test resolvers never produce bytes. */
private class NullDecoder : ImageDecoder {
    override suspend fun decode(bytes: ByteArray): DecodedImage? = null
}
