package com.parsleyj.vektor.core

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.geometry.Affine
import org.koin.dsl.koinApplication
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Graph check for [corePipelineModule] and [coreToCanvasModule] (ADR-0030):
 * resolves every dependency of [VektorPipeline] from a fresh container
 * holding only those modules and runs the pipeline built from it. Fails if
 * a binding is removed.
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
}
