package com.parsleyj.vektor.parse

import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Stands for the `width` and `height` of the `<use>` under test. */
private const val SIZE = "{SIZE}"

private const val ICON = """<symbol id="icon" viewBox="0 0 10 10"><rect width="20" height="5"/></symbol>"""
private const val USE = """<use href="#icon" $SIZE/>"""

/** A document whose `<use>` of a symbol fills [viewport] when it has no size, as measured in a browser. */
private data class SymbolPlace(
    val name: String,
    val svg: String,
    val viewport: String,
)

private val SYMBOL_PLACES =
    listOf(
        SymbolPlace(
            name = "a root with a viewBox",
            svg = """<svg viewBox="0 0 90 60">$ICON$USE</svg>""",
            viewport = """width="90" height="60"""",
        ),
        SymbolPlace(
            name = "a root with a viewBox and a size",
            svg = """<svg width="200" height="100" viewBox="0 0 90 60">$ICON$USE</svg>""",
            viewport = """width="90" height="60"""",
        ),
        SymbolPlace(
            name = "a root with only a size",
            svg = """<svg width="90" height="60">$ICON$USE</svg>""",
            viewport = """width="90" height="60"""",
        ),
        SymbolPlace(
            name = "a nested svg with a viewBox",
            svg = """<svg viewBox="0 0 90 60">$ICON<svg x="5" width="50" height="40" viewBox="0 0 20 30"><g>$USE</g></svg></svg>""",
            viewport = """width="20" height="30"""",
        ),
        SymbolPlace(
            name = "a nested svg with only a size",
            svg = """<svg viewBox="0 0 90 60">$ICON<svg x="5" width="50" height="40"><g>$USE</g></svg></svg>""",
            viewport = """width="50" height="40"""",
        ),
        SymbolPlace(
            name = "a symbol with a viewBox",
            svg = """<svg viewBox="0 0 90 60">$ICON<symbol id="outer" viewBox="0 0 40 20">$USE</symbol><use href="#outer" width="50" height="50"/></svg>""",
            viewport = """width="40" height="20"""",
        ),
        SymbolPlace(
            name = "a symbol without a viewBox",
            svg = """<svg viewBox="0 0 90 60">$ICON<symbol id="outer">$USE</symbol><use href="#outer" width="50" height="45"/></svg>""",
            viewport = """width="50" height="45"""",
        ),
        SymbolPlace(
            name = "a use of a nested svg",
            svg = """<svg viewBox="0 0 90 60">$ICON<defs><svg id="outer" width="50" height="40" viewBox="0 0 20 30">$USE</svg></defs><use href="#outer" x="9"/></svg>""",
            viewport = """width="20" height="30"""",
        ),
        SymbolPlace(
            name = "a use of a use of a group",
            svg = """<svg viewBox="0 0 90 60">$ICON<defs><g id="group">$USE</g><use id="again" href="#group"/></defs><svg width="50" height="40"><use href="#again"/></svg></svg>""",
            viewport = """width="50" height="40"""",
        ),
        SymbolPlace(
            name = "the tile of a pattern",
            svg = """<svg viewBox="0 0 90 60">$ICON<pattern id="tile" width="50" height="50" patternUnits="userSpaceOnUse">$USE</pattern><rect width="80" height="60" fill="url(#tile)"/></svg>""",
            viewport = """width="90" height="60"""",
        ),
    )

/**
 * A `<use>` of a `<symbol>` without `width` or `height` takes 100% of the viewport that it stands in.
 *
 * @covers SVG11.5.6.05
 */
class SymbolViewportTest {
    @Test
    fun `a use of a symbol without a size fills the viewport around it`() =
        runTest {
            val wrong =
                SYMBOL_PLACES.filter { place ->
                    place.drawing(size = "") != place.drawing(size = place.viewport)
                }
            assertEquals(expected = emptyList(), actual = wrong.map { it.name })
        }

    @Test
    fun `a use of a symbol with one length takes the other from the viewport around it`() =
        runTest {
            val wrong =
                SYMBOL_PLACES.filter { place ->
                    place.viewport.split(" ").any { length ->
                        place.drawing(size = length) !=
                            place.drawing(size = place.viewport)
                    }
                }
            assertEquals(expected = emptyList(), actual = wrong.map { it.name })
        }

    private suspend fun SymbolPlace.drawing(size: String): String =
        VektorParser.parse(xml = svg.replace(oldValue = SIZE, newValue = size)).doc.drawing()
}
