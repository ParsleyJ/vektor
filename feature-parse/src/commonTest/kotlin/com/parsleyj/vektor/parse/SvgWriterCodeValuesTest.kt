package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgPath
import com.parsleyj.vektor.document.model.TransferFunction
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.document.style.BasicShape
import com.parsleyj.vektor.document.style.BlendMode
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.GeometryBox
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.write.SvgWriteResult
import com.parsleyj.vektor.write.writeSvg
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val DOCUMENT: String =
    """<svg xmlns="http://www.w3.org/2000/svg"><filter id="f"/><path id="p" d="M 0 0" filter="url(#f)"/></svg>"""

private val NO_COMMANDS = PathData(commands = persistentListOf())
private val WITHOUT_MOVE =
    PathData(commands = persistentListOf(PathCommand.LineTo(x = 50f, y = 50f), PathCommand.LineTo(x = 0f, y = 50f)))
private val NINE_TENTHS = TransferFunction.Table(values = persistentListOf(0.9f, 1f - 0.9f))

/** Values that code can set and a file can't hold: the writer finds another form, or it warns. */
class SvgWriterCodeValuesTest {
    /** Without the clip, the element would show. */
    @Test
    fun `an empty clip shape still hides everything`() =
        runTest {
            val shapes =
                listOf(
                    BasicShape.Path(rule = FillRule.EvenOdd, data = NO_COMMANDS),
                    BasicShape.Polygon(rule = FillRule.EvenOdd, points = persistentListOf()),
                )

            val written =
                shapes.map {
                    styled(
                        style = Style(clipPath = ClipPathValue.Shape(shape = it, referenceBox = GeometryBox.FillBox)),
                    ).keptValue(attribute = "clip-path")
                }

            assertEquals(
                expected = listOf("path(evenodd, 'M 0 0') fill-box", "polygon(evenodd, 0px 0px) fill-box"),
                actual = written,
            )
        }

    @Test
    fun `a path that does not begin with a move begins at the origin`() =
        runTest {
            val clip =
                ClipPathValue.Shape(
                    shape = BasicShape.Path(rule = FillRule.NonZero, data = WITHOUT_MOVE),
                    referenceBox = GeometryBox.BorderBox,
                )
            val shape =
                writeSvg(
                    doc =
                        VektorParser
                            .parse(
                                xml = DOCUMENT,
                            ).doc
                            .set(svgId = "p", attr = SvgPath.D, value = WITHOUT_MOVE),
                )

            assertEquals(expected = "M 0 0 L 50 50 L 0 50", actual = shape.keptValue(attribute = "d"))
            assertEquals(
                expected = "path('M 0 0 L 50 50 L 0 50')",
                actual = styled(style = Style(clipPath = clip)).keptValue(attribute = "clip-path"),
            )
        }

    @Test
    fun `invert and opacity are written up to 1`() =
        runTest {
            val same = TransferFunction.Identity
            val opacity =
                FilterPrimitive.ComponentTransfer(
                    r = same,
                    g = same,
                    b = same,
                    a = TransferFunction.Table(values = persistentListOf(0f, 1f)),
                )
            val kept = listOf(onColours(table = NINE_TENTHS), opacity)
            val more =
                listOf(
                    onColours(table = TransferFunction.Table(values = persistentListOf(1.5f, -0.5f))),
                    opacity.copy(a = tableTo(amount = 2f)),
                )

            assertEquals(
                expected = "invert(0.9) opacity(1)",
                actual =
                    styled(
                        style = Style(filter = FilterValue.Inline(primitives = kept.toPersistentList())),
                    ).keptValue(attribute = "filter"),
            )
            for (primitive in more) {
                val written =
                    styled(style = Style(filter = FilterValue.Inline(primitives = persistentListOf(primitive))))
                assertEquals(
                    expected = 1,
                    actual = written.issues.count { "'filter'" in it.message },
                    message = written.svg,
                )
            }
        }

    /** A reader takes the spaces away, and then the name can be that of another result. */
    @Test
    fun `a result name that reading changes is reported`() =
        runTest {
            val plain = FilterPrimitive.Offset(dx = 1f, dy = 1f, input = "a", result = "b c")
            val merge = FilterPrimitive.Merge(nodeInputs = persistentListOf("a", null))
            val blend = FilterPrimitive.Blend(mode = BlendMode.Multiply, input2 = "a")
            val changed =
                listOf(
                    plain.copy(input = " a"),
                    plain.copy(result = ""),
                    merge.copy(nodeInputs = persistentListOf(null, "a\n")),
                    blend.copy(input2 = "a "),
                )

            assertEquals(
                expected = emptyList(),
                actual =
                    changed.filter {
                        filtered(primitive = it).issues.none { issue ->
                            "result" in
                                issue.message
                        }
                    },
            )
            assertEquals(
                expected = emptyList(),
                actual = listOf(plain, merge, blend).flatMap { filtered(primitive = it).issues },
            )
        }
}

private fun tableTo(amount: Float): TransferFunction = TransferFunction.Table(values = persistentListOf(0f, amount))

private fun onColours(table: TransferFunction): FilterPrimitive.ComponentTransfer =
    FilterPrimitive.ComponentTransfer(r = table, g = table, b = table, a = TransferFunction.Identity)

private suspend fun styled(style: Style): SvgWriteResult =
    writeSvg(doc = VektorParser.parse(xml = DOCUMENT).doc.set(svgId = "p", attr = Attributes.Style, value = style))

private suspend fun filtered(primitive: FilterPrimitive): SvgWriteResult =
    writeSvg(
        doc =
            VektorParser
                .parse(
                    xml = DOCUMENT,
                ).doc
                .set(svgId = "f", attr = SvgFilter.Primitives, value = persistentListOf(primitive)),
    )

/** The value of [attribute] on the path, which must come without a warning and stay the same when the file is read and written again. */
private suspend fun SvgWriteResult.keptValue(attribute: String): String {
    val again = VektorParser.parse(xml = svg)
    assertEquals(expected = emptyList(), actual = issues + again.issues, message = svg)
    assertEquals(expected = svg, actual = writeSvg(doc = again.doc).svg)
    return svg
        .substringAfter(
            delimiter = "<path",
        ).substringAfter(delimiter = " $attribute=\"")
        .substringBefore(delimiter = '"')
}
