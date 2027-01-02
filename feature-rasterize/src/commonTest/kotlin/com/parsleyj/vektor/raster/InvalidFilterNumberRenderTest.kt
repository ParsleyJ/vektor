package com.parsleyj.vektor.raster

import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.raster.ParseResult
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Every number a filter reads, with `VALUE` where the number goes. */
class InvalidFilterNumberRenderTest {
    private val invalid = listOf("NaN", "1e999", "1f")

    private val filters =
        listOf("x", "y", "width", "height").flatMap {
            listOf("""<filter id="f" $it="VALUE"><feOffset/></filter>""", primitive(xml = """<feFlood $it="VALUE"/>"""))
        } +
            listOf(
                """<feGaussianBlur stdDeviation="VALUE"/>""",
                """<feDropShadow dx="VALUE"/>""",
                """<feDropShadow dy="VALUE"/>""",
                """<feDropShadow stdDeviation="VALUE"/>""",
                """<feDropShadow flood-opacity="VALUE"/>""",
                """<feFlood flood-opacity="VALUE"/>""",
                """<feOffset dx="VALUE"/>""",
                """<feOffset dy="VALUE"/>""",
                """<feColorMatrix values="VALUE"/>""",
                """<feColorMatrix values="1 0 0 0 0  0 1 0 0 0  0 0 VALUE 0 0  0 0 0 1 0"/>""",
                """<feColorMatrix type="saturate" values="VALUE"/>""",
                """<feColorMatrix type="hueRotate" values="VALUE"/>""",
                transfer(attributes = """type="linear" slope="VALUE""""),
                transfer(attributes = """type="linear" intercept="VALUE""""),
                transfer(attributes = """type="gamma" amplitude="VALUE""""),
                transfer(attributes = """type="gamma" exponent="VALUE""""),
                transfer(attributes = """type="gamma" offset="VALUE""""),
                transfer(attributes = """type="table" tableValues="VALUE""""),
                transfer(attributes = """type="table" tableValues="0 VALUE""""),
                transfer(attributes = """type="discrete" tableValues="VALUE 1""""),
                """<feMorphology radius="VALUE"/>""",
                """<feMorphology radius="2 VALUE"/>""",
                """<feConvolveMatrix order="VALUE" kernelMatrix="0 0 0 0 1 0 0 0 0"/>""",
                """<feConvolveMatrix order="3 VALUE" kernelMatrix="0 0 0 0 1 0 0 0 0"/>""",
                """<feConvolveMatrix kernelMatrix="VALUE"/>""",
                """<feConvolveMatrix kernelMatrix="0 0 0 0 VALUE 0 0 0 0"/>""",
                convolve(attributes = """divisor="VALUE""""),
                convolve(attributes = """bias="VALUE""""),
                convolve(attributes = """targetX="VALUE""""),
                convolve(attributes = """targetY="VALUE""""),
                """<feComposite in2="SourceGraphic" operator="arithmetic" k1="VALUE"/>""",
                """<feComposite in2="SourceGraphic" operator="arithmetic" k2="VALUE"/>""",
                """<feComposite in2="SourceGraphic" operator="arithmetic" k3="VALUE"/>""",
                """<feComposite in2="SourceGraphic" operator="arithmetic" k4="VALUE"/>""",
                """<feDisplacementMap in2="SourceGraphic" scale="VALUE"/>""",
                """<feTurbulence baseFrequency="VALUE"/>""",
                """<feTurbulence baseFrequency="0.1 VALUE"/>""",
                """<feTurbulence baseFrequency="0.1" numOctaves="VALUE"/>""",
                """<feTurbulence baseFrequency="0.1" seed="VALUE"/>""",
                """<feDiffuseLighting surfaceScale="VALUE"><feDistantLight/></feDiffuseLighting>""",
                """<feDiffuseLighting diffuseConstant="VALUE"><feDistantLight/></feDiffuseLighting>""",
                """<feSpecularLighting surfaceScale="VALUE"><feDistantLight/></feSpecularLighting>""",
                """<feSpecularLighting specularConstant="VALUE"><feDistantLight/></feSpecularLighting>""",
                """<feSpecularLighting specularExponent="VALUE"><feDistantLight/></feSpecularLighting>""",
                light(source = """<feDistantLight azimuth="VALUE"/>"""),
                light(source = """<feDistantLight elevation="VALUE"/>"""),
                light(source = """<fePointLight x="VALUE"/>"""),
                light(source = """<fePointLight y="VALUE"/>"""),
                light(source = """<fePointLight z="VALUE"/>"""),
                light(source = """<feSpotLight x="VALUE"/>"""),
                light(source = """<feSpotLight y="VALUE"/>"""),
                light(source = """<feSpotLight z="VALUE"/>"""),
                light(source = """<feSpotLight z="9" pointsAtX="VALUE"/>"""),
                light(source = """<feSpotLight z="9" pointsAtY="VALUE"/>"""),
                light(source = """<feSpotLight z="9" pointsAtZ="VALUE"/>"""),
                light(source = """<feSpotLight z="9" specularExponent="VALUE"/>"""),
                light(source = """<feSpotLight z="9" limitingConeAngle="VALUE"/>"""),
            ).map(transform = ::primitive)

    private val functions =
        listOf("brightness", "contrast", "grayscale", "invert", "opacity", "saturate", "sepia").flatMap {
            listOf("$it(VALUE)", "$it(VALUE%)")
        } +
            listOf("deg", "rad", "grad", "turn").map { "hue-rotate(VALUE$it)" } +
            listOf(
                "blur(VALUEpx)",
                "drop-shadow(VALUEpx 2px 2px red)",
                "drop-shadow(2px VALUEpx 2px red)",
                "drop-shadow(2px 2px VALUEpx red)",
            )

    @Test
    fun invalidPrimitiveNumbersWarnOnceAndDraw() =
        runTest {
            awaitSkiaRuntime()
            for (template in filters) {
                val control = VektorParser.parse(xml = document(template = template, value = "abc"))
                assertEquals(expected = 1, actual = control.issues.size, message = "$template: ${control.issues}")
                for (value in invalid) {
                    val parsed = VektorParser.parse(xml = document(template = template, value = value))
                    assertEquals(
                        expected = numbers(result = control),
                        actual = numbers(result = parsed),
                        message = "$value in $template",
                    )
                    assertEquals(
                        expected = messages(result = control, value = value),
                        actual = messages(result = parsed, value = value),
                        message = "$value in $template",
                    )
                    VektorRasterizer.rasterize(
                        document = parsed.doc,
                        size = PixelSize(width = SIZE.width, height = SIZE.height),
                    )
                }
            }
        }

    @Test
    fun invalidFunctionNumbersWarnLikeAnyUnreadableNumberAndDraw() =
        runTest {
            awaitSkiaRuntime()
            for (template in functions) {
                val control = VektorParser.parse(xml = styled(template = template, value = "abc"))
                assertTrue(actual = control.issues.isNotEmpty(), message = template)
                for (value in invalid) {
                    val parsed = VektorParser.parse(xml = styled(template = template, value = value))
                    assertEquals(
                        expected = filterOf(result = control),
                        actual = filterOf(result = parsed),
                        message = "$value in $template",
                    )
                    assertEquals(
                        expected = messages(result = control, value = value),
                        actual = messages(result = parsed, value = value),
                        message = "$value in $template",
                    )
                    VektorRasterizer.rasterize(
                        document = parsed.doc,
                        size = PixelSize(width = SIZE.width, height = SIZE.height),
                    )
                }
            }
        }

    private fun primitive(xml: String): String = """<filter id="f">$xml</filter>"""

    private fun transfer(attributes: String): String =
        "<feComponentTransfer><feFuncR $attributes/></feComponentTransfer>"

    private fun convolve(attributes: String): String =
        """<feConvolveMatrix kernelMatrix="0 0 0 0 1 0 0 0 0" $attributes/>"""

    private fun light(source: String): String = "<feDiffuseLighting>$source</feDiffuseLighting>"

    private fun document(
        template: String,
        value: String,
    ): String =
        """<svg viewBox="0 0 40 40">${template.replace(
            oldValue = "VALUE",
            newValue = value,
        )}<rect width="20" height="20" fill="red" filter="url(#f)"/></svg>"""

    private fun styled(
        template: String,
        value: String,
    ): String =
        """<svg viewBox="0 0 40 40"><rect width="20" height="20" fill="red" style="filter:${template.replace(
            oldValue = "VALUE",
            newValue = value,
        )}"/></svg>"""

    private fun numbers(result: ParseResult): List<Any?> {
        val filter = assertIs<SvgFilter>(value = result.doc.root.children[0])
        val primitives: List<FilterPrimitive> = filter.primitives
        return primitives + listOf(filter.x, filter.y, filter.width, filter.height)
    }

    private fun filterOf(result: ParseResult): Any? =
        assertIs<SvgRect>(value = result.doc.root.children[0]).style.filter

    private fun messages(
        result: ParseResult,
        value: String,
    ): List<String> = result.issues.map { it.message.replace(oldValue = "abc", newValue = value) }

    private companion object {
        val SIZE = IntSize(width = 40, height = 40)
    }
}
