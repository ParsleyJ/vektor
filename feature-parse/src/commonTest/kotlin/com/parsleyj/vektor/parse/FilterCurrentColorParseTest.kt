package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.testsupport.node
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Which colour a `currentColor` in a filter primitive is after parsing: the `color` of the primitive, else that of
 * its filter. The rest is left for the cascade. Each case holds for the four primitives that have a colour.
 */
class FilterCurrentColorParseTest {
    @Test
    fun `a primitive takes its own color or else the one of its filter`() =
        assertSameForAll(
            expected = """<filter><TAG PROPERTY="red"/></filter>""",
            """<filter color="blue"><TAG color="red" PROPERTY="currentColor"/></filter>""",
            """<filter color="blue"><TAG style="color:red;PROPERTY:currentColor"/></filter>""",
            """<style>TAG{color:red;PROPERTY:currentColor}</style><filter color="blue"><TAG/></filter>""",
            """<filter color="blue"><TAG PROPERTY="currentColor"/></filter><style>TAG{color:red}</style>""",
            """<filter color="red"><TAG PROPERTY="currentColor"/></filter>""",
            """<filter style="color:red"><TAG PROPERTY="currentColor"/></filter>""",
            """<filter color="blue"><TAG PROPERTY="currentColor"/></filter><style>filter{color:red}</style>""",
            """<filter color="red"><TAG color="currentColor" PROPERTY="currentColor"/></filter>""",
            """<filter color="red"><TAG color="inherit" PROPERTY="currentColor"/></filter>""",
        )

    @Test
    fun `without a color on the two it stays the current colour`() =
        assertSameForAll(
            expected = """<filter><TAG PROPERTY="currentColor"/></filter>""",
            """<g color="red"><filter><TAG PROPERTY="currentColor"/></filter></g>""",
            """<g color="red"><filter color="currentColor"><TAG PROPERTY="currentColor"/></filter></g>""",
            """<g color="red"><filter color="inherit"><TAG color="currentColor" PROPERTY="currentColor"/></filter></g>""",
        )

    @Test
    fun `an inherited colour is not supported and gives the initial one`() =
        assertSameForAll(
            expected = "<filter><TAG/></filter>",
            """<filter color="red" PROPERTY="red"><TAG color="red" PROPERTY="inherit"/></filter>""",
        )
}

private val COLOR_PROPERTIES: Map<String, String> =
    mapOf(
        "feFlood" to "flood-color",
        "feDropShadow" to "flood-color",
        "feDiffuseLighting" to "lighting-color",
        "feSpecularLighting" to "lighting-color",
    )

/** Assert that each of [bodies] parses to the primitives of [expected], for every primitive with a colour. */
private fun assertSameForAll(
    expected: String,
    vararg bodies: String,
) = runTest {
    for (entry in COLOR_PROPERTIES) {
        for (body in bodies) {
            assertEquals(
                expected = primitives(body = expected, property = entry),
                actual = primitives(body = body, property = entry),
                message = "${entry.key}: $body",
            )
        }
    }
}

/** The primitives of the filter in [body], with the names in [property] for `TAG` and `PROPERTY`. */
private suspend fun primitives(
    body: String,
    property: Map.Entry<String, String>,
): List<FilterPrimitive> {
    val named =
        body
            .replace(
                oldValue = "<filter",
                newValue = """<filter id="f"""",
            ).replace(oldValue = "TAG", newValue = property.key)
            .replace(oldValue = "PROPERTY", newValue = property.value)
    return assertIs<SvgFilter>(value = VektorParser.parse(xml = "<svg>$named</svg>").doc.node(svgId = "f")).primitives
}
