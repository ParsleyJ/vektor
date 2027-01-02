package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.ColorMatrixType
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.TransferFunction
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.write.writeSvg
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** One of each filter primitive, with every attribute away from its default. */
private const val PRIMITIVES: String =
    """<feFlood x="10%" y="1" width="2mm" height="50%" flood-color="red" flood-opacity="0.5" result="a"/>""" +
        """<feGaussianBlur in="a" stdDeviation="3" color-interpolation-filters="sRGB" result="b"/>""" +
        """<feDropShadow in="b" dx="1" dy="-1" stdDeviation="4" flood-color="#010203" flood-opacity="0.25"/>""" +
        """<feColorMatrix values="1 0 0 0 0 0 1 0 0 0 0 0 1 0 0 0 0 0 0.5 0.1"/>""" +
        """<feColorMatrix type="saturate" values="0.5"/><feColorMatrix type="hueRotate" values="40"/>""" +
        """<feColorMatrix type="luminanceToAlpha"/>""" +
        """<feComponentTransfer><feFuncR type="table" tableValues="0 1 0.5"/><feFuncG type="discrete" tableValues="1 0"/>""" +
        """<feFuncB type="linear" slope="2" intercept="-0.5"/><feFuncA type="gamma" amplitude="2" exponent="3" offset="0.1"/>""" +
        """</feComponentTransfer><feOffset dx="2" dy="3"/><feMorphology operator="dilate" radius="1 2"/>""" +
        """<feConvolveMatrix order="2 1" kernelMatrix="1 -1" divisor="3" bias="0.5" targetX="0" targetY="0" edgeMode="wrap" """ +
        """preserveAlpha="true"/><feBlend mode="color-dodge" in="a" in2="b"/>""" +
        """<feComposite operator="arithmetic" k1="1" k2="2" k3="3" k4="4" in2="SourceAlpha"/>""" +
        """<feMerge color-interpolation-filters="linearRGB">""" +
        """<feMergeNode in="a"/><feMergeNode/><feMergeNode in="SourceGraphic"/></feMerge>""" +
        """<feDisplacementMap in2="a" scale="5" xChannelSelector="R" yChannelSelector="B"/><feTile in="a"/>""" +
        """<feDiffuseLighting surfaceScale="2" diffuseConstant="3" lighting-color="lime">""" +
        """<feDistantLight azimuth="30" elevation="40"/></feDiffuseLighting>""" +
        """<feSpecularLighting surfaceScale="2" specularConstant="3" specularExponent="4" lighting-color="#abcdef">""" +
        """<feSpotLight x="1" y="2" z="3" pointsAtX="4" pointsAtY="5" pointsAtZ="6" specularExponent="7" limitingConeAngle="8"/>""" +
        """</feSpecularLighting><feDiffuseLighting><fePointLight x="1" y="2" z="3"/></feDiffuseLighting><feDiffuseLighting/>""" +
        """<feTurbulence type="fractalNoise" baseFrequency="0.1 0.2" numOctaves="3" seed="4" stitchTiles="stitch"/>""" +
        """<feImage xlink:href="#shape" preserveAspectRatio="xMinYMax slice"/>"""

private val FUNCTIONS: List<String> =
    listOf(
        "blur(3px)",
        "grayscale(0.3)",
        "grayscale(0)",
        "sepia(1)",
        "sepia(0.35)",
        "saturate(1.5)",
        "hue-rotate(-40deg)",
        "brightness(1.5)",
        "contrast(0.3)",
        "invert(0.7)",
        "opacity(0.45)",
        "drop-shadow(1px -2px 3px #01020380)",
        "drop-shadow(1px -2px 3px rgba(1, 2, 3, 0.5))",
        "drop-shadow(1px -2px 3px currentColor)",
        "blur(0.25px) sepia(0.123456) drop-shadow(0px 0px 0px #000000)",
    )

private fun String.filterValue(): String =
    substringAfter(delimiter = " filter=\"", missingDelimiterValue = "").substringBefore(delimiter = '"')

class SvgWriterFilterTest {
    @Test
    fun `a filter keeps its attributes and every primitive`() =
        runTest {
            val attributes =
                listOf(
                    "",
                    """x="1" y="-5%" width="20" height="110%" filterUnits="userSpaceOnUse" """ +
                        """primitiveUnits="objectBoundingBox" color-interpolation-filters="sRGB"""",
                )
            for (own in attributes) {
                val result =
                    roundTrip(
                        xml =
                            """<svg xmlns:xlink="http://www.w3.org/1999/xlink"><defs><filter id="f" $own>$PRIMITIVES</filter></defs>""" +
                                """<rect id="shape" width="9" height="9" filter="url(#f)"/></svg>""",
                    )

                assertEquals(
                    expected = result.original.structure(),
                    actual = result.reparsed.structure(),
                    message = result.written,
                )
            }
        }

    @Test
    fun `filter functions keep their form`() =
        runTest {
            val written =
                FUNCTIONS.map {
                    roundTrip(xml = """<svg><rect width="9" height="9" filter="$it"/></svg>""").written.filterValue()
                }

            assertEquals(expected = FUNCTIONS, actual = written)
        }

    /** An element with such a primitive isn't drawn; without the attribute that is wrong, it would be. */
    @Test
    fun `a convolution in error stays in error`() =
        runTest {
            val wrong =
                listOf(
                    """kernelMatrix="1 2"""",
                    """kernelMatrix="1" divisor="0"""",
                    """kernelMatrix="1" targetX="1"""",
                    "",
                )

            val healed =
                wrong.filterNot {
                    val filter = """<filter id="f"><feConvolveMatrix order="1" $it/></filter>"""
                    val xml = """<svg>$filter<rect width="9" height="9" filter="url(#f)"/></svg>"""
                    "inError=true" in roundTrip(xml = xml).reparsed.structure()
                }

            assertEquals(expected = emptyList(), actual = healed)
        }

    @Test
    fun `the alpha of a flood colour goes to its opacity`() =
        runTest {
            val written =
                roundTrip(
                    xml =
                        """<svg><filter id="f"><feFlood flood-color="rgba(255,0,0,0.5)" flood-opacity="0.5"/>""" +
                            """<feFlood flood-color="currentColor" flood-opacity="0.5"/>""" +
                            """<feDiffuseLighting lighting-color="currentColor"><feDistantLight/></feDiffuseLighting></filter>""" +
                            """<rect width="9" height="9" filter="url(#f)"/></svg>""",
                ).written

            assertTrue(actual = """flood-color="#ff0000" flood-opacity="0.25"""" in written, message = written)
            assertTrue(actual = """flood-color="currentColor" flood-opacity="0.5"""" in written, message = written)
            assertTrue(actual = """lighting-color="currentColor"""" in written, message = written)
        }

    @Test
    fun `what only code can set is reported when no file can hold it`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        xml = """<svg><filter id="f"><feOffset dx="1"/></filter><rect id="r" width="9" height="9"/></svg>""",
                    ).doc
            val picture =
                FilterPrimitive.Image(
                    href = "",
                    preserveAspectRatio = PreserveAspectRatio.DEFAULT,
                    image = ImageRef.Resolved(key = object : ImageRef.CustomKey {}, width = 1, height = 1),
                )
            val lists =
                listOf(
                    FilterPrimitive.Offset(dx = 1f, dy = 1f),
                    FilterPrimitive.ColorMatrix(type = ColorMatrixType.LuminanceToAlpha),
                    FilterPrimitive.ColorMatrix(
                        type = ColorMatrixType.Matrix(values = List(size = 20) { 0.5f }.toPersistentList()),
                    ),
                    FilterPrimitive.ColorMatrix(type = ColorMatrixType.Saturate(s = -1f)),
                    TransferFunction.Gamma(amplitude = 1f, exponent = 2f, offset = 0f).let {
                        FilterPrimitive.ComponentTransfer(r = it, g = it, b = it, a = it)
                    },
                    TransferFunction.Linear(slope = 2f, intercept = 0.1f).let {
                        FilterPrimitive.ComponentTransfer(r = it, g = it, b = it, a = TransferFunction.Identity)
                    },
                    FilterPrimitive.GaussianBlur(stdDeviation = -1f),
                    FilterPrimitive.DropShadow(
                        dx = 1f,
                        dy = 1f,
                        stdDeviation = 1f,
                        floodColor = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f),
                        floodOpacity = 1f,
                        input = "a",
                    ),
                )

            val silent =
                lists.filter {
                    val written =
                        writeSvg(
                            doc =
                                doc.set(
                                    svgId = "r",
                                    attr = Attributes.Style,
                                    value = Style(filter = FilterValue.Inline(primitives = persistentListOf(it))),
                                ),
                        )
                    written.issues.none { issue -> "'filter'" in issue.message } || """filter=""" in written.svg
                }
            val image =
                writeSvg(doc = doc.set(svgId = "f", attr = SvgFilter.Primitives, value = persistentListOf(picture)))

            assertEquals(expected = emptyList(), actual = silent)
            assertTrue(
                actual =
                    image.issues.any {
                        "<filter id=\"f\">" in it.message && "feImage" in it.message
                    },
                message = image.issues.toString(),
            )
        }
}
