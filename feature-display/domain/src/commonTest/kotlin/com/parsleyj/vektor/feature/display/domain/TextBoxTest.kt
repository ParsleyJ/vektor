package com.parsleyj.vektor.feature.display.domain

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.scene.projection.ClipDefinition
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.ClipPathUnits
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.model.internal.domain.withStyleOf
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.style.BaselineShift
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.Direction
import com.parsleyj.vektor.document.style.DominantBaseline
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.LengthAdjust
import com.parsleyj.vektor.document.style.MaskValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TextAnchor
import com.parsleyj.vektor.document.style.WritingMode
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import com.parsleyj.vektor.testsupport.asContainer
import com.parsleyj.vektor.testsupport.asTextLike
import com.parsleyj.vektor.testsupport.assertRectCloseTo
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The two boxes of a text. [TextLike.localBounds] is never smaller than the letters. The geometry box, which
 * bounding-box units, slots and hits measure, is the best guess at their em boxes: each letter one font size
 * wide, one above the baseline and 0.3 below it. All texts here have a font size of 10.
 */
class TextBoxTest {
    @Test
    fun `the geometry box lies on the side of the start that the anchor and the direction give`() {
        val anchored = { anchor: TextAnchor -> text(content = "abcd", style = TEXT_STYLE.copy(textAnchor = anchor)) }
        val rightToLeft = { anchor: TextAnchor ->
            text(content = "abcd", style = TEXT_STYLE.copy(textAnchor = anchor, direction = Direction.RTL))
        }

        assertRectCloseTo(
            expected = Rect(x = 100f, y = 40f, width = 40f, height = 13f),
            actual = geometryOf(text = anchored(TextAnchor.START)),
        )
        assertRectCloseTo(
            expected = Rect(x = 80f, y = 40f, width = 40f, height = 13f),
            actual = geometryOf(text = anchored(TextAnchor.MIDDLE)),
        )
        assertRectCloseTo(
            expected = Rect(x = 60f, y = 40f, width = 40f, height = 13f),
            actual = geometryOf(text = anchored(TextAnchor.END)),
        )
        assertRectCloseTo(
            expected = Rect(x = 60f, y = 40f, width = 40f, height = 13f),
            actual = geometryOf(text = rightToLeft(TextAnchor.START)),
        )
        assertRectCloseTo(
            expected = Rect(x = 100f, y = 40f, width = 40f, height = 13f),
            actual = geometryOf(text = rightToLeft(TextAnchor.END)),
        )
    }

    @Test
    fun `a line that begins with a y alone has its own anchor`() {
        val centred = TEXT_STYLE.copy(textAnchor = TextAnchor.MIDDLE)
        val second = SvgTextRun.Tspan(runs = persistentListOf(plain(content = "ef")), y = 70f)
        val text =
            Build.text(
                x = 100f,
                y = 50f,
                runs = persistentListOf(plain(content = "abcd"), second),
                style = centred,
            )

        // "abcd" from 80 to 120, and "ef" around the pen, which stands at 140.
        assertRectCloseTo(
            expected = Rect(x = 80f, y = 40f, width = 70f, height = 33f),
            actual = geometryOf(text = text),
        )
    }

    @Test
    fun `the geometry box of vertical text goes down from the start and has the column in its middle`() {
        val vertical = TEXT_STYLE.copy(writingMode = WritingMode.VERTICAL_RL)

        assertRectCloseTo(
            expected = Rect(x = 93.5f, y = 50f, width = 13f, height = 40f),
            actual = geometryOf(text = text(content = "abcd", style = vertical)),
        )
        // Each letter has a line of its own there, so spacing never takes the pen back.
        assertRectCloseTo(
            expected = Rect(x = 93.5f, y = 50f, width = 13f, height = 32.5f),
            actual = geometryOf(text = text(content = "abcd", style = vertical.copy(letterSpacing = -48f))),
        )
    }

    @Test
    fun `the geometry box has the letter spacing between the letters and none after the last one`() {
        assertRectCloseTo(
            expected = Rect(x = 100f, y = 40f, width = 130f, height = 13f),
            actual = geometryOf(text = text(content = "abcd", style = TEXT_STYLE.copy(letterSpacing = 30f))),
        )
    }

    @Test
    fun `the geometry box reaches back as far as negative spacing takes narrow letters`() {
        val spaced = TEXT_STYLE.copy(letterSpacing = -20f)

        assertRectCloseTo(
            expected = Rect(x = 100f - 4f * 17.5f, y = 40f, width = 80f, height = 13f),
            actual = geometryOf(text = text(content = "abcde", style = spaced)),
        )
        assertRectCloseTo(
            expected = Rect(x = 100f, y = 40f, width = 97.5f, height = 13f),
            actual = geometryOf(text = text(content = "abcde", style = spaced.copy(direction = Direction.RTL))),
        )
        assertRectCloseTo(
            expected = Rect(x = 100f - 2f * 43f, y = 40f, width = 106f, height = 13f),
            actual = geometryOf(text = text(content = "a b c", style = TEXT_STYLE.copy(wordSpacing = -48f))),
        )
    }

    @Test
    fun `the geometry box follows a named baseline and a baseline shift`() {
        val hanging = text(content = "abcd", style = TEXT_STYLE.copy(dominantBaseline = DominantBaseline.TEXT_BEFORE_EDGE))
        val central = text(content = "abcd", style = TEXT_STYLE.copy(dominantBaseline = DominantBaseline.CENTRAL))
        val raised =
            SvgTextRun.Tspan(
                style = Style(baselineShift = BaselineShift.Length(userUnits = 4f)),
                runs = persistentListOf(SvgTextRun.Text(content = "abcd")),
            )

        assertRectCloseTo(
            expected = Rect(x = 100f, y = 50f, width = 40f, height = 13f),
            actual = geometryOf(text = hanging),
        )
        assertRectCloseTo(
            expected = Rect(x = 100f, y = 43.5f, width = 40f, height = 13f),
            actual = geometryOf(text = central),
        )
        assertRectCloseTo(
            expected = Rect(x = 100f, y = 36f, width = 40f, height = 13f),
            actual = geometryOf(text = lines(raised)),
        )
    }

    @Test
    fun `the geometry box holds a letter that turns about its pen`() {
        val turned = text(content = "a", rotate = 90f)
        val stretched =
            text(content = "a", rotate = 90f, textLength = 130f, lengthAdjust = LengthAdjust.SPACING_AND_GLYPHS)

        assertRectCloseTo(
            expected = Rect(x = 97f, y = 50f, width = 13f, height = 10f),
            actual = geometryOf(text = turned),
        )
        assertRectCloseTo(
            expected = Rect(x = 97f, y = 50f, width = 13f, height = 130f),
            actual = geometryOf(text = stretched),
        )
    }

    @Test
    fun `a letter that turns after it was stretched stays inside the bounds`() {
        val stretched =
            text(content = "a", rotate = 90f, textLength = 130f, lengthAdjust = LengthAdjust.SPACING_AND_GLYPHS)

        assertTrue(actual = boundsOf(text = stretched).bottom >= 50f + 130f, message = "${boundsOf(text = stretched)}")
    }

    @Test
    fun `letters that walk back past the start stay inside the bounds`() {
        val spaced = boundsOf(text = text(content = "abcde", style = TEXT_STYLE.copy(letterSpacing = -48f)))
        val words = boundsOf(text = text(content = "a b c", style = TEXT_STYLE.copy(wordSpacing = -48f)))

        assertTrue(actual = spaced.x <= 100f - 4f * 48f, message = "$spaced")
        assertTrue(actual = words.x <= 100f - 2f * 48f, message = "$words")
    }

    @Test
    fun `a text length is exact and stands at its place on the line`() {
        for (adjust in LengthAdjust.entries) {
            val inTheMiddle =
                lines(
                    plain(content = "ab"),
                    long(content = "cd", length = 100f, adjust = adjust),
                    plain(content = "ef"),
                )
            val twoInARow =
                lines(
                    long(content = "ab", length = 100f, adjust = adjust),
                    long(content = "cd", length = 50f, adjust = adjust),
                )

            assertRectCloseTo(
                expected = Rect(x = 100f, y = 40f, width = 20f + 100f + 20f, height = 13f),
                actual = geometryOf(text = inTheMiddle),
                label = "$adjust",
            )
            assertRectCloseTo(
                expected = Rect(x = 100f, y = 40f, width = 100f + 50f, height = 13f),
                actual = geometryOf(text = twoInARow),
                label = "$adjust",
            )
            assertTrue(
                actual = boundsOf(text = twoInARow).right >= 100f + 100f + 50f,
                message = "$adjust ${boundsOf(text = twoInARow)}",
            )
        }
    }

    @Test
    fun `a text length on the last of ten lines leaves the box of the first nine alone`() {
        val nine =
            List(
                size = 9,
            ) { line ->
                SvgTextRun.Tspan(
                    x = 5000f,
                    y = 20f * line,
                    runs = persistentListOf(SvgTextRun.Text(content = "abcd")),
                )
            }
        val last = SvgTextRun.Tspan(x = 0f, y = 200f, runs = persistentListOf(SvgTextRun.Text(content = "abcd")))
        val natural = lines(*nine.toTypedArray(), last)
        val stretched =
            lines(*nine.toTypedArray(), last.copy(textLength = Length(value = 1000f, unit = LengthUnit.USER)))

        assertEquals(expected = boundsOf(text = natural).right, actual = boundsOf(text = stretched).right)
        assertEquals(expected = 5040f, actual = geometryOf(text = stretched).right)
        assertRectCloseTo(expected = geometryOf(text = natural), actual = geometryOf(text = stretched))
    }

    @Test
    fun `text on a path counts how far dy moves it from the path`() {
        val away = SvgTextRun.Tspan(dy = 40f, runs = persistentListOf(SvgTextRun.Text(content = "ab")))
        val back = away.copy(dy = -30f)
        val onPath = SvgTextRun.TextPath(href = "p", runs = persistentListOf(away, away, back))
        val next =
            SvgTextRun.TextPath(
                href = "p",
                runs =
                    persistentListOf(
                        SvgTextRun.Tspan(dy = 5f, runs = persistentListOf(SvgTextRun.Text(content = "ab"))),
                    ),
            )

        assertRectCloseTo(
            expected = Rect(x = 200f - 90f, y = 300f - 90f, width = 100f + 180f, height = 180f),
            actual = geometryOf(text = lines(onPath)),
        )
        assertRectCloseTo(
            expected = Rect(x = 200f - 15f, y = 300f - 15f, width = 100f + 30f, height = 30f),
            actual = geometryOf(text = lines(next)),
        )
        assertTrue(
            actual = boundsOf(text = lines(onPath)).bottom >= 300f + 80f + 10f,
            message = "${boundsOf(text = lines(onPath))}",
        )
    }

    @Test
    fun `text after a path goes on where the pen of the path text is`() {
        val onPath =
            SvgTextRun.TextPath(
                href = "p",
                runs =
                    persistentListOf(
                        SvgTextRun.Tspan(x = 700f, runs = persistentListOf(SvgTextRun.Text(content = "ab"))),
                    ),
            )

        assertEquals(expected = 740f, actual = geometryOf(text = lines(onPath, plain(content = "cd"))).right)
        assertTrue(actual = boundsOf(text = lines(onPath, plain(content = "cd"))).right >= 740f)
    }

    @Test
    fun `a clip path in bounding box units measures the geometry box of a text`() {
        assertRectCloseTo(expected = LINK, actual = geometryOf(text = text(content = "link")))
    }

    @Test
    fun `a clip path in bounding box units measures the geometry box of a text in a group`() {
        val group =
            drawn(
                node =
                    Build.g(
                        children = persistentListOf(text(content = "link")),
                        style = Style(clipPath = ClipPathValue.Ref(id = "c")),
                    ),
            )

        assertRectCloseTo(expected = LINK, actual = unitBoxOf(clip = asContainer(node = group).clip))
    }

    @Test
    fun `a mask and a filter measure the geometry box of a text`() {
        val around = Rect(x = 96f, y = 38.7f, width = 1.2f * 40f, height = 1.2f * 13f)
        val masked =
            asContainer(node = drawn(node = text(content = "link", style = TEXT_STYLE.copy(mask = MaskValue.Ref(id = "m")))))
        val filtered =
            asContainer(
                node = drawn(node = text(content = "link", style = TEXT_STYLE.copy(filter = FilterValue.Ref(id = "f")))),
            )

        assertRectCloseTo(expected = around, actual = masked.mask?.region.let(block = ::assertNotNull))
        assertRectCloseTo(expected = around, actual = filtered.effect?.region.let(block = ::assertNotNull))
    }

    @Test
    fun `the slot of a text and of the group around it has the geometry box`() {
        val text = drawn(node = text(content = "link"))
        val group = drawn(node = Build.g(children = persistentListOf(text(content = "link"))))

        assertRectCloseTo(expected = LINK, actual = slotBoxOf(node = text))
        assertRectCloseTo(expected = LINK, actual = slotBoxOf(node = group))
    }

    @Test
    fun `a text is hit inside its geometry box only`() {
        val text = drawn(node = text(content = "link"))
        val hit = { x: Float, y: Float -> listOf(element = text).hitTest(point = Point(x = x, y = y)) }

        assertEquals(expected = text.nodeId, actual = hit(101f, 41f))
        assertEquals(expected = text.nodeId, actual = hit(139f, 52f))
        assertNull(actual = hit(95f, 45f), message = "left of the start")
        assertNull(actual = hit(120f, 35f), message = "above the letters")
        assertNull(actual = hit(120f, 58f), message = "below the letters")
    }

    private fun boundsOf(text: SvgText): Rect = asTextLike(node = drawn(node = text)).localBounds

    /** The geometry box of [text], read from a clip path that is one bounding box large. */
    private fun geometryOf(text: SvgText): Rect =
        unitBoxOf(
            clip =
                asTextLike(
                    node =
                        drawn(
                            node = text.withStyleOf(style = text.style.copy(clipPath = ClipPathValue.Ref(id = "c"))),
                        ),
                ).clip,
        )

    private fun unitBoxOf(clip: ClipDefinition?): Rect =
        clip
            .let(block = ::assertNotNull)
            .children
            .single()
            .ctm
            .apply(r = Rect(x = 0f, y = 0f, width = 1f, height = 1f))

    private fun slotBoxOf(node: Renderable): Rect {
        val slot = NodeId.mint()
        val splice =
            SlotSplice(
                markerId = slot,
                anchor = SpliceAnchor.Replace(target = node.nodeId),
                order = 0,
                declarationIndex = 0,
                unclipped = false,
            )
        return listOf(
            element = node,
        ).spliceSlots(slots = listOf(element = splice)).elementBoxes[slot].let(block = ::assertNotNull)
    }

    /** What [node] is drawn as, next to a filter "f", a mask "m", a clip path "c" and a path "p". */
    private fun drawn(node: SvgNode): Renderable {
        val definitions =
            persistentListOf(
                Build.filter(id = "f", primitives = persistentListOf(FilterPrimitive.GaussianBlur(stdDeviation = 1f))),
                Build.mask(
                    children = persistentListOf(Build.rect(x = 0f, y = 0f, width = 200f, height = 200f)),
                    id = "m",
                ),
                Build.clipPath(
                    children = persistentListOf(Build.rect(x = 0f, y = 0f, width = 1f, height = 1f)),
                    id = "c",
                    units = ClipPathUnits.OBJECT_BOUNDING_BOX,
                ),
                Build.defs(children = persistentListOf(Build.path(d = LINE, id = "p"))),
                node,
            )
        val root =
            ProjectAssembly
                .pipeline()
                .renderTree(
                    document = Build.document(root = Build.svg(viewBox = null, children = definitions)),
                ).single()
        return asContainer(node = root).children.single()
    }

    private fun text(
        content: String,
        style: Style = TEXT_STYLE,
        rotate: Float? = null,
        textLength: Float? = null,
        lengthAdjust: LengthAdjust = LengthAdjust.SPACING,
    ): SvgText =
        Build.text(
            x = 100f,
            y = 50f,
            runs = persistentListOf(SvgTextRun.Text(content = content)),
            style = style,
            rotate = listOfNotNull(element = rotate).toPersistentList(),
            textLength = textLength?.let { length -> Length(value = length, unit = LengthUnit.USER) },
            lengthAdjust = lengthAdjust,
        )

    private fun lines(vararg runs: SvgTextRun): SvgText =
        Build.text(x = 100f, y = 50f, runs = runs.toList().toPersistentList(), style = TEXT_STYLE)

    private fun plain(content: String): SvgTextRun = SvgTextRun.Text(content = content)

    private fun long(
        content: String,
        length: Float,
        adjust: LengthAdjust,
    ): SvgTextRun =
        SvgTextRun.Tspan(
            runs = persistentListOf(SvgTextRun.Text(content = content)),
            textLength = Length(value = length, unit = LengthUnit.USER),
            lengthAdjust = adjust,
        )
}

private val TEXT_STYLE: Style = Style(fontSize = 10f)

/** The geometry box of "link" at 100, 50. */
private val LINK: Rect = Rect(x = 100f, y = 40f, width = 40f, height = 13f)

private val LINE: PathData =
    PathData(
        commands = persistentListOf(PathCommand.MoveTo(x = 200f, y = 300f), PathCommand.LineTo(x = 300f, y = 300f)),
    )
