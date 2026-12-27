package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.ClipPathUnits
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.style.BaselineShift
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.Direction
import com.parsleyj.vektor.core.style.DominantBaseline
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.LengthAdjust
import com.parsleyj.vektor.core.style.MaskValue
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.TextAnchor
import com.parsleyj.vektor.core.style.WritingMode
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
        val anchored = { anchor: TextAnchor -> text("abcd", style = TEN.copy(textAnchor = anchor)) }
        val rightToLeft = { anchor: TextAnchor -> text("abcd", style = TEN.copy(textAnchor = anchor, direction = Direction.RTL)) }

        assertRectCloseTo(Rect(100f, 40f, 40f, 13f), geometryOf(anchored(TextAnchor.START)))
        assertRectCloseTo(Rect(80f, 40f, 40f, 13f), geometryOf(anchored(TextAnchor.MIDDLE)))
        assertRectCloseTo(Rect(60f, 40f, 40f, 13f), geometryOf(anchored(TextAnchor.END)))
        assertRectCloseTo(Rect(60f, 40f, 40f, 13f), geometryOf(rightToLeft(TextAnchor.START)))
        assertRectCloseTo(Rect(100f, 40f, 40f, 13f), geometryOf(rightToLeft(TextAnchor.END)))
    }

    @Test
    fun `a line that begins with a y alone has its own anchor`() {
        val centred = TEN.copy(textAnchor = TextAnchor.MIDDLE)
        val second = SvgTextRun.Tspan(runs = persistentListOf(plain("ef")), y = 70f)
        val text = Build.text(x = 100f, y = 50f, runs = persistentListOf(plain("abcd"), second), style = centred)

        // "abcd" from 80 to 120, and "ef" around the pen, which stands at 140.
        assertRectCloseTo(Rect(80f, 40f, 70f, 33f), geometryOf(text))
    }

    @Test
    fun `the geometry box of vertical text goes down from the start and has the column in its middle`() {
        val vertical = TEN.copy(writingMode = WritingMode.VERTICAL_RL)

        assertRectCloseTo(Rect(93.5f, 50f, 13f, 40f), geometryOf(text("abcd", style = vertical)))
        // Each letter has a line of its own there, so spacing never takes the pen back.
        assertRectCloseTo(Rect(93.5f, 50f, 13f, 32.5f), geometryOf(text("abcd", style = vertical.copy(letterSpacing = -48f))))
    }

    @Test
    fun `the geometry box has the letter spacing between the letters and none after the last one`() {
        assertRectCloseTo(Rect(100f, 40f, 130f, 13f), geometryOf(text("abcd", style = TEN.copy(letterSpacing = 30f))))
    }

    @Test
    fun `the geometry box reaches back as far as negative spacing takes narrow letters`() {
        val spaced = TEN.copy(letterSpacing = -20f)

        assertRectCloseTo(Rect(100f - 4f * 17.5f, 40f, 80f, 13f), geometryOf(text("abcde", style = spaced)))
        assertRectCloseTo(Rect(100f, 40f, 97.5f, 13f), geometryOf(text("abcde", style = spaced.copy(direction = Direction.RTL))))
        assertRectCloseTo(Rect(100f - 2f * 43f, 40f, 106f, 13f), geometryOf(text("a b c", style = TEN.copy(wordSpacing = -48f))))
    }

    @Test
    fun `the geometry box follows a named baseline and a baseline shift`() {
        val hanging = text("abcd", style = TEN.copy(dominantBaseline = DominantBaseline.TEXT_BEFORE_EDGE))
        val central = text("abcd", style = TEN.copy(dominantBaseline = DominantBaseline.CENTRAL))
        val raised =
            SvgTextRun.Tspan(
                style = Style(baselineShift = BaselineShift.Length(4f)),
                runs = persistentListOf(SvgTextRun.Text("abcd")),
            )

        assertRectCloseTo(Rect(100f, 50f, 40f, 13f), geometryOf(hanging))
        assertRectCloseTo(Rect(100f, 43.5f, 40f, 13f), geometryOf(central))
        assertRectCloseTo(Rect(100f, 36f, 40f, 13f), geometryOf(lines(raised)))
    }

    @Test
    fun `the geometry box holds a letter that turns about its pen`() {
        val turned = text("a", rotate = 90f)
        val stretched = text("a", rotate = 90f, textLength = 130f, lengthAdjust = LengthAdjust.SPACING_AND_GLYPHS)

        assertRectCloseTo(Rect(97f, 50f, 13f, 10f), geometryOf(turned))
        assertRectCloseTo(Rect(97f, 50f, 13f, 130f), geometryOf(stretched))
    }

    @Test
    fun `a letter that turns after it was stretched stays inside the bounds`() {
        val stretched = text("a", rotate = 90f, textLength = 130f, lengthAdjust = LengthAdjust.SPACING_AND_GLYPHS)

        assertTrue(boundsOf(stretched).bottom >= 50f + 130f, "${boundsOf(stretched)}")
    }

    @Test
    fun `letters that walk back past the start stay inside the bounds`() {
        val spaced = boundsOf(text("abcde", style = TEN.copy(letterSpacing = -48f)))
        val words = boundsOf(text("a b c", style = TEN.copy(wordSpacing = -48f)))

        assertTrue(spaced.x <= 100f - 4f * 48f, "$spaced")
        assertTrue(words.x <= 100f - 2f * 48f, "$words")
    }

    @Test
    fun `a text length is exact and stands at its place on the line`() {
        for (adjust in LengthAdjust.entries) {
            val inTheMiddle = lines(plain("ab"), long("cd", 100f, adjust), plain("ef"))
            val twoInARow = lines(long("ab", 100f, adjust), long("cd", 50f, adjust))

            assertRectCloseTo(Rect(100f, 40f, 20f + 100f + 20f, 13f), geometryOf(inTheMiddle), label = "$adjust")
            assertRectCloseTo(Rect(100f, 40f, 100f + 50f, 13f), geometryOf(twoInARow), label = "$adjust")
            assertTrue(boundsOf(twoInARow).right >= 100f + 100f + 50f, "$adjust ${boundsOf(twoInARow)}")
        }
    }

    @Test
    fun `a text length on the last of ten lines leaves the box of the first nine alone`() {
        val nine = List(9) { line -> SvgTextRun.Tspan(x = 5000f, y = 20f * line, runs = persistentListOf(SvgTextRun.Text("abcd"))) }
        val last = SvgTextRun.Tspan(x = 0f, y = 200f, runs = persistentListOf(SvgTextRun.Text("abcd")))
        val natural = lines(*nine.toTypedArray(), last)
        val stretched = lines(*nine.toTypedArray(), last.copy(textLength = Length(1000f, LengthUnit.USER)))

        assertEquals(boundsOf(natural).right, boundsOf(stretched).right)
        assertEquals(5040f, geometryOf(stretched).right)
        assertRectCloseTo(geometryOf(natural), geometryOf(stretched))
    }

    @Test
    fun `text on a path counts how far dy moves it from the path`() {
        val away = SvgTextRun.Tspan(dy = 40f, runs = persistentListOf(SvgTextRun.Text("ab")))
        val back = away.copy(dy = -30f)
        val onPath = SvgTextRun.TextPath(href = "p", runs = persistentListOf(away, away, back))
        val next =
            SvgTextRun.TextPath(
                href = "p",
                runs = persistentListOf(SvgTextRun.Tspan(dy = 5f, runs = persistentListOf(SvgTextRun.Text("ab")))),
            )

        assertRectCloseTo(Rect(200f - 90f, 300f - 90f, 100f + 180f, 180f), geometryOf(lines(onPath)))
        assertRectCloseTo(Rect(200f - 15f, 300f - 15f, 100f + 30f, 30f), geometryOf(lines(next)))
        assertTrue(boundsOf(lines(onPath)).bottom >= 300f + 80f + 10f, "${boundsOf(lines(onPath))}")
    }

    @Test
    fun `text after a path goes on where the pen of the path text is`() {
        val onPath =
            SvgTextRun.TextPath(
                href = "p",
                runs = persistentListOf(SvgTextRun.Tspan(x = 700f, runs = persistentListOf(SvgTextRun.Text("ab")))),
            )

        assertEquals(740f, geometryOf(lines(onPath, plain("cd"))).right)
        assertTrue(boundsOf(lines(onPath, plain("cd"))).right >= 740f)
    }

    @Test
    fun `a clip path in bounding box units measures the geometry box of a text`() {
        assertRectCloseTo(LINK, geometryOf(text("link")))
    }

    @Test
    fun `a clip path in bounding box units measures the geometry box of a text in a group`() {
        val group = drawn(Build.g(persistentListOf(text("link")), style = Style(clipPath = ClipPathValue.Ref("c"))))

        assertRectCloseTo(LINK, unitBoxOf(asContainer(group).clip))
    }

    @Test
    fun `a mask and a filter measure the geometry box of a text`() {
        val around = Rect(96f, 38.7f, 1.2f * 40f, 1.2f * 13f)
        val masked = asContainer(drawn(text("link", style = TEN.copy(mask = MaskValue.Ref("m")))))
        val filtered = asContainer(drawn(text("link", style = TEN.copy(filter = FilterValue.Ref("f")))))

        assertRectCloseTo(around, masked.mask?.region.let(::assertNotNull))
        assertRectCloseTo(around, filtered.effect?.region.let(::assertNotNull))
    }

    @Test
    fun `the slot of a text and of the group around it has the geometry box`() {
        val text = drawn(text("link"))
        val group = drawn(Build.g(persistentListOf(text("link"))))

        assertRectCloseTo(LINK, slotBoxOf(text))
        assertRectCloseTo(LINK, slotBoxOf(group))
    }

    @Test
    fun `a text is hit inside its geometry box only`() {
        val text = drawn(text("link"))
        val hit = { x: Float, y: Float -> listOf(text).hitTest(Point(x, y)) }

        assertEquals(text.nodeId, hit(101f, 41f))
        assertEquals(text.nodeId, hit(139f, 52f))
        assertNull(hit(95f, 45f), "left of the start")
        assertNull(hit(120f, 35f), "above the letters")
        assertNull(hit(120f, 58f), "below the letters")
    }

    private fun boundsOf(text: SvgText): Rect = asTextLike(drawn(text)).localBounds

    /** The geometry box of [text], read from a clip path that is one bounding box large. */
    private fun geometryOf(text: SvgText): Rect =
        unitBoxOf(asTextLike(drawn(text.copy(style = text.style.copy(clipPath = ClipPathValue.Ref("c"))))).clip)

    private fun unitBoxOf(clip: ClipDefinition?): Rect =
        clip
            .let(::assertNotNull)
            .children
            .single()
            .ctm
            .apply(Rect(0f, 0f, 1f, 1f))

    private fun slotBoxOf(node: Renderable): Rect {
        val slot = NodeId.mint()
        val splice = SlotSplice(slot, SpliceAnchor.Replace(node.nodeId), order = 0, declarationIndex = 0, unclipped = false)
        return listOf(node).spliceSlots(listOf(splice)).elementBoxes[slot].let(::assertNotNull)
    }

    /** What [node] is drawn as, next to a filter "f", a mask "m", a clip path "c" and a path "p". */
    private fun drawn(node: SvgNode): Renderable {
        val definitions =
            persistentListOf(
                Build.filter(id = "f", primitives = persistentListOf(FilterPrimitive.GaussianBlur(stdDeviation = 1f))),
                Build.mask(persistentListOf(Build.rect(0f, 0f, 200f, 200f)), id = "m"),
                Build.clipPath(persistentListOf(Build.rect(0f, 0f, 1f, 1f)), id = "c", units = ClipPathUnits.OBJECT_BOUNDING_BOX),
                Build.defs(persistentListOf(Build.path(LINE, id = "p"))),
                node,
            )
        val root = VektorPipeline.renderTree(Build.document(Build.svg(viewBox = null, children = definitions))).single()
        return asContainer(root).children.single()
    }

    private fun text(
        content: String,
        style: Style = TEN,
        rotate: Float? = null,
        textLength: Float? = null,
        lengthAdjust: LengthAdjust = LengthAdjust.SPACING,
    ): SvgText =
        Build.text(
            x = 100f,
            y = 50f,
            runs = persistentListOf(SvgTextRun.Text(content)),
            style = style,
            rotate = listOfNotNull(rotate).toPersistentList(),
            textLength = textLength?.let { length -> Length(length, LengthUnit.USER) },
            lengthAdjust = lengthAdjust,
        )

    private fun lines(vararg runs: SvgTextRun): SvgText =
        Build.text(x = 100f, y = 50f, runs = runs.toList().toPersistentList(), style = TEN)

    private fun plain(content: String): SvgTextRun = SvgTextRun.Text(content)

    private fun long(
        content: String,
        length: Float,
        adjust: LengthAdjust,
    ): SvgTextRun =
        SvgTextRun.Tspan(
            runs = persistentListOf(SvgTextRun.Text(content)),
            textLength = Length(length, LengthUnit.USER),
            lengthAdjust = adjust,
        )
}

private val TEN: Style = Style(fontSize = 10f)

/** The geometry box of "link" at 100, 50. */
private val LINK: Rect = Rect(100f, 40f, 40f, 13f)

private val LINE: PathData = PathData(persistentListOf(PathCommand.MoveTo(200f, 300f), PathCommand.LineTo(300f, 300f)))
