package com.parsleyj.vektor.parser

import com.parsleyj.vektor.parser.internal.XmlEvent
import com.parsleyj.vektor.parser.internal.XmlPull
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Internal-subset general entities expand in attribute values and text
 * (issue #358: Illustrator exports write `style="&st0;"`).
 */
class XmlPullEntityTest {
    private val doc =
        """
        <!DOCTYPE svg PUBLIC "-//W3C//DTD SVG 1.1//EN" "http://www.w3.org/Graphics/SVG/1.1/DTD/svg11.dtd" [
            <!ENTITY ns_svg "http://www.w3.org/2000/svg">
            <!ENTITY st1 "fill:#FFFFFF;">
            <!ENTITY both "&st1;stroke:red">
        ]><svg xmlns="&ns_svg;"><rect style="&st1;"/><g style="&both;"/>&st1;&unknown;</svg>
        """.trimIndent()

    @Test
    fun `declared entities expand in attributes and text`() {
        val p = XmlPull(doc)
        assertEquals(XmlEvent.START, p.next())
        assertEquals("svg", p.name)
        assertEquals("http://www.w3.org/2000/svg", p.attribute("xmlns"))
        p.next()
        assertEquals("fill:#FFFFFF;", p.attribute("style"))
        p.next()
        assertEquals("fill:#FFFFFF;stroke:red", p.attribute("style"))
        assertEquals(XmlEvent.TEXT, p.next())
        assertEquals("fill:#FFFFFF;&unknown;", p.text)
    }
}
