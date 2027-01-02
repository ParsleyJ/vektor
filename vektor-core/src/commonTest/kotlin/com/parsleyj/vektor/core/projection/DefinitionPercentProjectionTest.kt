package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.model.GradientUnits
import com.parsleyj.vektor.document.model.MaskUnits
import com.parsleyj.vektor.document.model.NestedSvgViewport
import com.parsleyj.vektor.document.model.PatternUnits
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgLinearGradient
import com.parsleyj.vektor.document.model.SvgMask
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgStop
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.internal.domain.withStyleOf
import com.parsleyj.vektor.document.model.internal.domain.withViewport
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.document.style.MaskValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.move
import com.parsleyj.vektor.document.replace
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.projection.walk
import com.parsleyj.vektor.testsupport.nodeAs
import com.parsleyj.vektor.document.viewportG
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
                x = MASKED.x,
                y = MASKED.y,
                width = MASKED.width,
                height = MASKED.height,
                style = Style(mask = MaskValue.Ref(id = "m"), fill = Paint.Ref(id = "p"), stroke = Paint.Ref(id = "g")),
                id = "shape",
            )
        val contents = definitions + shape
        val place =
            nested(
                viewBox = Rect(x = 0f, y = 0f, width = 80f, height = 60f),
                content = listOf(element = Build.defs(children = persistentListOf(*contents.toTypedArray()))),
            )
        val doc = document(children = listOf(place, Build.use(href = "shape")))

        assertEquals(expected = halfOf(size = Size(width = 80f, height = 60f)), actual = measured(doc = doc))
    }

    @Test
    fun `moving definitions between nested viewports updates an incremental projection`() {
        val source = nested(viewBox = Rect(x = 0f, y = 0f, width = 80f, height = 60f), content = definitions)
        val frame =
            NestedSvgViewport(
                size = Size(width = 30f, height = 20f),
                viewBox = null,
                preserveAspectRatio = PreserveAspectRatio.DEFAULT,
                sizeAuthored = true,
            )
        val destination = Build.viewportG(children = persistentListOf(), viewport = frame, id = "destination")
        val doc = document(children = listOf(masked, source, destination))
        val target = destination.nodeId
        val edited =
            doc
                .move(nodeId = doc.nodeAs<SvgMask>(svgId = "m").nodeId, parentId = target, index = 0)
                .move(nodeId = doc.nodeAs<SvgPattern>(svgId = "p").nodeId, parentId = target, index = 1)
                .move(nodeId = doc.nodeAs<SvgLinearGradient>(svgId = "g").nodeId, parentId = target, index = 2)

        assertEdit(before = doc, after = edited, expected = frame.size)
    }

    /** @covers SVG11.7.10.05, SVG11.7.10.06, SVG11.14.4.04 */
    @Test
    fun `percentages measure the viewport around the definition`() {
        val viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)
        val places =
            mapOf(
                document(children = definitions + masked, viewBox = viewBox) to Size(width = 200f, height = 100f),
                document(
                    children = definitions + masked,
                    viewBox = null,
                    width = user(value = 300f),
                    height = user(value = 120f),
                ) to
                    Size(width = 300f, height = 120f),
                document(
                    children = definitions + masked,
                    viewBox = viewBox,
                    width = user(value = 300f),
                    height = user(value = 120f),
                ) to
                    Size(width = 200f, height = 100f),
                document(
                    children = listOf(element = nested(viewBox = Rect(x = 9f, y = 9f, width = 400f, height = 300f))),
                ) to
                    Size(width = 400f, height = 300f),
                document(children = listOf(element = nested(viewBox = null))) to Size(width = 50f, height = 40f),
            )
        for (place in places) {
            assertEquals(
                expected = halfOf(size = place.value),
                actual = measured(doc = place.key),
                message = "${place.value}",
            )
        }
    }

    @Test
    fun `a document size in em is measured with the font size of the root`() {
        val em = Length(value = 10f, unit = LengthUnit.EM)
        val root = document(children = definitions + masked, viewBox = null, width = em, height = em).root

        assertEquals(
            expected = halfOf(size = Size(width = 160f, height = 160f)),
            actual = measured(doc = Build.document(root = root)),
        )
        assertEquals(
            expected = halfOf(size = Size(width = 200f, height = 200f)),
            actual = measured(doc = Build.document(root = root.withStyleOf(style = Style(fontSize = 20f)))),
        )
    }

    @Test
    fun `percentages without a viewport fall back to the box of the element`() {
        val half = Length(value = 50f, unit = LengthUnit.PERCENT)

        assertEquals(
            expected = halfOf(size = MASKED_SIZE),
            actual =
                measured(
                    doc =
                        document(
                            children =
                                definitions + masked,
                            viewBox = null,
                        ),
                ),
        )
        assertEquals(
            expected = halfOf(size = MASKED_SIZE),
            actual =
                measured(
                    doc =
                        document(
                            children =
                                definitions + masked,
                            viewBox = null,
                            width = half,
                            height = half,
                        ),
                ),
        )
    }

    @Test
    fun `a symbol is no viewport and the order of symbol and use does not matter`() {
        val symbol =
            Build.symbol(
                children = persistentListOf(*definitions.toTypedArray(), masked),
                viewBox = Rect(x = 0f, y = 0f, width = 400f, height = 400f),
                id = "s",
            )
        val use = Build.use(href = "s", width = 100f, height = 100f)

        assertEquals(
            expected = halfOf(size = ROOT_SIZE),
            actual = measured(doc = document(children = listOf(symbol, use))),
            message = "use after symbol",
        )
        assertEquals(
            expected = halfOf(size = ROOT_SIZE),
            actual = measured(doc = document(children = listOf(use, symbol))),
            message = "use before symbol",
        )
    }

    @Test
    fun `every edit of what the percentages measure projects through the cache like a fresh projection`() {
        val doc = document(children = definitions + masked)
        val inNested =
            document(
                children =
                    listOf(
                        masked,
                        nested(viewBox = Rect(x = 0f, y = 0f, width = 400f, height = 400f), content = definitions),
                    ),
            )
        val outer = inNested.nodeAs<SvgG>(svgId = "nested")
        val wider = outer.viewport?.copy(viewBox = Rect(x = 0f, y = 0f, width = 800f, height = 600f))

        assertEdit(
            before = doc,
            after =
                doc.set(
                    id = doc.root.nodeId,
                    attr = SvgSvg.ViewBox,
                    value = Rect(x = 0f, y = 0f, width = 400f, height = 200f),
                ),
            expected = Size(width = 400f, height = 200f),
        )
        assertEdit(
            before = inNested,
            after = inNested.replace(nodeId = outer.nodeId, new = outer.withViewport(viewport = wider)),
            expected = Size(width = 800f, height = 600f),
        )
        assertEdit(
            before = inNested,
            after =
                inNested
                    .move(
                        nodeId = inNested.nodeAs<SvgMask>(svgId = "m").nodeId,
                        parentId = inNested.root.nodeId,
                        index = 2,
                    ).move(
                        nodeId = inNested.nodeAs<SvgPattern>(svgId = "p").nodeId,
                        parentId = inNested.root.nodeId,
                        index = 3,
                    ).move(
                        nodeId = inNested.nodeAs<SvgLinearGradient>(svgId = "g").nodeId,
                        parentId = inNested.root.nodeId,
                        index = 4,
                    ),
            expected = ROOT_SIZE,
        )
    }

    /** The two sizes have the same `hashCode` on the JVM, as many pairs of round sizes have. */
    @Test
    fun `an edit between two round sizes with the same hash projects like a fresh projection`() {
        val doc =
            document(
                children =
                    listOf(
                        masked,
                        nested(viewBox = Rect(x = 0f, y = 0f, width = 70f, height = 280f), content = definitions),
                    ),
            )
        val outer = doc.nodeAs<SvgG>(svgId = "nested")
        val other = outer.viewport?.copy(viewBox = Rect(x = 0f, y = 0f, width = 80f, height = 10f))

        assertEdit(
            before = doc,
            after = doc.replace(nodeId = outer.nodeId, new = outer.withViewport(viewport = other)),
            expected = Size(width = 80f, height = 10f),
        )
    }

    @Test
    fun `an edit of maskUnits keeps the percentages`() {
        val doc = document(children = definitions + masked)
        val mask = doc.nodeAs<SvgMask>(svgId = "m").nodeId
        val boxed = doc.set(id = mask, attr = SvgMask.Units, value = MaskUnits.OBJECT_BOUNDING_BOX)

        assertEquals(
            expected = Rect(x = MASKED.x, y = MASKED.y, width = 20f, height = 20f),
            actual = measured(doc = boxed).mask,
            message = "half of the box of the element",
        )
        assertEdit(
            before = boxed,
            after = boxed.set(id = mask, attr = SvgMask.Units, value = MaskUnits.USER_SPACE_ON_USE),
            expected = ROOT_SIZE,
        )
    }
}

private val MASKED = Rect(x = 10f, y = 10f, width = 40f, height = 40f)

private val MASKED_SIZE = Size(width = MASKED.width, height = MASKED.height)

private val ROOT_SIZE = Size(width = 200f, height = 100f)

private val STOPS =
    persistentListOf(
        SvgStop(offset = 0f),
        SvgStop(offset = 1f, stopColor = Color.Resolved(r = 1f, g = 1f, b = 1f, a = 1f)),
    )

/** The mask region, the pattern tile and the end of the gradient that a projection resolved. */
private data class Measured(
    val mask: Rect?,
    val tile: Rect,
    val gradientEnd: Point,
)

private fun halfOf(size: Size): Measured {
    val half = Rect(x = 0f, y = 0f, width = size.width / 2f, height = size.height / 2f)
    return Measured(mask = half, tile = half, gradientEnd = Point(x = half.width, y = half.height))
}

private fun user(value: Float): Length = Length(value = value, unit = LengthUnit.USER)

private val definitions: List<SvgNode>
    get() {
        val half = Length(value = 50f, unit = LengthUnit.PERCENT)
        val content = persistentListOf<SvgNode>(Build.rect(x = 0f, y = 0f, width = 500f, height = 500f))
        return listOf(
            Build.mask(
                children = content,
                id = "m",
                maskUnits = MaskUnits.USER_SPACE_ON_USE,
                x = user(value = 0f),
                y = user(value = 0f),
                width = half,
                height = half,
            ),
            Build.pattern(
                id = "p",
                tile = content,
                width = half,
                height = half,
                patternUnits = PatternUnits.USER_SPACE_ON_USE,
            ),
            Build.linearGradient(
                id = "g",
                stops = STOPS,
                x2 = half,
                y2 = half,
                gradientUnits = GradientUnits.USER_SPACE_ON_USE,
            ),
        )
    }

private val masked: SvgNode
    get() =
        Build.rect(
            x = MASKED.x,
            y = MASKED.y,
            width = MASKED.width,
            height = MASKED.height,
            style = Style(mask = MaskValue.Ref(id = "m"), fill = Paint.Ref(id = "p"), stroke = Paint.Ref(id = "g")),
        )

private fun nested(
    viewBox: Rect?,
    content: List<SvgNode> = definitions + masked,
): SvgNode =
    Build.viewportG(
        children =
            persistentListOf(
                Build.g(
                    children = persistentListOf(*content.toTypedArray()),
                    transform = Affine.scale(sx = 2f, sy = 2f),
                ),
            ),
        viewport =
            NestedSvgViewport(
                size = Size(width = 50f, height = 40f),
                viewBox = viewBox,
                preserveAspectRatio = PreserveAspectRatio.DEFAULT,
                sizeAuthored = true,
            ),
        id = "nested",
    )

private fun document(
    children: List<SvgNode>,
    viewBox: Rect? = Rect(x = 0f, y = 0f, width = ROOT_SIZE.width, height = ROOT_SIZE.height),
    width: Length? = null,
    height: Length? = null,
): SvgDocument =
    Build.document(
        root =
            Build.svg(
                viewBox = viewBox,
                children = persistentListOf(*children.toTypedArray()),
                width = width,
                height = height,
            ),
    )

private fun measured(doc: SvgDocument): Measured = measured(tree = VektorPipeline.renderTree(document = doc))

private fun measured(tree: List<Renderable>): Measured {
    val found = mutableListOf<Measured>()
    tree.walk(parentCtm = Affine.identity()) { node, _ ->
        when (node) {
            is Container -> {
                node.mask?.let { mask ->
                    val leaf = assertIs<PathLike>(value = node.children.single())
                    val gradient = assertIs<ResolvedPaint.Linear>(value = leaf.stroke?.paint)
                    found +=
                        Measured(
                            mask = mask.region,
                            tile = assertIs<ResolvedPaint.Pattern>(value = leaf.fill).tileRect,
                            gradientEnd = gradient.to,
                        )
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
    val projection = projectEdit(edit = ProjectionEdit(before = before, after = after))

    assertNotEquals(
        illegal = measured(tree = projection.before),
        actual = measured(tree = projection.reference),
        message = "the edit must change what is measured",
    )
    assertEquals(
        expected = halfOf(size = expected),
        actual = measured(tree = projection.reference),
        message = "without a cache",
    )
    assertEquals(
        expected = halfOf(size = expected),
        actual = measured(tree = projection.after),
        message = "through the cache",
    )
}
