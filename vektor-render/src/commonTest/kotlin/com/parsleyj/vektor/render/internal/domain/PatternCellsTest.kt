package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.MaskType
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.MaskSpec
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** A tile of 1,000 units that is over the area limit from about 2.9 pixels per unit. */
private val TILE = Rect(100f, 0f, 1_000f, 1_000f)

class PatternCellsTest {
    @Test
    fun thinRepeatedAxesUseBitmapButSingleCellCanDrawDirectly() {
        val wide = ResolvedPaint.Pattern(persistentListOf(), Rect(0f, 0f, 10_000f, 4f), Affine.identity(), alpha = 1f)
        val tall = ResolvedPaint.Pattern(persistentListOf(), Rect(0f, 0f, 4f, 10_000f), Affine.identity(), alpha = 1f)
        val device = Affine.identity()
        assertNull(largePatternCells(wide, Rect(0f, 0f, 96f, 16f), device))
        assertNull(largePatternCells(tall, Rect(0f, 0f, 16f, 96f), device))
        assertNotNull(largePatternCells(wide, Rect(0f, 0f, 96f, 4f), device))
        assertNotNull(largePatternCells(tall, Rect(0f, 0f, 4f, 96f), device))
    }

    @Test
    fun aTileWithinTheAreaLimitKeepsItsBitmap() {
        assertNull(largePatternCells(pattern(), bounds = TILE, deviceTransform = Affine.scale(2.8f, 2.8f)))
        assertNotNull(largePatternCells(pattern(), bounds = TILE, deviceTransform = Affine.scale(3f, 3f)))
    }

    @Test
    fun aShapeAsLargeAsTheTileHasOneCell() {
        assertCells(columns = 0..0, rows = 0..0, bounds = TILE)
        assertCells(columns = -1..0, rows = 0..1, bounds = Rect(50f, 990f, 100f, 100f))
        assertCells(columns = 3..3, rows = -2..-2, bounds = Rect(3_100f, -2_000f, 0f, 0f))
    }

    @Test
    fun cellsFollowTheTransformOfThePattern() {
        val turned = pattern(transform = Affine.rotate((PI / 2).toFloat()) * Affine.scale(2f, 1f))
        // The tile's x axis points down with two user units per pattern unit, and its y axis to the left.
        val cells =
            largePatternCells(
                turned,
                bounds = Rect(-1_500f, 250f, 1_000f, 100f),
                deviceTransform = Affine.scale(3f, 3f),
            ).let(::assertNotNull)

        assertEquals(0..0, cells.columns)
        assertEquals(0..1, cells.rows)
        assertEquals(2_000f, cells.tileWidth, .01f)
        assertEquals(1_000f, cells.tileHeight, .01f)
        val corner = cells.contentMatrix.apply(Point(2_000f, 1_000f))
        assertEquals(-1_000f, corner.x, .01f)
        assertEquals(2_200f, corner.y, .01f)
    }

    @Test
    fun muchToDrawInSeveralCellsKeepsTheBitmap() {
        assertCells(columns = 0..3, rows = 0..3, bounds = Rect(100f, 0f, 4_000f, 4_000f))
        assertNull(
            largePatternCells(pattern(), bounds = Rect(100f, 0f, 5_000f, 4_000f), deviceTransform = Affine.scale(3f, 3f)),
            "20 cells",
        )
        val many = List(600) { group() }.toTypedArray()
        assertNotNull(
            largePatternCells(pattern(*many), bounds = Rect(100f, 0f, 2_000f, 4_000f), deviceTransform = Affine.scale(3f, 3f)),
            "4,800 nodes",
        )
        assertNull(
            largePatternCells(pattern(*many), bounds = Rect(100f, 0f, 3_000f, 3_000f), deviceTransform = Affine.scale(3f, 3f)),
            "5,400 nodes",
        )
    }

    @Test
    fun aMaskInTheTileIsDrawnForOneCellOnly() {
        val mask = MaskSpec(content = persistentListOf(), region = TILE, maskType = MaskType.LUMINANCE)
        val masked = pattern(group(children = listOf(group(mask = mask))))

        assertNotNull(largePatternCells(masked, bounds = TILE, deviceTransform = Affine.scale(3f, 3f)))
        assertNull(largePatternCells(masked, bounds = Rect(100f, 0f, 1_001f, 10f), deviceTransform = Affine.scale(3f, 3f)))
    }

    @Test
    fun aTextWithAPatternInTheTileIsDrawnForOneCellOnly() {
        val size = Length(2f, LengthUnit.USER)
        val empty = persistentListOf<SvgNode>(Build.g(children = persistentListOf()))
        val defs = Build.defs(children = persistentListOf(Build.pattern(id = "p", tile = empty, width = size, height = size)))
        val text = Build.text(runs = persistentListOf(SvgTextRun.Text("a")), style = Style(stroke = Paint.Ref("p")))
        val tree = VektorPipeline.renderTree(Build.document(Build.svg(viewBox = null, children = persistentListOf(defs, text))))
        val tile = pattern(*tree.toTypedArray())

        assertNotNull(largePatternCells(tile, bounds = TILE, deviceTransform = Affine.scale(3f, 3f)))
        assertNull(largePatternCells(tile, bounds = Rect(100f, 0f, 1_001f, 10f), deviceTransform = Affine.scale(3f, 3f)))
    }

    @Test
    fun numbersWithoutAPlaceKeepTheBitmap() {
        for (bounds in listOf(Rect(Float.NaN, 0f, 10f, 10f), Rect(-3e38f, 0f, Float.POSITIVE_INFINITY, 10f))) {
            assertNull(largePatternCells(pattern(), bounds = bounds, deviceTransform = Affine.scale(3f, 3f)), "$bounds")
        }
        assertNull(largePatternCells(pattern(transform = Affine.scale(1f, 0f)), bounds = TILE, deviceTransform = Affine.scale(3f, 3f)))
    }

    @Test
    fun aLargeTileInTinyUserUnitsHasCellsToo() {
        val tiny = ResolvedPaint.Pattern(persistentListOf(), Rect(0f, 0f, 1e-4f, 1e-4f), Affine.identity(), alpha = 1f)
        val cells =
            largePatternCells(
                tiny,
                bounds = Rect(0f, 0f, 1e-4f, 1e-4f),
                deviceTransform = Affine.scale(1e8f, 1e8f),
            ).let(::assertNotNull)
        assertEquals(0..0, cells.columns)
        assertEquals(0..0, cells.rows)
    }
}

private fun assertCells(
    columns: IntRange,
    rows: IntRange,
    bounds: Rect,
) {
    val cells = largePatternCells(pattern(), bounds = bounds, deviceTransform = Affine.scale(3f, 3f)).let(::assertNotNull)
    assertEquals(columns, cells.columns, "columns of $bounds")
    assertEquals(rows, cells.rows, "rows of $bounds")
}

private fun pattern(
    vararg content: Renderable,
    transform: Affine = Affine.identity(),
): ResolvedPaint.Pattern = ResolvedPaint.Pattern(content.toList().toPersistentList(), TILE, transform, alpha = 1f)

private fun group(
    children: List<Renderable> = emptyList(),
    mask: MaskSpec? = null,
): Container = Container(NodeId.mint(), Affine.identity(), children.toPersistentList(), TILE, mask = mask)
