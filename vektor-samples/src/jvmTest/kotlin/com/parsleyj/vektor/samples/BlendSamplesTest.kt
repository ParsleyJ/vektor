package com.parsleyj.vektor.samples

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.style.BlendMode
import com.parsleyj.vektor.core.style.Isolation
import com.parsleyj.vektor.core.style.ResolvedStyle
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
                    VektorParser
                        .parse(REFERENCE_BOARD_SVG)
                        .doc.root.children
                        .single { it.id == "band" },
                )
            val normal =
                assertIs<SvgRect>(
                    VektorParser
                        .parse(REFERENCE_BOARD_NORMAL_BLEND_SVG)
                        .doc.root.children
                        .single { it.id == "band" },
                )
            assertEquals(BlendMode.Multiply, ResolvedStyle(multiplied.style).mixBlendMode)
            assertEquals(BlendMode.Normal, ResolvedStyle(normal.style).mixBlendMode)
        }

    @Test
    fun `blend sample resolves modes and isolation`() =
        runBlocking {
            val groups =
                VektorParser
                    .parse(BLEND_MODE_SVG)
                    .doc.root.children
                    .filterIsInstance<SvgG>()
            assertEquals(2, groups.size)
            val expected = listOf(BlendMode.Multiply, BlendMode.Screen, BlendMode.Overlay)
            for (group in groups) {
                assertEquals(expected, group.children.map { ResolvedStyle(assertIs<SvgCircle>(it).style).mixBlendMode })
            }
            assertEquals(Isolation.AUTO, ResolvedStyle(groups[0].style).isolation)
            assertEquals(Isolation.ISOLATE, ResolvedStyle(groups[1].style).isolation)
        }
}
