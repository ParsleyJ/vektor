package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

private val resetKeywords = listOf("initial", "unset", "inherit", "revert")

class CssGeometryResetTest {
    @Test
    fun initialOverridesRectWidthAttribute() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        xml = """<svg><rect id="r" width="20" height="20" style="width:initial"/></svg>""",
                    ).doc
            assertEquals(expected = 0f, actual = assertIs<SvgRect>(value = doc.getElementById(svgId = "r")).width)
        }

    @Test
    fun rectangleGeometryResetsOverrideAttributes() =
        runTest {
            for (property in listOf("width", "height", "x", "y", "rx", "ry")) {
                for (keyword in resetKeywords) {
                    val svg =
                        """<svg><rect id="r" x="20" y="20" width="20" height="20" rx="20" ry="20" """ +
                            """style="$property:$keyword"/></svg>"""
                    val rect = assertIs<SvgRect>(value = VektorParser.parse(xml = svg).doc.getElementById(svgId = "r"))
                    val actual =
                        when (property) {
                            "width" -> rect.width
                            "height" -> rect.height
                            "x" -> rect.x
                            "y" -> rect.y
                            "rx" -> rect.rx
                            "ry" -> rect.ry
                            else -> error(message = "unexpected property")
                        }
                    val expected =
                        if (property == "rx" || property == "ry") {
                            null
                        } else {
                            0f
                        }
                    assertEquals(expected = expected, actual = actual, message = "$property:$keyword")
                }
            }
        }

    @Test
    fun circleGeometryResetsOverrideAttributes() =
        runTest {
            for (property in listOf("cx", "cy", "r")) {
                for (keyword in resetKeywords) {
                    val svg = """<svg><circle id="c" cx="20" cy="20" r="20" style="$property:$keyword"/></svg>"""
                    val circle =
                        assertIs<SvgCircle>(value = VektorParser.parse(xml = svg).doc.getElementById(svgId = "c"))
                    val actual =
                        when (property) {
                            "cx" -> circle.cx
                            "cy" -> circle.cy
                            "r" -> circle.r
                            else -> error(message = "unexpected property")
                        }
                    assertEquals(expected = 0f, actual = actual, message = "$property:$keyword")
                }
            }
        }

    @Test
    fun imageSizeResetsOverrideAttributes() =
        runTest {
            for (property in listOf("width", "height")) {
                for (keyword in resetKeywords) {
                    val svg =
                        """<svg><image id="i" href="data:image/png;base64,AAAA" width="20" height="20" """ +
                            """style="$property:$keyword"/></svg>"""
                    val image =
                        assertIs<SvgImage>(value = VektorParser.parse(xml = svg).doc.getElementById(svgId = "i"))
                    val actual =
                        if (property == "width") {
                            image.width
                        } else {
                            image.height
                        }
                    assertEquals(expected = null, actual = actual, message = "$property:$keyword")
                }
            }
        }

    @Test
    fun usePositionResetsOverrideAttributes() =
        runTest {
            for (property in listOf("x", "y")) {
                for (keyword in resetKeywords) {
                    val svg = """<svg><use id="u" href="#s" x="20" y="20" style="$property:$keyword"/></svg>"""
                    val use = assertIs<SvgUse>(value = VektorParser.parse(xml = svg).doc.getElementById(svgId = "u"))
                    val actual =
                        if (property == "x") {
                            use.x
                        } else {
                            use.y
                        }
                    assertEquals(expected = 0f, actual = actual, message = "$property:$keyword")
                }
            }
        }

    @Test
    fun transformResetsOverrideAttribute() =
        runTest {
            for (keyword in resetKeywords) {
                val svg = """<svg><rect id="r" width="20" height="20" transform="translate(20 30)" style="transform:$keyword"/></svg>"""
                val rect = assertIs<SvgRect>(value = VektorParser.parse(xml = svg).doc.getElementById(svgId = "r"))
                assertEquals(expected = Affine.identity(), actual = rect.transform, message = keyword)
            }
        }

    @Test
    fun inlineResetOverridesStylesheetGeometry() =
        runTest {
            for (keyword in resetKeywords) {
                val svg = """<svg><style>rect { x:40px }</style><rect id="r" x="20" width="20" height="20" style="x:$keyword"/></svg>"""
                val rect = assertIs<SvgRect>(value = VektorParser.parse(xml = svg).doc.getElementById(svgId = "r"))
                assertEquals(expected = 0f, actual = rect.x, message = keyword)
            }
        }
}
