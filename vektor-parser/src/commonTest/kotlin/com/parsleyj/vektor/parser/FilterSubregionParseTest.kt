package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.model.FilterSubregion
import com.parsleyj.vektor.document.model.SvgFilter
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
                    x = Length(value = 1f, unit = LengthUnit.USER),
                    y = Length(value = 2f, unit = LengthUnit.PERCENT),
                    width = Length(value = 30f, unit = LengthUnit.USER),
                    height = Length(value = 40f, unit = LengthUnit.PERCENT),
                )
            val lost =
                filterPrimitiveHandlersList.flatMap { handler ->
                    val start = """<svg><filter id="f"><${handler.name} x="1" y="2%" width="30" height="40%""""
                    listOf("$start/></filter></svg>", "$start></${handler.name}></filter></svg>", "$start>")
                        .filter { subregionIn(svg = it) != expected }
                }
            assertEquals(expected = emptyList(), actual = lost)
        }
}

private suspend fun subregionIn(svg: String): FilterSubregion? =
    assertIs<SvgFilter>(
        value =
            VektorParser
                .parse(xml = svg)
                .doc.root.children
                .single(),
    ).primitives
        .single()
        .subregion
