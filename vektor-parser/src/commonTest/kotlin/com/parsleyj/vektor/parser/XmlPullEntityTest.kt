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
        val p = pullOf(text = doc)
        assertEquals(expected = XmlEvent.START, actual = p.next())
        assertEquals(expected = "svg", actual = p.name)
        assertEquals(expected = "http://www.w3.org/2000/svg", actual = p.attribute(name = "xmlns"))
        p.next()
        assertEquals(expected = "fill:#FFFFFF;", actual = p.attribute(name = "style"))
        p.next()
        assertEquals(expected = "fill:#FFFFFF;stroke:red", actual = p.attribute(name = "style"))
        assertEquals(expected = XmlEvent.TEXT, actual = p.next())
        assertEquals(expected = "fill:#FFFFFF;&unknown;", actual = p.text)
    }

    @Test
    fun `external parameter and self-referencing entities stay literal`() {
        val p =
            pullOf(
                text =
                    """<!DOCTYPE svg [<!ENTITY ext SYSTEM "x.ent"><!ENTITY % pe "a"><!ENTITY self "x&self;">""" +
                        """<!ENTITY q "]>">]><svg a="&ext;" b="&pe;" c="&self;" d="&q;"/>""",
            )
        assertEquals(expected = XmlEvent.START, actual = p.next())
        assertEquals(expected = "&ext;", actual = p.attribute(name = "a"))
        assertEquals(expected = "&pe;", actual = p.attribute(name = "b"))
        assertEquals(expected = "x&self;", actual = p.attribute(name = "c"))
        assertEquals(expected = "]>", actual = p.attribute(name = "d"))
    }

    @Test
    fun `bracket in a quoted header literal or an unterminated subset skips as before`() {
        val quoted = pullOf(text = """<!DOCTYPE svg SYSTEM "a[b"><svg/>""")
        assertEquals(expected = XmlEvent.START, actual = quoted.next())
        assertEquals(expected = "svg", actual = quoted.name)
        val open = pullOf(text = """<!DOCTYPE svg [<!ENTITY a "x"><svg c="&a;"/>""")
        assertEquals(expected = XmlEvent.START, actual = open.next())
        assertEquals(expected = "svg", actual = open.name)
        assertEquals(expected = "&a;", actual = open.attribute(name = "c"))
    }

    @Test
    fun `repeated references to a large entity are bounded`() {
        val big = "x".repeat(n = 65_536)
        val p = pullOf(text = """<!DOCTYPE svg [<!ENTITY a "$big">]><svg s="${"&a;".repeat(n = 100_000)}"/>""")
        p.next()
        assertTrue(actual = p.attribute(name = "s").let(block = ::assertNotNull).length < 5_000_000)
    }

    @Test
    fun `many unterminated doctypes and bare ampersands parse in linear time`() {
        val p =
            pullOf(
                text =
                    "<!DOCTYPE x [ >".repeat(n = 100_000) + "<!DOCTYPE x [<!--".repeat(n = 50_000) +
                        "--><svg a=\"${"&".repeat(n = 200_000)}\"/>",
            )
        while (p.next() != XmlEvent.START) {
            Unit
        }
        assertEquals(expected = "svg", actual = p.name)
        assertEquals(expected = 200_000, actual = p.attribute(name = "a").let(block = ::assertNotNull).length)
    }

    @Test
    fun `nested declarations are bounded`() {
        val decls =
            (1..12).joinToString(separator = "") { n -> """<!ENTITY e$n "${"&e${n - 1};".repeat(n = 10)}">""" }
        val p = pullOf(text = """<!DOCTYPE svg [<!ENTITY e0 "lol">$decls]><svg s="&e12;"/>""")
        p.next()
        assertTrue(actual = p.attribute(name = "s").let(block = ::assertNotNull).length < 5_000_000)
    }

    @Test
    fun `many ampersands before one semicolon decode in linear time`() {
        val value = "&".repeat(n = 200_000) + ";"
        val p = pullOf(text = "<svg a=\"$value\"/>")
        assertEquals(expected = XmlEvent.START, actual = p.next())
        assertEquals(expected = value, actual = p.attribute(name = "a"))
    }

    @Test
    fun `reference names around the length bound and nested ampersands`() {
        val longName = "a".repeat(n = 300)
        val p =
            pullOf(
                text =
                    """<!DOCTYPE svg [<!ENTITY $longName "x">]>""" +
                        """<svg a="&a&amp;" b="&$longName;" c="&#x41;&#65;" d="&#${"0".repeat(n = 250)}65;"/>""",
            )
        assertEquals(expected = XmlEvent.START, actual = p.next())
        assertEquals(expected = "&a&", actual = p.attribute(name = "a"))
        assertEquals(expected = "&$longName;", actual = p.attribute(name = "b"))
        assertEquals(expected = "AA", actual = p.attribute(name = "c"))
        assertEquals(expected = "A", actual = p.attribute(name = "d"))
    }

    @Test
    fun `a line break or tab in an attribute value is a space and a character reference is not`() {
        val src = "<svg a=\"1\n2\r\n3\r4\t5\" b='\r\n\r\n' c='&#10;&#xD;&#9;&#13;&#10;'>\r\n<g/></svg>"
        val p = pullOf(text = src)
        assertEquals(expected = XmlEvent.START, actual = p.next())
        assertEquals(expected = "1 2 3 4 5", actual = p.attribute(name = "a"))
        assertEquals(expected = "  ", actual = p.attribute(name = "b"))
        assertEquals(expected = "\n\r\t\r\n", actual = p.attribute(name = "c"))
        assertEquals(expected = XmlEvent.TEXT, actual = p.next())
        assertEquals(expected = "\r\n", actual = p.text)
        p.next()
        assertEquals(expected = src.indexOf(string = "<g/>"), actual = p.eventOffset)
    }

    @Test
    fun `a line break from a declared entity is a space in an attribute only`() {
        // The entities d, a and da are those of the example in XML 1.0, section 3.3.3.
        val p =
            pullOf(
                text =
                    """<!DOCTYPE svg [<!ENTITY d "&#xD;"><!ENTITY a "&#xA;"><!ENTITY da "&#xD;&#xA;">""" +
                        "<!ENTITY lines \"1\r\n2\n3\t4\">]>" +
                        """<svg a="&d;&d;A&a;&#x20;&a;B&da;" b="&lines;">&lines;</svg>""",
            )
        assertEquals(expected = XmlEvent.START, actual = p.next())
        assertEquals(expected = "  A   B  ", actual = p.attribute(name = "a"))
        assertEquals(expected = "1 2 3 4", actual = p.attribute(name = "b"))
        assertEquals(expected = XmlEvent.TEXT, actual = p.next())
        assertEquals(expected = "1\n2\n3\t4", actual = p.text)
    }

    @Test
    fun `an attribute value without line breaks is not copied`() {
        val path = "M1,2 ".repeat(n = 1_000)
        assertSame(expected = path, actual = spacesForBreaks(text = path))
        assertEquals(
            expected = "\u0001 M ",
            actual = spacesForBreaks(text = "\u0001\nM\t"),
            message = "other control characters stay",
        )
    }
}

/** These documents may stay open: only their text and attributes are read. */
private fun pullOf(text: String): XmlPull = XmlPull(src = text) { }
