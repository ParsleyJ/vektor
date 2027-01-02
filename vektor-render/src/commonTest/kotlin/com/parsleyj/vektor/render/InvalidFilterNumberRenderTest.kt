package com.parsleyj.vektor.render

import com.parsleyj.vektor.PixelSize
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.parser.ParseResult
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
            listOf("""<filter id="f" $it="VALUE"><feOffset/></filter>""", primitive("""<feFlood $it="VALUE"/>"""))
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
                transfer("""type="linear" slope="VALUE""""),
                transfer("""type="linear" intercept="VALUE""""),
                transfer("""type="gamma" amplitude="VALUE""""),
                transfer("""type="gamma" exponent="VALUE""""),
                transfer("""type="gamma" offset="VALUE""""),
                transfer("""type="table" tableValues="VALUE""""),
                transfer("""type="table" tableValues="0 VALUE""""),
                transfer("""type="discrete" tableValues="VALUE 1""""),
                """<feMorphology radius="VALUE"/>""",
                """<feMorphology radius="2 VALUE"/>""",
                """<feConvolveMatrix order="VALUE" kernelMatrix="0 0 0 0 1 0 0 0 0"/>""",
                """<feConvolveMatrix order="3 VALUE" kernelMatrix="0 0 0 0 1 0 0 0 0"/>""",
                """<feConvolveMatrix kernelMatrix="VALUE"/>""",
                """<feConvolveMatrix kernelMatrix="0 0 0 0 VALUE 0 0 0 0"/>""",
                convolve("""divisor="VALUE""""),
                convolve("""bias="VALUE""""),
                convolve("""targetX="VALUE""""),
                convolve("""targetY="VALUE""""),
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
                light("""<feDistantLight azimuth="VALUE"/>"""),
                light("""<feDistantLight elevation="VALUE"/>"""),
                light("""<fePointLight x="VALUE"/>"""),
                light("""<fePointLight y="VALUE"/>"""),
                light("""<fePointLight z="VALUE"/>"""),
                light("""<feSpotLight x="VALUE"/>"""),
                light("""<feSpotLight y="VALUE"/>"""),
                light("""<feSpotLight z="VALUE"/>"""),
                light("""<feSpotLight z="9" pointsAtX="VALUE"/>"""),
                light("""<feSpotLight z="9" pointsAtY="VALUE"/>"""),
                light("""<feSpotLight z="9" pointsAtZ="VALUE"/>"""),
                light("""<feSpotLight z="9" specularExponent="VALUE"/>"""),
                light("""<feSpotLight z="9" limitingConeAngle="VALUE"/>"""),
            ).map(::primitive)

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
                val control = VektorParser.parse(document(template, "abc"))
                assertEquals(1, control.issues.size, "$template: ${control.issues}")
                for (value in invalid) {
                    val parsed = VektorParser.parse(document(template, value))
                    assertEquals(numbers(control), numbers(parsed), "$value in $template")
                    assertEquals(messages(control, value), messages(parsed, value), "$value in $template")
                    VektorRasterizer.rasterize(parsed.doc, PixelSize(SIZE.width, SIZE.height))
                }
            }
        }

    @Test
    fun invalidFunctionNumbersWarnLikeAnyUnreadableNumberAndDraw() =
        runTest {
            awaitSkiaRuntime()
            for (template in functions) {
                val control = VektorParser.parse(styled(template, "abc"))
                assertTrue(control.issues.isNotEmpty(), template)
                for (value in invalid) {
                    val parsed = VektorParser.parse(styled(template, value))
                    assertEquals(filterOf(control), filterOf(parsed), "$value in $template")
                    assertEquals(messages(control, value), messages(parsed, value), "$value in $template")
                    VektorRasterizer.rasterize(parsed.doc, PixelSize(SIZE.width, SIZE.height))
                }
            }
        }

    private fun primitive(xml: String): String = """<filter id="f">$xml</filter>"""

    private fun transfer(attributes: String): String = "<feComponentTransfer><feFuncR $attributes/></feComponentTransfer>"

    private fun convolve(attributes: String): String = """<feConvolveMatrix kernelMatrix="0 0 0 0 1 0 0 0 0" $attributes/>"""

    private fun light(source: String): String = "<feDiffuseLighting>$source</feDiffuseLighting>"

    private fun document(
        template: String,
        value: String,
    ): String =
        """<svg viewBox="0 0 40 40">${template.replace("VALUE", value)}<rect width="20" height="20" fill="red" filter="url(#f)"/></svg>"""

    private fun styled(
        template: String,
        value: String,
    ): String =
        """<svg viewBox="0 0 40 40"><rect width="20" height="20" fill="red" style="filter:${template.replace("VALUE", value)}"/></svg>"""

    private fun numbers(result: ParseResult): List<Any?> {
        val filter = assertIs<SvgFilter>(result.doc.root.children[0])
        val primitives: List<FilterPrimitive> = filter.primitives
        return primitives + listOf(filter.x, filter.y, filter.width, filter.height)
    }

    private fun filterOf(result: ParseResult): Any? = assertIs<SvgRect>(result.doc.root.children[0]).style.filter

    private fun messages(
        result: ParseResult,
        value: String,
    ): List<String> = result.issues.map { it.message.replace("abc", value) }

    private companion object {
        val SIZE = IntSize(40, 40)
    }
}
