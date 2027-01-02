package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** The end of a value closes the brackets and the quote that are still open, and `url(` may be in upper case. */
class CssValueEndTest {
    @Test
    fun `the end of a value closes what is open`() = assertReadAlike(values = openValues)

    @Test
    fun `the name of url is read in any case`() = assertReadAlike(values = upperCaseUrls)

    /** A `transform` attribute has a grammar of its own, a declaration that of CSS. */
    @Test
    fun `only a declared transform is closed by its end`() =
        runTest {
            assertEquals(
                expected = read(attributes = """style="transform:translate(3px)""""),
                actual = read(attributes = """style="transform:translate(3px""""),
            )
            val result =
                VektorParser.parse(
                    xml = """<svg><rect id="a" width="1" height="1" transform="translate(3"/></svg>""",
                )
            assertEquals(expected = 1, actual = result.issues.size)
        }

    @Test
    fun `the color of a gradient stop and of a filter primitive is closed by its end`() =
        runTest {
            for (tag in listOf("stop-color", "flood-color", "lighting-color")) {
                assertEquals(
                    expected = definitions(attributes = "$tag=\"rgb(0,128,0)\""),
                    actual = definitions(attributes = "$tag=\"rgb(0,128,0\""),
                    message = tag,
                )
                assertEquals(
                    expected = definitions(attributes = "style=\"$tag:rgb(0,128,0)\""),
                    actual = definitions(attributes = "style=\"$tag:rgb(0,128,0\""),
                    message = "$tag in style",
                )
            }
        }

    @Test
    fun `what closes nothing stays unreadable`() =
        runTest {
            val values = listOf("rgb(0,128,0))", "rgb(0,128,0) )", "url (#p)", "rgb(0,128")
            val none = read(attributes = "")
            for (value in values) {
                val read = read(attributes = "fill='$value'")
                assertEquals(expected = none.first, actual = read.first, message = value)
                assertEquals(expected = 1, actual = read.second.size, message = value)
            }
        }

    private fun assertReadAlike(values: List<Written>) =
        runTest {
            val unread = mutableListOf<String>()
            for (value in values) {
                for (attributes in listOf(value.property + "=\"%\"", "style=\"${value.property}:%\"")) {
                    if (read(attributes = attributes.replace(oldValue = "%", newValue = value.written)) !=
                        read(attributes = attributes.replace(oldValue = "%", newValue = value.meant))
                    ) {
                        unread += attributes.replace(oldValue = "%", newValue = value.written)
                    }
                }
            }
            assertEquals(expected = emptyList(), actual = unread)
        }

    /** The style and transform of an element with these [attributes], and the warnings. */
    private suspend fun read(attributes: String): Pair<String, List<String>> {
        val result = VektorParser.parse(xml = """<svg><rect id="a" width="1" height="1" $attributes/></svg>""")
        val rect = assertIs<SvgRect>(value = result.doc.getElementById(svgId = "a"))
        return "${rect.style} ${rect.transform}" to result.issues.map { it.message }
    }

    private suspend fun definitions(attributes: String): String {
        val result =
            VektorParser.parse(
                xml = """<svg><linearGradient id="g"><stop $attributes/></linearGradient>
                <filter id="f"><feFlood $attributes/><feDiffuseLighting $attributes><feDistantLight/></feDiffuseLighting></filter></svg>""",
            )
        return NODE_ID.replace(input = "${result.doc.root} ${result.issues}", replacement = "")
    }
}

private class Written(
    val property: String,
    val written: String,
    val meant: String,
)

private val NODE_ID = Regex(pattern = """NodeId\(raw=\d+\)""")

private val openValues =
    listOf(
        Written(property = "fill", written = "rgb(0,128,0", meant = "rgb(0,128,0)"),
        Written(property = "fill", written = "url(#p", meant = "url(#p)"),
        Written(property = "fill", written = "url('#p", meant = "url(#p)"),
        Written(property = "fill", written = "url('#p'", meant = "url(#p)"),
        Written(property = "fill", written = "url(#p) rgb(1,2,3", meant = "url(#p) rgb(1,2,3)"),
        Written(property = "stroke", written = "hsl(1 2% 3%", meant = "hsl(1 2% 3%)"),
        Written(property = "filter", written = "blur(4px", meant = "blur(4px)"),
        Written(property = "filter", written = "opacity(.5) blur(4px", meant = "opacity(.5) blur(4px)"),
        Written(
            property = "filter",
            written = "drop-shadow(1px 2px rgb(1,2,3",
            meant = "drop-shadow(1px 2px rgb(1,2,3))",
        ),
        Written(property = "filter", written = "url(#f", meant = "url(#f)"),
        Written(property = "clip-path", written = "circle(40%", meant = "circle(40%)"),
        Written(property = "clip-path", written = "url(#c", meant = "url(#c)"),
        Written(property = "clip", written = "rect(1px,2px,3px,4px", meant = "rect(1px,2px,3px,4px)"),
        Written(property = "mask", written = "url(#m", meant = "url(#m)"),
        Written(property = "marker-end", written = "url(#k", meant = "url(#k)"),
    )

private val upperCaseUrls =
    listOf("fill", "stroke", "filter", "clip-path", "mask", "marker-start", "marker-end").map {
        Written(property = it, written = "URL(#p)", meant = "url(#p)")
    } +
        Written(property = "fill", written = "Url( '#p' ) red", meant = "url(#p) red")
