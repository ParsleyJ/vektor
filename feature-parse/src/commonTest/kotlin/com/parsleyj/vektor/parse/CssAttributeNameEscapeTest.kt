package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class CssAttributeNameEscapeTest {
    @Test
    fun `the name of an attribute in a selector can hold escapes`() =
        runTest {
            for (selector in listOf(
                "[data-x='q']",
                """[data\-x='q']""",
                """[d\61ta-x='q']""",
                """[d\61 ta-x]""",
                """[data\-\78 ]""",
            )) {
                val svg = """<svg><style>$selector { opacity: .5 }</style><rect data-x="q" width="1" height="1"/></svg>"""
                val rect =
                    VektorParser
                        .parse(xml = svg)
                        .doc.root.children
                        .filterIsInstance<SvgRect>()
                        .single()
                assertEquals(expected = .5f, actual = rect.style.opacity, message = selector)
            }
        }
}
