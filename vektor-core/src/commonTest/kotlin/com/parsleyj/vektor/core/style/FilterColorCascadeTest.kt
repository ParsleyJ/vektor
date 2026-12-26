package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.testsupport.TestColors
import com.parsleyj.vektor.testsupport.node
import com.parsleyj.vektor.testsupport.svgDoc
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame

/** The cascade settles a `currentColor` in a filter as it does the one of a gradient stop. */
class FilterColorCascadeTest {
    @Test
    fun `a filter takes the color of the elements around it`() {
        val out = cascade(filterInGroup(Style(color = TestColors.RED), coloured(Color.CurrentColor)))
        assertEquals(coloured(TestColors.RED), assertIs<SvgFilter>(out.node("f")).primitives)
    }

    @Test
    fun `a filter with no color in scope takes the initial black`() {
        val out = cascade(filterInGroup(Style(), coloured(Color.CurrentColor)))
        assertEquals(coloured(TestColors.BLACK), assertIs<SvgFilter>(out.node("f")).primitives)
    }

    @Test
    fun `a filter with finished colours is preserved as the same instance`() {
        val doc = filterInGroup(Style(color = TestColors.RED), coloured(TestColors.BLUE))
        assertSame(doc.node("f"), cascade(doc).node("f"))
    }

    @Test
    fun `one filter function for two elements takes the color of each`() {
        val shared = Style(filter = FilterValue.Inline(coloured(Color.CurrentColor)))
        val out =
            cascade(
                svgDoc(viewBox = Rect(0f, 0f, 10f, 10f), style = Style(color = TestColors.RED)) {
                    circle(cx = 5f, cy = 5f, r = 4f, id = "inherits", style = shared)
                    circle(cx = 5f, cy = 5f, r = 4f, id = "own", style = shared.copy(color = TestColors.BLUE))
                },
            )
        assertEquals(FilterValue.Inline(coloured(TestColors.RED)), assertIs<SvgCircle>(out.node("inherits")).style.filter)
        assertEquals(FilterValue.Inline(coloured(TestColors.BLUE)), assertIs<SvgCircle>(out.node("own")).style.filter)
    }
}

private fun cascade(doc: SvgDocument): SvgDocument = InheritingCascadeStyle()(doc, NoopIssueSink)

/** The four primitives that have a colour, in [color], and one that has none. */
private fun coloured(color: Color): ImmutableList<FilterPrimitive> =
    persistentListOf(
        FilterPrimitive.Offset(dx = 1f, dy = 1f),
        FilterPrimitive.Flood(floodColor = color, floodOpacity = 1f),
        FilterPrimitive.DropShadow(dx = 1f, dy = 1f, stdDeviation = 0f, floodColor = color, floodOpacity = 1f),
        FilterPrimitive.DiffuseLighting(surfaceScale = 1f, diffuseConstant = 1f, lightingColor = color, light = null),
        FilterPrimitive.SpecularLighting(
            surfaceScale = 1f,
            specularConstant = 1f,
            specularExponent = 1f,
            lightingColor = color,
            light = null,
        ),
    )

private fun filterInGroup(
    style: Style,
    primitives: ImmutableList<FilterPrimitive>,
): SvgDocument =
    svgDoc(viewBox = Rect(0f, 0f, 10f, 10f)) {
        g(style = style) {
            filter(id = "f", primitives = primitives)
        }
    }
