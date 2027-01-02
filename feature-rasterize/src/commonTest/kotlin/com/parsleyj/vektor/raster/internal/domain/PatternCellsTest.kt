package com.parsleyj.vektor.raster.internal.domain

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.MaskType
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.infra.draw.assembly.largePatternCells
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.MaskSpec
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** A tile of 1,000 units that is over the area limit from about 2.9 pixels per unit. */
private val TILE = Rect(x = 100f, y = 0f, width = 1_000f, height = 1_000f)

class PatternCellsTest {
    @Test
    fun thinRepeatedAxesUseBitmapButSingleCellCanDrawDirectly() {
        val wide =
            ResolvedPaint.Pattern(
                tile = persistentListOf(),
                tileRect = Rect(x = 0f, y = 0f, width = 10_000f, height = 4f),
                transform = Affine.identity(),
                alpha = 1f,
            )
        val tall =
            ResolvedPaint.Pattern(
                tile = persistentListOf(),
                tileRect = Rect(x = 0f, y = 0f, width = 4f, height = 10_000f),
                transform = Affine.identity(),
                alpha = 1f,
            )
        val device = Affine.identity()
        assertNull(
            actual =
                largePatternCells(
                    pattern = wide,
                    bounds = Rect(x = 0f, y = 0f, width = 96f, height = 16f),
                    deviceTransform = device,
                ),
        )
        assertNull(
            actual =
                largePatternCells(
                    pattern = tall,
                    bounds = Rect(x = 0f, y = 0f, width = 16f, height = 96f),
                    deviceTransform = device,
                ),
        )
        assertNotNull(
            actual =
                largePatternCells(
                    pattern = wide,
                    bounds = Rect(x = 0f, y = 0f, width = 96f, height = 4f),
                    deviceTransform = device,
                ),
        )
        assertNotNull(
            actual =
                largePatternCells(
                    pattern = tall,
                    bounds = Rect(x = 0f, y = 0f, width = 4f, height = 96f),
                    deviceTransform = device,
                ),
        )
    }

    @Test
    fun aTileWithinTheAreaLimitKeepsItsBitmap() {
        assertNull(
            actual =
                largePatternCells(
                    pattern = pattern(),
                    bounds = TILE,
                    deviceTransform = Affine.scale(sx = 2.8f, sy = 2.8f),
                ),
        )
        assertNotNull(
            actual =
                largePatternCells(
                    pattern = pattern(),
                    bounds = TILE,
                    deviceTransform = Affine.scale(sx = 3f, sy = 3f),
                ),
        )
    }

    @Test
    fun aShapeAsLargeAsTheTileHasOneCell() {
        assertCells(columns = 0..0, rows = 0..0, bounds = TILE)
        assertCells(columns = -1..0, rows = 0..1, bounds = Rect(x = 50f, y = 990f, width = 100f, height = 100f))
        assertCells(columns = 3..3, rows = -2..-2, bounds = Rect(x = 3_100f, y = -2_000f, width = 0f, height = 0f))
    }

    @Test
    fun cellsFollowTheTransformOfThePattern() {
        val turned = pattern(transform = Affine.rotate(radians = (PI / 2).toFloat()) * Affine.scale(sx = 2f, sy = 1f))
        // The tile's x axis points down with two user units per pattern unit, and its y axis to the left.
        val cells =
            largePatternCells(
                pattern = turned,
                bounds = Rect(x = -1_500f, y = 250f, width = 1_000f, height = 100f),
                deviceTransform = Affine.scale(sx = 3f, sy = 3f),
            ).let(block = ::assertNotNull)

        assertEquals(expected = 0..0, actual = cells.columns)
        assertEquals(expected = 0..1, actual = cells.rows)
        assertEquals(expected = 2_000f, actual = cells.tileWidth, absoluteTolerance = .01f)
        assertEquals(expected = 1_000f, actual = cells.tileHeight, absoluteTolerance = .01f)
        val corner = cells.contentMatrix.apply(p = Point(x = 2_000f, y = 1_000f))
        assertEquals(expected = -1_000f, actual = corner.x, absoluteTolerance = .01f)
        assertEquals(expected = 2_200f, actual = corner.y, absoluteTolerance = .01f)
    }

    @Test
    fun muchToDrawInSeveralCellsKeepsTheBitmap() {
        assertCells(columns = 0..3, rows = 0..3, bounds = Rect(x = 100f, y = 0f, width = 4_000f, height = 4_000f))
        assertNull(
            actual =
                largePatternCells(
                    pattern = pattern(),
                    bounds = Rect(x = 100f, y = 0f, width = 5_000f, height = 4_000f),
                    deviceTransform = Affine.scale(sx = 3f, sy = 3f),
                ),
            message = "20 cells",
        )
        val many = List(size = 600) { group() }.toTypedArray()
        assertNotNull(
            actual =
                largePatternCells(
                    pattern = pattern(*many),
                    bounds = Rect(x = 100f, y = 0f, width = 2_000f, height = 4_000f),
                    deviceTransform = Affine.scale(sx = 3f, sy = 3f),
                ),
            message = "4,800 nodes",
        )
        assertNull(
            actual =
                largePatternCells(
                    pattern = pattern(*many),
                    bounds = Rect(x = 100f, y = 0f, width = 3_000f, height = 3_000f),
                    deviceTransform = Affine.scale(sx = 3f, sy = 3f),
                ),
            message = "5,400 nodes",
        )
    }

    @Test
    fun aMaskInTheTileIsDrawnForOneCellOnly() {
        val mask = MaskSpec(content = persistentListOf(), region = TILE, maskType = MaskType.LUMINANCE)
        val masked = pattern(group(children = listOf(element = group(mask = mask))))

        assertNotNull(
            actual =
                largePatternCells(
                    pattern = masked,
                    bounds = TILE,
                    deviceTransform = Affine.scale(sx = 3f, sy = 3f),
                ),
        )
        assertNull(
            actual =
                largePatternCells(
                    pattern = masked,
                    bounds = Rect(x = 100f, y = 0f, width = 1_001f, height = 10f),
                    deviceTransform = Affine.scale(sx = 3f, sy = 3f),
                ),
        )
    }

    @Test
    fun aTextWithAPatternInTheTileIsDrawnForOneCellOnly() {
        val size = Length(value = 2f, unit = LengthUnit.USER)
        val empty = persistentListOf<SvgNode>(Build.g(children = persistentListOf()))
        val defs =
            Build.defs(
                children = persistentListOf(Build.pattern(id = "p", tile = empty, width = size, height = size)),
            )
        val text =
            Build.text(
                runs = persistentListOf(SvgTextRun.Text(content = "a")),
                style = Style(stroke = Paint.Ref(id = "p")),
            )
        val tree =
            ProjectAssembly.pipeline().renderTree(
                document = Build.document(root = Build.svg(viewBox = null, children = persistentListOf(defs, text))),
            )
        val tile = pattern(*tree.toTypedArray())

        assertNotNull(
            actual = largePatternCells(pattern = tile, bounds = TILE, deviceTransform = Affine.scale(sx = 3f, sy = 3f)),
        )
        assertNull(
            actual =
                largePatternCells(
                    pattern = tile,
                    bounds = Rect(x = 100f, y = 0f, width = 1_001f, height = 10f),
                    deviceTransform = Affine.scale(sx = 3f, sy = 3f),
                ),
        )
    }

    @Test
    fun numbersWithoutAPlaceKeepTheBitmap() {
        for (bounds in listOf(
            Rect(x = Float.NaN, y = 0f, width = 10f, height = 10f),
            Rect(x = -3e38f, y = 0f, width = Float.POSITIVE_INFINITY, height = 10f),
        )) {
            assertNull(
                actual =
                    largePatternCells(
                        pattern = pattern(),
                        bounds = bounds,
                        deviceTransform = Affine.scale(sx = 3f, sy = 3f),
                    ),
                message = "$bounds",
            )
        }
        assertNull(
            actual =
                largePatternCells(
                    pattern = pattern(transform = Affine.scale(sx = 1f, sy = 0f)),
                    bounds = TILE,
                    deviceTransform = Affine.scale(sx = 3f, sy = 3f),
                ),
        )
    }

    @Test
    fun aLargeTileInTinyUserUnitsHasCellsToo() {
        val tiny =
            ResolvedPaint.Pattern(
                tile = persistentListOf(),
                tileRect = Rect(x = 0f, y = 0f, width = 1e-4f, height = 1e-4f),
                transform = Affine.identity(),
                alpha = 1f,
            )
        val cells =
            largePatternCells(
                pattern = tiny,
                bounds = Rect(x = 0f, y = 0f, width = 1e-4f, height = 1e-4f),
                deviceTransform = Affine.scale(sx = 1e8f, sy = 1e8f),
            ).let(block = ::assertNotNull)
        assertEquals(expected = 0..0, actual = cells.columns)
        assertEquals(expected = 0..0, actual = cells.rows)
    }
}

private fun assertCells(
    columns: IntRange,
    rows: IntRange,
    bounds: Rect,
) {
    val cells =
        largePatternCells(
            pattern = pattern(),
            bounds = bounds,
            deviceTransform = Affine.scale(sx = 3f, sy = 3f),
        ).let(block = ::assertNotNull)
    assertEquals(expected = columns, actual = cells.columns, message = "columns of $bounds")
    assertEquals(expected = rows, actual = cells.rows, message = "rows of $bounds")
}

private fun pattern(
    vararg content: Renderable,
    transform: Affine = Affine.identity(),
): ResolvedPaint.Pattern =
    ResolvedPaint.Pattern(
        tile = content.toList().toPersistentList(),
        tileRect = TILE,
        transform = transform,
        alpha = 1f,
    )

private fun group(
    children: List<Renderable> = emptyList(),
    mask: MaskSpec? = null,
): Container =
    Container(
        nodeId = NodeId.mint(),
        ctm = Affine.identity(),
        children = children.toPersistentList(),
        bounds = TILE,
        mask = mask,
    )
