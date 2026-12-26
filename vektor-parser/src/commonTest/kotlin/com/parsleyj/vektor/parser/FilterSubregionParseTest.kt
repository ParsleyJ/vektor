package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.model.FilterSubregion
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.parser.internal.inbound.svg.handlers.filterPrimitiveHandlersList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** The subregion of a filter primitive: the `x`, `y`, `width` and `height` of its element. */
class FilterSubregionParseTest {
    @Test
    fun `every primitive keeps its subregion however its element ends`() =
        runTest {
            val expected =
                FilterSubregion(
                    x = Length(1f, LengthUnit.USER),
                    y = Length(2f, LengthUnit.PERCENT),
                    width = Length(30f, LengthUnit.USER),
                    height = Length(40f, LengthUnit.PERCENT),
                )
            val lost =
                filterPrimitiveHandlersList.flatMap { handler ->
                    val start = """<svg><filter id="f"><${handler.name} x="1" y="2%" width="30" height="40%""""
                    listOf("$start/></filter></svg>", "$start></${handler.name}></filter></svg>", "$start>")
                        .filter { subregionIn(it) != expected }
                }
            assertEquals(emptyList(), lost)
        }
}

private suspend fun subregionIn(svg: String): FilterSubregion? =
    assertIs<SvgFilter>(
        VektorParser
            .parse(svg)
            .doc.root.children
            .single(),
    ).primitives
        .single()
        .subregion
