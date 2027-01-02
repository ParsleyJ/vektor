package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.Path
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.scene.projection.ClipChild
import com.parsleyj.vektor.scene.projection.ClipDefinition
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.render.internal.outbound.PathTranslator
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Characterization tests for [PathTranslator.buildClipRegion] — the
 * pure construction of a Compose [Path] from a [ClipDefinition]. These
 * PIN the function's CURRENT geometry contract via [Path.getBounds],
 * which is a JVM-resident call (NO Skiko canvas, NO rasterization), so
 * these are the cheap pure-function complement to the headless pixel
 * clip coverage in `headless/ClipRenderTest`.
 *
 * Contract pinned:
 * - each child's path is mapped through its [ClipChild.ctm];
 * - multiple children compose by UNION;
 * - a child's chained [ClipChild.intersect] intersects that child in its
 *   local space, and the result is then mapped through its ctm;
 * - the definition's chained [ClipDefinition.intersect] intersects the
 *   whole region;
 * - empty `children` returns a non-null empty [Path] (clips everything).
 *
 * `fillRule` (NonZero vs EvenOdd) is NOT distinguishable from
 * `getBounds()` — both winding rules yield identical outer bounds — so
 * the fillRule case asserts only that both rules are accepted and
 * plumbed without throwing, producing identical (non-empty) bounds.
 * Winding-rule pixel behaviour is covered elsewhere (headless suite).
 *
 * No production change accompanies these tests.
 */
class ClipRegionTest {
    @Test
    fun `single child under identity ctm yields its rect bounds`() {
        val def =
            ClipDefinition(
                children =
                    persistentListOf(
                        rectChild(x = 0f, y = 0f, width = 10f, height = 10f, ctm = Affine.identity()),
                    ),
            )

        val region = PathTranslator().buildClipRegion(definition = def)

        assertFalse(actual = region.getBounds().isEmpty, message = "single-child region should be non-empty")
        assertBounds(path = region, left = 0f, top = 0f, right = 10f, bottom = 10f)
    }

    @Test
    fun `two children compose by union`() {
        // Two disjoint 10x10 squares: [0,10]x[0,10] and [20,30]x[0,10].
        val def =
            ClipDefinition(
                children =
                    persistentListOf(
                        rectChild(x = 0f, y = 0f, width = 10f, height = 10f, ctm = Affine.identity()),
                        rectChild(x = 20f, y = 0f, width = 10f, height = 10f, ctm = Affine.identity()),
                    ),
            )

        val region = PathTranslator().buildClipRegion(definition = def)

        // Union bounds span both squares.
        assertBounds(path = region, left = 0f, top = 0f, right = 30f, bottom = 10f)
    }

    @Test
    fun `child chained intersect clips the child to the overlap`() {
        // Child rect [0,20]x[0,20] intersected with [10,30]x[10,30]
        // → overlap [10,20]x[10,20].
        val def =
            ClipDefinition(
                children =
                    persistentListOf(
                        rectChild(
                            x = 0f,
                            y = 0f,
                            width = 20f,
                            height = 20f,
                            ctm = Affine.identity(),
                            intersect =
                                ClipDefinition(
                                    children =
                                        persistentListOf(
                                            rectChild(
                                                x = 10f,
                                                y = 10f,
                                                width = 20f,
                                                height = 20f,
                                                ctm = Affine.identity(),
                                            ),
                                        ),
                                ),
                        ),
                    ),
            )

        val region = PathTranslator().buildClipRegion(definition = def)

        assertBounds(path = region, left = 10f, top = 10f, right = 20f, bottom = 20f)
    }

    @Test
    fun `child chained intersect is mapped through the child ctm`() {
        // Child rect [0,20]x[0,20] in its local space, with a chained clip
        // [0,10]x[0,10] ALSO in the child's local space (the ClipChild
        // contract: intersect lives where path does). Under translate(10,10)
        // the overlap [0,10]^2 lands at [10,20]x[10,20]. Intersecting the
        // ctm-mapped child against the untransformed chain would be empty.
        val def =
            ClipDefinition(
                children =
                    persistentListOf(
                        rectChild(
                            x = 0f,
                            y = 0f,
                            width = 20f,
                            height = 20f,
                            ctm = Affine.translate(tx = 10f, ty = 10f),
                            intersect =
                                ClipDefinition(
                                    children =
                                        persistentListOf(
                                            rectChild(
                                                x = 0f,
                                                y = 0f,
                                                width = 10f,
                                                height = 10f,
                                                ctm = Affine.identity(),
                                            ),
                                        ),
                                ),
                        ),
                    ),
            )

        val region = PathTranslator().buildClipRegion(definition = def)

        assertBounds(path = region, left = 10f, top = 10f, right = 20f, bottom = 20f)
    }

    @Test
    fun `definition chained intersect clips the whole region`() {
        // Full rect [0,40]x[0,40] intersected with band [0,40]x[10,20]
        // → [0,40]x[10,20].
        val def =
            ClipDefinition(
                children =
                    persistentListOf(
                        rectChild(x = 0f, y = 0f, width = 40f, height = 40f, ctm = Affine.identity()),
                    ),
                intersect =
                    ClipDefinition(
                        children =
                            persistentListOf(
                                rectChild(x = 0f, y = 10f, width = 40f, height = 10f, ctm = Affine.identity()),
                            ),
                    ),
            )

        val region = PathTranslator().buildClipRegion(definition = def)

        assertBounds(path = region, left = 0f, top = 10f, right = 40f, bottom = 20f)
    }

    @Test
    fun `objectBoundingBox-style ctm is applied to each child`() {
        // Unit rect [0,1]x[0,1] under translate(16,16) * scale(32,32)
        // maps (0,0)->(16,16) and (1,1)->(48,48) → [16,48]x[16,48].
        val ctm = Affine.translate(tx = 16f, ty = 16f) * Affine.scale(sx = 32f, sy = 32f)
        val def =
            ClipDefinition(
                children =
                    persistentListOf(
                        rectChild(x = 0f, y = 0f, width = 1f, height = 1f, ctm = ctm),
                    ),
            )

        val region = PathTranslator().buildClipRegion(definition = def)

        assertBounds(path = region, left = 16f, top = 16f, right = 48f, bottom = 48f)
    }

    @Test
    fun `fillRule is plumbed - EvenOdd and NonZero share outer bounds`() {
        // One path containing two nested rects: outer [0,40], inner [10,30].
        // getBounds() cannot distinguish winding rules (both report the
        // outer box), so we only assert both rules are accepted and yield
        // identical non-empty outer bounds.
        val nestedPath =
            PathData(
                commands =
                    persistentListOf(
                        PathCommand.MoveTo(x = 0f, y = 0f),
                        PathCommand.LineTo(x = 40f, y = 0f),
                        PathCommand.LineTo(x = 40f, y = 40f),
                        PathCommand.LineTo(x = 0f, y = 40f),
                        PathCommand.Close,
                        PathCommand.MoveTo(x = 10f, y = 10f),
                        PathCommand.LineTo(x = 30f, y = 10f),
                        PathCommand.LineTo(x = 30f, y = 30f),
                        PathCommand.LineTo(x = 10f, y = 30f),
                        PathCommand.Close,
                    ),
            )

        val evenOdd =
            PathTranslator().buildClipRegion(
                definition =
                    ClipDefinition(
                        children =
                            persistentListOf(
                                ClipChild(path = nestedPath, ctm = Affine.identity(), fillRule = FillRule.EvenOdd),
                            ),
                    ),
            )
        val nonZero =
            PathTranslator().buildClipRegion(
                definition =
                    ClipDefinition(
                        children =
                            persistentListOf(
                                ClipChild(path = nestedPath, ctm = Affine.identity(), fillRule = FillRule.NonZero),
                            ),
                    ),
            )

        assertFalse(actual = evenOdd.getBounds().isEmpty, message = "EvenOdd region should be non-empty")
        assertFalse(actual = nonZero.getBounds().isEmpty, message = "NonZero region should be non-empty")
        // Outer bounds identical regardless of winding rule.
        assertBounds(path = evenOdd, left = 0f, top = 0f, right = 40f, bottom = 40f)
        assertBounds(path = nonZero, left = 0f, top = 0f, right = 40f, bottom = 40f)
        assertEquals(
            expected = nonZero.getBounds(),
            actual = evenOdd.getBounds(),
            message = "winding rule must not affect outer bounds",
        )
    }

    @Test
    fun `empty children returns a non-null empty path`() {
        val def = ClipDefinition(children = persistentListOf())

        val region = PathTranslator().buildClipRegion(definition = def).let(block = ::assertNotNull)

        // An empty path clips everything; the function never throws on
        // empty children.
        assertTrue(actual = region.getBounds().isEmpty, message = "empty-children region should be an empty path")
    }
}

private const val BOUNDS_EPSILON = 0.5f

private fun assertBounds(
    path: Path,
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
) {
    val b = path.getBounds()
    assertTrue(
        actual =
            abs(x = b.left - left) <= BOUNDS_EPSILON &&
                abs(x = b.top - top) <= BOUNDS_EPSILON &&
                abs(x = b.right - right) <= BOUNDS_EPSILON &&
                abs(x = b.bottom - bottom) <= BOUNDS_EPSILON,
        message =
            "expected bounds ($left, $top, $right, $bottom) within $BOUNDS_EPSILON but got " +
                "(${b.left}, ${b.top}, ${b.right}, ${b.bottom})",
    )
}

private fun rectChild(
    x: Float,
    y: Float,
    width: Float,
    height: Float,
    ctm: Affine,
    fillRule: FillRule = FillRule.NonZero,
    intersect: ClipDefinition? = null,
): ClipChild =
    ClipChild(
        path = rectPath(x = x, y = y, width = width, height = height),
        ctm = ctm,
        fillRule = fillRule,
        intersect = intersect,
    )

private fun rectPath(
    x: Float,
    y: Float,
    width: Float,
    height: Float,
): PathData =
    PathData(
        commands =
            persistentListOf(
                PathCommand.MoveTo(x = x, y = y),
                PathCommand.LineTo(x = x + width, y = y),
                PathCommand.LineTo(x = x + width, y = y + height),
                PathCommand.LineTo(x = x, y = y + height),
                PathCommand.Close,
            ),
    )
