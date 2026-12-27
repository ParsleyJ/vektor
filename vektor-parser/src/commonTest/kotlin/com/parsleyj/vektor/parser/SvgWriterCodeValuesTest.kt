package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.SvgWriteResult
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.ConvolveEdgeMode
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.core.model.TransferFunction
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.style.BasicShape
import com.parsleyj.vektor.core.style.BlendMode
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.GeometryBox
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.writeSvg
import com.parsleyj.vektor.set
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val DOCUMENT: String =
    """<svg xmlns="http://www.w3.org/2000/svg"><filter id="f"/><path id="p" d="M 0 0" filter="url(#f)"/></svg>"""

private val NO_COMMANDS = PathData(persistentListOf())
private val WITHOUT_MOVE = PathData(persistentListOf(PathCommand.LineTo(50f, 50f), PathCommand.LineTo(0f, 50f)))
private val NINE_TENTHS = TransferFunction.Table(persistentListOf(0.9f, 1f - 0.9f))

/** A kernel that is drawn. */
private val KERNEL =
    FilterPrimitive.ConvolveMatrix(
        orderX = 3,
        orderY = 3,
        kernel = List(9) { 1f }.toPersistentList(),
        divisor = 9f,
        bias = 0f,
        targetX = 1,
        targetY = 1,
        edgeMode = ConvolveEdgeMode.Duplicate,
        preserveAlpha = false,
        inError = false,
    )

/** Values that code can set and a file can't hold: the writer finds another form, or it warns. */
class SvgWriterCodeValuesTest {
    /** Without the clip, the element would show. */
    @Test
    fun `an empty clip shape still hides everything`() =
        runTest {
            val shapes = listOf(BasicShape.Path(FillRule.EvenOdd, NO_COMMANDS), BasicShape.Polygon(FillRule.EvenOdd, persistentListOf()))

            val written = shapes.map { styled(Style(clipPath = ClipPathValue.Shape(it, GeometryBox.FillBox))).keptValue("clip-path") }

            assertEquals(listOf("path(evenodd, 'M 0 0') fill-box", "polygon(evenodd, 0px 0px) fill-box"), written)
        }

    @Test
    fun `a path that does not begin with a move begins at the origin`() =
        runTest {
            val clip = ClipPathValue.Shape(BasicShape.Path(FillRule.NonZero, WITHOUT_MOVE), GeometryBox.BorderBox)
            val shape = writeSvg(VektorParser.parse(DOCUMENT).doc.set("p", SvgPath.D, WITHOUT_MOVE))

            assertEquals("M 0 0 L 50 50 L 0 50", shape.keptValue("d"))
            assertEquals("path('M 0 0 L 50 50 L 0 50')", styled(Style(clipPath = clip)).keptValue("clip-path"))
        }

    @Test
    fun `invert and opacity are written up to 1`() =
        runTest {
            val same = TransferFunction.Identity
            val opacity = FilterPrimitive.ComponentTransfer(same, same, same, TransferFunction.Table(persistentListOf(0f, 1f)))
            val kept = listOf(onColours(NINE_TENTHS), opacity)
            val more = listOf(onColours(TransferFunction.Table(persistentListOf(1.5f, -0.5f))), opacity.copy(a = tableTo(2f)))

            assertEquals("invert(0.9) opacity(1)", styled(Style(filter = FilterValue.Inline(kept.toPersistentList()))).keptValue("filter"))
            for (primitive in more) {
                val written = styled(Style(filter = FilterValue.Inline(persistentListOf(primitive))))
                assertEquals(1, written.issues.count { "'filter'" in it.message }, written.svg)
            }
        }

    @Test
    fun `a drawn convolution that a file makes an error is reported`() =
        runTest {
            val wrong =
                listOf(
                    KERNEL.copy(kernel = List(12) { 1f }.toPersistentList()),
                    KERNEL.copy(divisor = 0f),
                    KERNEL.copy(targetX = 3),
                    KERNEL.copy(targetY = -1),
                    KERNEL.copy(orderX = 0, kernel = persistentListOf()),
                )

            assertEquals(emptyList(), wrong.filter { filtered(it).issues.none { issue -> "feConvolveMatrix" in issue.message } })
            assertEquals(emptyList(), filtered(KERNEL).issues + filtered(KERNEL.copy(divisor = 0f, inError = true)).issues)
        }

    /** A reader takes the spaces away, and then the name can be that of another result. */
    @Test
    fun `a result name that reading changes is reported`() =
        runTest {
            val plain = FilterPrimitive.Offset(1f, 1f, input = "a", result = "b c")
            val merge = FilterPrimitive.Merge(persistentListOf("a", null))
            val blend = FilterPrimitive.Blend(BlendMode.Multiply, input2 = "a")
            val changed =
                listOf(
                    plain.copy(input = " a"),
                    plain.copy(result = ""),
                    merge.copy(nodeInputs = persistentListOf(null, "a\n")),
                    blend.copy(input2 = "a "),
                )

            assertEquals(emptyList(), changed.filter { filtered(it).issues.none { issue -> "result" in issue.message } })
            assertEquals(emptyList(), listOf(plain, merge, blend).flatMap { filtered(it).issues })
        }
}

private fun tableTo(amount: Float): TransferFunction = TransferFunction.Table(persistentListOf(0f, amount))

private fun onColours(table: TransferFunction): FilterPrimitive.ComponentTransfer =
    FilterPrimitive.ComponentTransfer(table, table, table, TransferFunction.Identity)

private suspend fun styled(style: Style): SvgWriteResult = writeSvg(VektorParser.parse(DOCUMENT).doc.set("p", Attributes.Style, style))

private suspend fun filtered(primitive: FilterPrimitive): SvgWriteResult =
    writeSvg(VektorParser.parse(DOCUMENT).doc.set("f", SvgFilter.Primitives, persistentListOf(primitive)))

/** The value of [attribute] on the path, which must come without a warning and stay the same when the file is read and written again. */
private suspend fun SvgWriteResult.keptValue(attribute: String): String {
    val again = VektorParser.parse(svg)
    assertEquals(emptyList(), issues + again.issues, svg)
    assertEquals(svg, writeSvg(again.doc).svg)
    return svg.substringAfter("<path").substringAfter(" $attribute=\"").substringBefore('"')
}
