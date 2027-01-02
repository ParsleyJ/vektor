package com.parsleyj.vektor.samples

import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.style.BlendMode
import com.parsleyj.vektor.document.style.Isolation
import com.parsleyj.vektor.document.style.ResolvedStyle
import com.parsleyj.vektor.samples.slots.REFERENCE_BOARD_NORMAL_BLEND_SVG
import com.parsleyj.vektor.samples.slots.REFERENCE_BOARD_SVG
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class BlendSamplesTest {
    @Test
    fun `reference board variants resolve their band blend mode`() =
        runBlocking {
            val multiplied =
                assertIs<SvgRect>(
                    value =
                        VektorParser
                            .parse(xml = REFERENCE_BOARD_SVG)
                            .doc.root.children
                            .single { it.id == "band" },
                )
            val normal =
                assertIs<SvgRect>(
                    value =
                        VektorParser
                            .parse(xml = REFERENCE_BOARD_NORMAL_BLEND_SVG)
                            .doc.root.children
                            .single { it.id == "band" },
                )
            assertEquals(expected = BlendMode.Multiply, actual = ResolvedStyle(style = multiplied.style).mixBlendMode)
            assertEquals(expected = BlendMode.Normal, actual = ResolvedStyle(style = normal.style).mixBlendMode)
        }

    @Test
    fun `blend sample resolves modes and isolation`() =
        runBlocking {
            val groups =
                VektorParser
                    .parse(xml = BLEND_MODE_SVG)
                    .doc.root.children
                    .filterIsInstance<SvgG>()
            assertEquals(expected = 2, actual = groups.size)
            val expected = listOf(BlendMode.Multiply, BlendMode.Screen, BlendMode.Overlay)
            for (group in groups) {
                assertEquals(
                    expected = expected,
                    actual =
                        group.children.map {
                            ResolvedStyle(style = assertIs<SvgCircle>(value = it).style).mixBlendMode
                        },
                )
            }
            assertEquals(expected = Isolation.AUTO, actual = ResolvedStyle(style = groups[0].style).isolation)
            assertEquals(expected = Isolation.ISOLATE, actual = ResolvedStyle(style = groups[1].style).isolation)
        }
}
