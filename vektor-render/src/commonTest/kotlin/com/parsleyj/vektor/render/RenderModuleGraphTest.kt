package com.parsleyj.vektor.render

import com.parsleyj.vektor.VektorRasterizer
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The default factory builds a working rasterizer.
 */
class RenderModuleGraphTest {
    @Test
    fun `render module provides everything VektorRasterizer needs`() =
        runTest {
            val rasterizer = VektorRasterizer()
            val doc =
                rasterizer.parser
                    .parse(
                        xml = "<svg xmlns='http://www.w3.org/2000/svg'><rect width='1' height='1'/></svg>",
                    ).doc
            assertEquals(expected = 1, actual = rasterizer.prepareSvgUnloaded(document = doc).tree.size)
        }
}
