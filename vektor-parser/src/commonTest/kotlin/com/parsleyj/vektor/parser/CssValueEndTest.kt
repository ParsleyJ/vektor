package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.model.SvgRect
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** The end of a value closes the brackets and the quote that are still open, and `url(` may be in upper case. */
class CssValueEndTest {
    @Test
    fun `the end of a value closes what is open`() = assertReadAlike(openValues)

    @Test
    fun `the name of url is read in any case`() = assertReadAlike(upperCaseUrls)

    /** A `transform` attribute has a grammar of its own, a declaration that of CSS. */
    @Test
    fun `only a declared transform is closed by its end`() =
        runTest {
            assertEquals(read("""style="transform:translate(3px)""""), read("""style="transform:translate(3px""""))
            val result = VektorParser.parse("""<svg><rect id="a" width="1" height="1" transform="translate(3"/></svg>""")
            assertEquals(1, result.issues.size)
        }

    @Test
    fun `the color of a gradient stop and of a filter primitive is closed by its end`() =
        runTest {
            for (tag in listOf("stop-color", "flood-color", "lighting-color")) {
                assertEquals(definitions("$tag=\"rgb(0,128,0)\""), definitions("$tag=\"rgb(0,128,0\""), tag)
                assertEquals(definitions("style=\"$tag:rgb(0,128,0)\""), definitions("style=\"$tag:rgb(0,128,0\""), "$tag in style")
            }
        }

    @Test
    fun `what closes nothing stays unreadable`() =
        runTest {
            val values = listOf("rgb(0,128,0))", "rgb(0,128,0) )", "url (#p)", "rgb(0,128")
            val none = read("")
            for (value in values) {
                val read = read("fill='$value'")
                assertEquals(none.first, read.first, value)
                assertEquals(1, read.second.size, value)
            }
        }

    private fun assertReadAlike(values: List<Written>) =
        runTest {
            val unread = mutableListOf<String>()
            for (value in values) {
                for (attributes in listOf(value.property + "=\"%\"", "style=\"${value.property}:%\"")) {
                    if (read(attributes.replace("%", value.written)) != read(attributes.replace("%", value.meant))) {
                        unread += attributes.replace("%", value.written)
                    }
                }
            }
            assertEquals(emptyList(), unread)
        }

    /** The style and transform of an element with these [attributes], and the warnings. */
    private suspend fun read(attributes: String): Pair<String, List<String>> {
        val result = VektorParser.parse("""<svg><rect id="a" width="1" height="1" $attributes/></svg>""")
        val rect = assertIs<SvgRect>(result.doc.getElementById("a"))
        return "${rect.style} ${rect.transform}" to result.issues.map { it.message }
    }

    private suspend fun definitions(attributes: String): String {
        val result =
            VektorParser.parse(
                """<svg><linearGradient id="g"><stop $attributes/></linearGradient>
                <filter id="f"><feFlood $attributes/><feDiffuseLighting $attributes><feDistantLight/></feDiffuseLighting></filter></svg>""",
            )
        return NODE_ID.replace("${result.doc.root} ${result.issues}", "")
    }
}

private class Written(
    val property: String,
    val written: String,
    val meant: String,
)

private val NODE_ID = Regex("""NodeId\(raw=\d+\)""")

private val openValues =
    listOf(
        Written("fill", "rgb(0,128,0", "rgb(0,128,0)"),
        Written("fill", "url(#p", "url(#p)"),
        Written("fill", "url('#p", "url(#p)"),
        Written("fill", "url('#p'", "url(#p)"),
        Written("fill", "url(#p) rgb(1,2,3", "url(#p) rgb(1,2,3)"),
        Written("stroke", "hsl(1 2% 3%", "hsl(1 2% 3%)"),
        Written("filter", "blur(4px", "blur(4px)"),
        Written("filter", "opacity(.5) blur(4px", "opacity(.5) blur(4px)"),
        Written("filter", "drop-shadow(1px 2px rgb(1,2,3", "drop-shadow(1px 2px rgb(1,2,3))"),
        Written("filter", "url(#f", "url(#f)"),
        Written("clip-path", "circle(40%", "circle(40%)"),
        Written("clip-path", "url(#c", "url(#c)"),
        Written("clip", "rect(1px,2px,3px,4px", "rect(1px,2px,3px,4px)"),
        Written("mask", "url(#m", "url(#m)"),
        Written("marker-end", "url(#k", "url(#k)"),
    )

private val upperCaseUrls =
    listOf("fill", "stroke", "filter", "clip-path", "mask", "marker-start", "marker-end").map { Written(it, "URL(#p)", "url(#p)") } +
        Written("fill", "Url( '#p' ) red", "url(#p) red")
