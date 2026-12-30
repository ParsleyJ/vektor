package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.model.GradientUnits
import com.parsleyj.vektor.core.model.MaskUnits
import com.parsleyj.vektor.core.model.NestedSvgViewport
import com.parsleyj.vektor.core.model.PatternUnits
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgMask
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgStop
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.style.MaskValue
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.move
import com.parsleyj.vektor.replace
import com.parsleyj.vektor.set
import com.parsleyj.vektor.testsupport.nodeAs
import com.parsleyj.vektor.viewportG
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals

/**
 * What the percentages of a user-space `<mask>` region, `<pattern>` tile and
 * gradient measure: the viewport the definition stands in, also after an edit.
 *
 * The mask region and the pattern tile of every document are half of that
 * viewport in both directions, and the gradient ends in its middle.
 */
class DefinitionPercentProjectionTest {
    @Test
    fun `use of a shape under a nested viewport resolves its paints at their definitions`() {
        val shape =
            Build.rect(
                MASKED.x,
                MASKED.y,
                MASKED.width,
                MASKED.height,
                style = Style(mask = MaskValue.Ref("m"), fill = Paint.Ref("p"), stroke = Paint.Ref("g")),
                id = "shape",
            )
        val contents = definitions + shape
        val place = nested(Rect(0f, 0f, 80f, 60f), listOf(Build.defs(persistentListOf(*contents.toTypedArray()))))
        val doc = document(listOf(place, Build.use(href = "shape")))

        assertEquals(halfOf(Size(80f, 60f)), measured(doc))
    }

    @Test
    fun `moving definitions between nested viewports updates an incremental projection`() {
        val source = nested(Rect(0f, 0f, 80f, 60f), definitions)
        val frame = NestedSvgViewport(Size(30f, 20f), null, PreserveAspectRatio.DEFAULT, sizeAuthored = true)
        val destination = Build.viewportG(persistentListOf(), frame, id = "destination")
        val doc = document(listOf(masked, source, destination))
        val target = destination.nodeId
        val edited =
            doc
                .move(doc.nodeAs<SvgMask>("m").nodeId, target, 0)
                .move(doc.nodeAs<SvgPattern>("p").nodeId, target, 1)
                .move(doc.nodeAs<SvgLinearGradient>("g").nodeId, target, 2)

        assertEdit(doc, edited, frame.size)
    }

    /** @covers SVG11.7.10.05, SVG11.7.10.06, SVG11.14.4.04 */
    @Test
    fun `percentages measure the viewport around the definition`() {
        val viewBox = Rect(0f, 0f, 200f, 100f)
        val places =
            mapOf(
                document(definitions + masked, viewBox = viewBox) to Size(200f, 100f),
                document(definitions + masked, viewBox = null, width = user(300f), height = user(120f)) to Size(300f, 120f),
                document(definitions + masked, viewBox = viewBox, width = user(300f), height = user(120f)) to Size(200f, 100f),
                document(listOf(nested(viewBox = Rect(9f, 9f, 400f, 300f)))) to Size(400f, 300f),
                document(listOf(nested(viewBox = null))) to Size(50f, 40f),
            )
        for (place in places) {
            assertEquals(halfOf(place.value), measured(place.key), "${place.value}")
        }
    }

    @Test
    fun `a document size in em is measured with the font size of the root`() {
        val em = Length(10f, LengthUnit.EM)
        val root = document(definitions + masked, viewBox = null, width = em, height = em).root

        assertEquals(halfOf(Size(160f, 160f)), measured(Build.document(root)))
        assertEquals(halfOf(Size(200f, 200f)), measured(Build.document(root.copy(style = Style(fontSize = 20f)))))
    }

    @Test
    fun `percentages without a viewport fall back to the box of the element`() {
        val half = Length(50f, LengthUnit.PERCENT)

        assertEquals(halfOf(MASKED_SIZE), measured(document(definitions + masked, viewBox = null)))
        assertEquals(halfOf(MASKED_SIZE), measured(document(definitions + masked, viewBox = null, width = half, height = half)))
    }

    @Test
    fun `a symbol is no viewport and the order of symbol and use does not matter`() {
        val symbol = Build.symbol(persistentListOf(*definitions.toTypedArray(), masked), viewBox = Rect(0f, 0f, 400f, 400f), id = "s")
        val use = Build.use(href = "s", width = 100f, height = 100f)

        assertEquals(halfOf(ROOT_SIZE), measured(document(listOf(symbol, use))), "use after symbol")
        assertEquals(halfOf(ROOT_SIZE), measured(document(listOf(use, symbol))), "use before symbol")
    }

    @Test
    fun `every edit of what the percentages measure projects through the cache like a fresh projection`() {
        val doc = document(definitions + masked)
        val inNested = document(listOf(masked, nested(viewBox = Rect(0f, 0f, 400f, 400f), content = definitions)))
        val outer = inNested.nodeAs<SvgG>("nested")
        val wider = outer.viewport?.copy(viewBox = Rect(0f, 0f, 800f, 600f))

        assertEdit(doc, doc.set(doc.root.nodeId, SvgSvg.ViewBox, Rect(0f, 0f, 400f, 200f)), Size(400f, 200f))
        assertEdit(inNested, inNested.replace(outer.nodeId, outer.copy(viewport = wider)), Size(800f, 600f))
        assertEdit(
            inNested,
            inNested
                .move(inNested.nodeAs<SvgMask>("m").nodeId, inNested.root.nodeId, 2)
                .move(inNested.nodeAs<SvgPattern>("p").nodeId, inNested.root.nodeId, 3)
                .move(inNested.nodeAs<SvgLinearGradient>("g").nodeId, inNested.root.nodeId, 4),
            ROOT_SIZE,
        )
    }

    /** The two sizes have the same `hashCode` on the JVM, as many pairs of round sizes have. */
    @Test
    fun `an edit between two round sizes with the same hash projects like a fresh projection`() {
        val doc = document(listOf(masked, nested(viewBox = Rect(0f, 0f, 70f, 280f), content = definitions)))
        val outer = doc.nodeAs<SvgG>("nested")
        val other = outer.viewport?.copy(viewBox = Rect(0f, 0f, 80f, 10f))

        assertEdit(doc, doc.replace(outer.nodeId, outer.copy(viewport = other)), Size(80f, 10f))
    }

    @Test
    fun `an edit of maskUnits keeps the percentages`() {
        val doc = document(definitions + masked)
        val mask = doc.nodeAs<SvgMask>("m").nodeId
        val boxed = doc.set(mask, SvgMask.Units, MaskUnits.OBJECT_BOUNDING_BOX)

        assertEquals(Rect(MASKED.x, MASKED.y, 20f, 20f), measured(boxed).mask, "half of the box of the element")
        assertEdit(boxed, boxed.set(mask, SvgMask.Units, MaskUnits.USER_SPACE_ON_USE), ROOT_SIZE)
    }
}

private val MASKED = Rect(10f, 10f, 40f, 40f)

private val MASKED_SIZE = Size(MASKED.width, MASKED.height)

private val ROOT_SIZE = Size(200f, 100f)

private val STOPS = persistentListOf(SvgStop(0f), SvgStop(1f, Color.Resolved(1f, 1f, 1f, 1f)))

/** The mask region, the pattern tile and the end of the gradient that a projection resolved. */
private data class Measured(
    val mask: Rect?,
    val tile: Rect,
    val gradientEnd: Point,
)

private fun halfOf(size: Size): Measured {
    val half = Rect(0f, 0f, size.width / 2f, size.height / 2f)
    return Measured(half, half, Point(half.width, half.height))
}

private fun user(value: Float): Length = Length(value, LengthUnit.USER)

private val definitions: List<SvgNode>
    get() {
        val half = Length(50f, LengthUnit.PERCENT)
        val content = persistentListOf<SvgNode>(Build.rect(0f, 0f, 500f, 500f))
        return listOf(
            Build.mask(
                content,
                id = "m",
                maskUnits = MaskUnits.USER_SPACE_ON_USE,
                x = user(0f),
                y = user(0f),
                width = half,
                height = half,
            ),
            Build.pattern("p", content, width = half, height = half, patternUnits = PatternUnits.USER_SPACE_ON_USE),
            Build.linearGradient("g", stops = STOPS, x2 = half, y2 = half, gradientUnits = GradientUnits.USER_SPACE_ON_USE),
        )
    }

private val masked: SvgNode
    get() =
        Build.rect(
            MASKED.x,
            MASKED.y,
            MASKED.width,
            MASKED.height,
            style = Style(mask = MaskValue.Ref("m"), fill = Paint.Ref("p"), stroke = Paint.Ref("g")),
        )

private fun nested(
    viewBox: Rect?,
    content: List<SvgNode> = definitions + masked,
): SvgNode =
    Build.viewportG(
        persistentListOf(Build.g(persistentListOf(*content.toTypedArray()), transform = Affine.scale(2f, 2f))),
        NestedSvgViewport(Size(50f, 40f), viewBox, PreserveAspectRatio.DEFAULT, sizeAuthored = true),
        id = "nested",
    )

private fun document(
    children: List<SvgNode>,
    viewBox: Rect? = Rect(0f, 0f, ROOT_SIZE.width, ROOT_SIZE.height),
    width: Length? = null,
    height: Length? = null,
): SvgDocument = Build.document(Build.svg(viewBox, persistentListOf(*children.toTypedArray()), width = width, height = height))

private fun measured(doc: SvgDocument): Measured = measured(VektorPipeline.renderTree(doc))

private fun measured(tree: List<Renderable>): Measured {
    val found = mutableListOf<Measured>()
    tree.walk(Affine.identity()) { node, _ ->
        when (node) {
            is Container -> {
                node.mask?.let { mask ->
                    val leaf = assertIs<PathLike>(node.children.single())
                    val gradient = assertIs<ResolvedPaint.Linear>(leaf.stroke?.paint)
                    found += Measured(mask.region, assertIs<ResolvedPaint.Pattern>(leaf.fill).tileRect, gradient.to)
                }
            }

            is PathLike,
            is ImageLike,
            is TextLike,
            is SlotMarker,
            -> {
                Unit
            }
        }
    }
    return found.single()
}

/** [after] measures [expected], through the cache of [before] as well as without a cache. */
private fun assertEdit(
    before: SvgDocument,
    after: SvgDocument,
    expected: Size,
) {
    val projection = projectEdit(ProjectionEdit(before, after))

    assertNotEquals(measured(projection.before), measured(projection.reference), "the edit must change what is measured")
    assertEquals(halfOf(expected), measured(projection.reference), "without a cache")
    assertEquals(halfOf(expected), measured(projection.after), "through the cache")
}
