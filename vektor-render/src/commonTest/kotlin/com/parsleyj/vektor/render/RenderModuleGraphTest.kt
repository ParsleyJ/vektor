package com.parsleyj.vektor.render

import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.render.internal.di.renderModule
import kotlinx.coroutines.test.runTest
import org.koin.dsl.koinApplication
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Graph check for [renderModule] (ADR-0030): resolves every dependency of
 * [VektorRasterizer] from a fresh container holding only [renderModule] and
 * runs the rasterizer built from it. Fails if a binding is removed.
 *
 * Koin's reflective `verify()` cannot do this: it only inspects public
 * constructors, and [VektorRasterizer]'s is internal while [TreeRenderer]
 * is an interface.
 */
class RenderModuleGraphTest {
    @Test
    fun `render module provides everything VektorRasterizer needs`() =
        runTest {
            val koin = koinApplication { modules(renderModule) }.koin
            val rasterizer = VektorRasterizer(koin.get(), koin.get(), koin.get(), koin.get())
            val doc = rasterizer.parser.parse("<svg xmlns='http://www.w3.org/2000/svg'><rect width='1' height='1'/></svg>").doc
            assertEquals(1, rasterizer.prepareSvgUnloaded(doc).tree.size)
        }
}
