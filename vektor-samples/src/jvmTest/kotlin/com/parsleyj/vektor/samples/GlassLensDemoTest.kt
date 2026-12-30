package com.parsleyj.vektor.samples

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.render.ShaderEffect
import com.parsleyj.vektor.render.ShaderEffectEntry
import com.parsleyj.vektor.render.shaderEffectsOf
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class GlassLensDemoTest {
    @Test
    fun `rim brightens the scene`() =
        runBlocking {
            val result = VektorRasterizer.rasterizeSvg(GLASS_LENS_DOCUMENT, IntSize(360, 240), effects = lensEffects, timeSeconds = 0f)
            val plain = VektorRasterizer.rasterizeSvg(GLASS_LENS_DOCUMENT.replace(LENS_RECT, ""), IntSize(360, 240))
            val rim = result.bitmap.toPixelMap()[232, 120]
            val background = plain.bitmap.toPixelMap()[232, 120]
            assertTrue(rim.red + rim.green + rim.blue > background.red + background.green + background.blue)
        }

    @Test
    fun `lens magnifies the scene away from its centre`() =
        runBlocking {
            val result = VektorRasterizer.rasterizeSvg(GLASS_LENS_DOCUMENT, IntSize(360, 240), effects = lensEffects, timeSeconds = 0f)
            val plain = VektorRasterizer.rasterizeSvg(GLASS_LENS_DOCUMENT.replace(LENS_RECT, ""), IntSize(360, 240))
            assertNotEquals(plain.bitmap.toPixelMap()[180, 160], result.bitmap.toPixelMap()[180, 160])
        }

    @Test
    fun `outside the lens preserves the scene without issues`() =
        runBlocking {
            val result = VektorRasterizer.rasterizeSvg(GLASS_LENS_DOCUMENT, IntSize(360, 240), effects = lensEffects, timeSeconds = 0f)
            val plain = VektorRasterizer.rasterizeSvg(GLASS_LENS_DOCUMENT.replace(LENS_RECT, ""), IntSize(360, 240))
            assertTrue(result.issues.isEmpty(), "issues: ${result.issues}")
            assertTrue(plain.issues.isEmpty(), "issues: ${plain.issues}")
            assertEquals(plain.bitmap.toPixelMap()[10, 10], result.bitmap.toPixelMap()[10, 10])
        }
}

private const val LENS_RECT = """<rect width="360" height="240" fill="#ffffff" vk:effect="lens"/>"""

private val lensEffects =
    shaderEffectsOf(
        ShaderEffectEntry(
            "lens",
            ShaderEffect(GLASS_LENS_SHADER) {
                uniform("lensCenter", 0.5f, 0.5f)
                uniform("autoDrift", 0f)
            },
        ),
    )
