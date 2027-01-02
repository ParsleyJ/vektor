package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val FILTER = "{FILTER}"
private const val SHAPE = """<rect width="9" height="9" filter="url(#f)"/>"""
private const val PLAIN = """<rect width="9" height="9"/>"""
private const val NESTED = """<svg width="100" height="100" viewBox="0 0 80 40""""

private val ROOT_SIZE = Size(width = 400f, height = 300f)
private val INNER_SIZE = Size(width = 80f, height = 40f)

/** Percentages of a `<filter>` in user space measure the viewport around the filtered element, wherever the filter stands. */
class FilterPercentTest {
    @Test
    fun `the region and the primitives measure the viewport around the filtered element`() =
        runTest {
            val places =
                mapOf(
                    "$FILTER$SHAPE" to ROOT_SIZE,
                    "$FILTER$NESTED>$SHAPE</svg>" to INNER_SIZE,
                    """$FILTER<symbol id="s" viewBox="0 0 80 40">$SHAPE</symbol><use href="#s" width="100" height="100"/>""" to
                        INNER_SIZE,
                    """$FILTER<symbol id="s" viewBox="0 0 80 40">$PLAIN</symbol><use href="#s" width="9" height="9" filter="url(#f)"/>""" to
                        ROOT_SIZE,
                    """$FILTER$NESTED filter="url(#f)">$PLAIN</svg>""" to INNER_SIZE,
                    "$NESTED>$FILTER</svg>$SHAPE" to ROOT_SIZE,
                    """$FILTER$NESTED><mask id="m">$SHAPE</mask></svg><rect width="9" height="9" mask="url(#m)"/>""" to
                        INNER_SIZE,
                )
            for (place in places) {
                val size = place.value
                val inNumbers =
                    filterOf(
                        width = "${size.width / 2}",
                        height = "${size.height / 2}",
                        floodWidth = "${size.width / 4}",
                        floodHeight = "${size.height / 4}",
                    )

                assertEquals(
                    expected = drawingOf(content = place.key, filter = inNumbers),
                    actual =
                        drawingOf(
                            content = place.key,
                            filter = filterOf(width = "50%", height = "50%", floodWidth = "25%", floodHeight = "25%"),
                        ),
                    message = place.key,
                )
            }
        }
}

private suspend fun drawingOf(
    content: String,
    filter: String,
): String =
    VektorParser
        .parse(
            xml = """<svg viewBox="0 0 400 300">${content.replace(oldValue = FILTER, newValue = filter)}</svg>""",
        ).doc
        .drawing()

/** A filter region of [width] by [height] at 0,0, with a flood of [floodWidth] by [floodHeight] there. */
private fun filterOf(
    width: String,
    height: String,
    floodWidth: String,
    floodHeight: String,
): String =
    """<filter id="f" filterUnits="userSpaceOnUse" x="0" y="0" width="$width" height="$height">""" +
        """<feFlood x="0" y="0" width="$floodWidth" height="$floodHeight"/></filter>"""
