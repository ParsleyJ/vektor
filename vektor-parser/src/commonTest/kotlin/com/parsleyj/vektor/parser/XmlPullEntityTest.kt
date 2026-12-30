package com.parsleyj.vektor.parser

import com.parsleyj.vektor.parser.internal.inbound.svg.xml.XmlEvent
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.XmlPull
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.spacesForBreaks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Internal-subset general entities expand in attribute values and text
 * (Illustrator exports write `style="&st0;"`).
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
        val p = pullOf(doc)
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

    @Test
    fun `external parameter and self-referencing entities stay literal`() {
        val p =
            pullOf(
                """<!DOCTYPE svg [<!ENTITY ext SYSTEM "x.ent"><!ENTITY % pe "a"><!ENTITY self "x&self;">""" +
                    """<!ENTITY q "]>">]><svg a="&ext;" b="&pe;" c="&self;" d="&q;"/>""",
            )
        assertEquals(XmlEvent.START, p.next())
        assertEquals("&ext;", p.attribute("a"))
        assertEquals("&pe;", p.attribute("b"))
        assertEquals("x&self;", p.attribute("c"))
        assertEquals("]>", p.attribute("d"))
    }

    @Test
    fun `bracket in a quoted header literal or an unterminated subset skips as before`() {
        val quoted = pullOf("""<!DOCTYPE svg SYSTEM "a[b"><svg/>""")
        assertEquals(XmlEvent.START, quoted.next())
        assertEquals("svg", quoted.name)
        val open = pullOf("""<!DOCTYPE svg [<!ENTITY a "x"><svg c="&a;"/>""")
        assertEquals(XmlEvent.START, open.next())
        assertEquals("svg", open.name)
        assertEquals("&a;", open.attribute("c"))
    }

    @Test
    fun `repeated references to a large entity are bounded`() {
        val big = "x".repeat(65_536)
        val p = pullOf("""<!DOCTYPE svg [<!ENTITY a "$big">]><svg s="${"&a;".repeat(100_000)}"/>""")
        p.next()
        assertTrue(p.attribute("s").let(::assertNotNull).length < 5_000_000)
    }

    @Test
    fun `many unterminated doctypes and bare ampersands parse in linear time`() {
        val p = pullOf("<!DOCTYPE x [ >".repeat(100_000) + "<!DOCTYPE x [<!--".repeat(50_000) + "--><svg a=\"${"&".repeat(200_000)}\"/>")
        while (p.next() != XmlEvent.START) {
            Unit
        }
        assertEquals("svg", p.name)
        assertEquals(200_000, p.attribute("a").let(::assertNotNull).length)
    }

    @Test
    fun `nested declarations are bounded`() {
        val decls =
            (1..12).joinToString("") { n -> """<!ENTITY e$n "${"&e${n - 1};".repeat(10)}">""" }
        val p = pullOf("""<!DOCTYPE svg [<!ENTITY e0 "lol">$decls]><svg s="&e12;"/>""")
        p.next()
        assertTrue(p.attribute("s").let(::assertNotNull).length < 5_000_000)
    }

    @Test
    fun `many ampersands before one semicolon decode in linear time`() {
        val value = "&".repeat(200_000) + ";"
        val p = pullOf("<svg a=\"$value\"/>")
        assertEquals(XmlEvent.START, p.next())
        assertEquals(value, p.attribute("a"))
    }

    @Test
    fun `reference names around the length bound and nested ampersands`() {
        val longName = "a".repeat(300)
        val p =
            pullOf(
                """<!DOCTYPE svg [<!ENTITY $longName "x">]>""" +
                    """<svg a="&a&amp;" b="&$longName;" c="&#x41;&#65;" d="&#${"0".repeat(250)}65;"/>""",
            )
        assertEquals(XmlEvent.START, p.next())
        assertEquals("&a&", p.attribute("a"))
        assertEquals("&$longName;", p.attribute("b"))
        assertEquals("AA", p.attribute("c"))
        assertEquals("A", p.attribute("d"))
    }

    @Test
    fun `a line break or tab in an attribute value is a space and a character reference is not`() {
        val src = "<svg a=\"1\n2\r\n3\r4\t5\" b='\r\n\r\n' c='&#10;&#xD;&#9;&#13;&#10;'>\r\n<g/></svg>"
        val p = pullOf(src)
        assertEquals(XmlEvent.START, p.next())
        assertEquals("1 2 3 4 5", p.attribute("a"))
        assertEquals("  ", p.attribute("b"))
        assertEquals("\n\r\t\r\n", p.attribute("c"))
        assertEquals(XmlEvent.TEXT, p.next())
        assertEquals("\r\n", p.text)
        p.next()
        assertEquals(src.indexOf("<g/>"), p.eventOffset)
    }

    @Test
    fun `a line break from a declared entity is a space in an attribute only`() {
        // The entities d, a and da are those of the example in XML 1.0, section 3.3.3.
        val p =
            pullOf(
                """<!DOCTYPE svg [<!ENTITY d "&#xD;"><!ENTITY a "&#xA;"><!ENTITY da "&#xD;&#xA;">""" +
                    "<!ENTITY lines \"1\r\n2\n3\t4\">]>" +
                    """<svg a="&d;&d;A&a;&#x20;&a;B&da;" b="&lines;">&lines;</svg>""",
            )
        assertEquals(XmlEvent.START, p.next())
        assertEquals("  A   B  ", p.attribute("a"))
        assertEquals("1 2 3 4", p.attribute("b"))
        assertEquals(XmlEvent.TEXT, p.next())
        assertEquals("1\n2\n3\t4", p.text)
    }

    @Test
    fun `an attribute value without line breaks is not copied`() {
        val path = "M1,2 ".repeat(1_000)
        assertSame(path, spacesForBreaks(path))
        assertEquals("\u0001 M ", spacesForBreaks("\u0001\nM\t"), "other control characters stay")
    }
}

/** These documents may stay open: only their text and attributes are read. */
private fun pullOf(text: String): XmlPull = XmlPull(text) { }
