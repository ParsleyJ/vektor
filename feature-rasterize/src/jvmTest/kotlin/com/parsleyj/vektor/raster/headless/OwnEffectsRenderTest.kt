package com.parsleyj.vektor.raster.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.ArgbColor
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.raster.toRasterPixelMap
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** An element's own filter, clip, mask, opacity and blend mode give the picture that the same give on a `<g>` around it. */
class OwnEffectsRenderTest {
    @Test
    fun `effects on an element look like the same effects on a group around it`() {
        val different = mutableListOf<String>()
        for (element in ELEMENTS) {
            for (choice in 1 until (1 shl EFFECTS.size)) {
                val effects =
                    EFFECTS
                        .filterIndexed {
                            index,
                            _,
                            ->
                            choice and (1 shl index) != 0
                        }.joinToString(separator = " ")
                val own = draw(content = element.value.replace(oldValue = EFFECTS_HERE, newValue = effects))
                val onGroup =
                    draw(content = "<g $effects>${element.value.replace(oldValue = EFFECTS_HERE, newValue = "")}</g>")
                val pixels = own.indices.count { index -> isDifferent(first = own[index], second = onGroup[index]) }
                if (pixels > 0) {
                    different += "${element.key} with $effects: $pixels pixels"
                }
            }
        }
        assertEquals(expected = emptyList(), actual = different)
    }

    @Test
    fun `a mask that hides nothing leaves the blend mode as it is`() {
        for (element in ELEMENTS) {
            val blended = draw(content = element.value.replace(oldValue = EFFECTS_HERE, newValue = BLEND))
            val normal = draw(content = element.value.replace(oldValue = EFFECTS_HERE, newValue = ""))
            val masked =
                draw(content = element.value.replace(oldValue = EFFECTS_HERE, newValue = """$BLEND mask="url(#all)""""))
            assertNotEquals(illegal = normal, actual = blended, message = "${element.key} blends")
            assertEquals(
                expected = 0,
                actual =
                    blended.indices.count { index ->
                        isDifferent(first = blended[index], second = masked[index])
                    },
                message = element.key,
            )
        }
    }

    private fun isDifferent(
        first: Color,
        second: Color,
    ): Boolean =
        abs(x = first.red - second.red) > TOLERANCE ||
            abs(x = first.green - second.green) > TOLERANCE ||
            abs(x = first.blue - second.blue) > TOLERANCE

    private fun draw(content: String): List<Color> {
        val svg =
            """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 $SIDE $SIDE">
              <filter id="blur" x="-50%" y="-50%" width="200%" height="200%"><feGaussianBlur stdDeviation="3"/></filter>
              <clipPath id="circle"><circle cx="32" cy="32" r="18"/></clipPath>
              <mask id="upper" maskUnits="userSpaceOnUse"><rect width="64" height="34" fill="#aaa"/></mask>
              <mask id="all" maskUnits="userSpaceOnUse"><rect width="64" height="64" fill="#fff"/></mask>
              <marker id="dot" markerWidth="8" markerHeight="8" markerUnits="userSpaceOnUse" overflow="visible">
                <circle r="6" fill="#33e"/>
              </marker>
              <rect width="64" height="64" fill="#9c6"/>
              $content
            </svg>
            """.trimIndent()
        return runBlocking {
            val drawing =
                VektorRasterizer.rasterize(
                    document = VektorParser.parse(xml = svg).doc,
                    size = PixelSize(width = SIDE, height = SIDE),
                    background = ArgbColor.WHITE,
                )
            val pixels = drawing.bitmap.toRasterPixelMap()
            List(size = SIDE * SIDE) { index -> pixels[index % SIDE, index / SIDE] }
        }
    }
}

private const val SIDE = 64
private const val TOLERANCE = 0.02f
private const val EFFECTS_HERE = "@"
private const val BLEND = """style="mix-blend-mode:multiply""""

private val EFFECTS =
    listOf(
        """filter="url(#blur)"""",
        """clip-path="url(#circle)"""",
        """mask="url(#upper)"""",
        """opacity="0.5"""",
        BLEND,
    )

private const val RED_PICTURE =
    "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAEklEQVR4nGP4z8CAFWEXHbQSACj/P8Fu7N9hAAAAAElFTkSuQmCC"

private val ELEMENTS =
    mapOf(
        "a shape" to """<rect x="16" y="16" width="32" height="32" fill="#e33" @/>""",
        "a shape with markers" to """<path d="M16 16H48V48H16Z" fill="#e33" marker-start="url(#dot)" @/>""",
        "text" to """<text x="12" y="44" font-size="32" fill="#e33" @>AB</text>""",
        "an image" to """<image x="16" y="16" width="32" height="32" href="$RED_PICTURE" @/>""",
    )
