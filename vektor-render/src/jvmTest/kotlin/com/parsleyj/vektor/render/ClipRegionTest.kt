package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.Path
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.projection.ClipChild
import com.parsleyj.vektor.core.projection.ClipDefinition
import com.parsleyj.vektor.core.style.FillRule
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
                persistentListOf(
                    rectChild(0f, 0f, 10f, 10f, Affine.identity()),
                ),
            )

        val region = PathTranslator().buildClipRegion(def)

        assertFalse(region.getBounds().isEmpty, "single-child region should be non-empty")
        assertBounds(region, left = 0f, top = 0f, right = 10f, bottom = 10f)
    }

    @Test
    fun `two children compose by union`() {
        // Two disjoint 10x10 squares: [0,10]x[0,10] and [20,30]x[0,10].
        val def =
            ClipDefinition(
                persistentListOf(
                    rectChild(0f, 0f, 10f, 10f, Affine.identity()),
                    rectChild(20f, 0f, 10f, 10f, Affine.identity()),
                ),
            )

        val region = PathTranslator().buildClipRegion(def)

        // Union bounds span both squares.
        assertBounds(region, left = 0f, top = 0f, right = 30f, bottom = 10f)
    }

    @Test
    fun `child chained intersect clips the child to the overlap`() {
        // Child rect [0,20]x[0,20] intersected with [10,30]x[10,30]
        // → overlap [10,20]x[10,20].
        val def =
            ClipDefinition(
                persistentListOf(
                    rectChild(
                        0f,
                        0f,
                        20f,
                        20f,
                        Affine.identity(),
                        intersect =
                            ClipDefinition(
                                persistentListOf(
                                    rectChild(10f, 10f, 20f, 20f, Affine.identity()),
                                ),
                            ),
                    ),
                ),
            )

        val region = PathTranslator().buildClipRegion(def)

        assertBounds(region, left = 10f, top = 10f, right = 20f, bottom = 20f)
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
                persistentListOf(
                    rectChild(
                        0f,
                        0f,
                        20f,
                        20f,
                        Affine.translate(10f, 10f),
                        intersect =
                            ClipDefinition(
                                persistentListOf(
                                    rectChild(0f, 0f, 10f, 10f, Affine.identity()),
                                ),
                            ),
                    ),
                ),
            )

        val region = PathTranslator().buildClipRegion(def)

        assertBounds(region, left = 10f, top = 10f, right = 20f, bottom = 20f)
    }

    @Test
    fun `definition chained intersect clips the whole region`() {
        // Full rect [0,40]x[0,40] intersected with band [0,40]x[10,20]
        // → [0,40]x[10,20].
        val def =
            ClipDefinition(
                children =
                    persistentListOf(
                        rectChild(0f, 0f, 40f, 40f, Affine.identity()),
                    ),
                intersect =
                    ClipDefinition(
                        persistentListOf(
                            rectChild(0f, 10f, 40f, 10f, Affine.identity()),
                        ),
                    ),
            )

        val region = PathTranslator().buildClipRegion(def)

        assertBounds(region, left = 0f, top = 10f, right = 40f, bottom = 20f)
    }

    @Test
    fun `objectBoundingBox-style ctm is applied to each child`() {
        // Unit rect [0,1]x[0,1] under translate(16,16) * scale(32,32)
        // maps (0,0)->(16,16) and (1,1)->(48,48) → [16,48]x[16,48].
        val ctm = Affine.translate(16f, 16f) * Affine.scale(32f, 32f)
        val def =
            ClipDefinition(
                persistentListOf(
                    rectChild(0f, 0f, 1f, 1f, ctm),
                ),
            )

        val region = PathTranslator().buildClipRegion(def)

        assertBounds(region, left = 16f, top = 16f, right = 48f, bottom = 48f)
    }

    @Test
    fun `fillRule is plumbed - EvenOdd and NonZero share outer bounds`() {
        // One path containing two nested rects: outer [0,40], inner [10,30].
        // getBounds() cannot distinguish winding rules (both report the
        // outer box), so we only assert both rules are accepted and yield
        // identical non-empty outer bounds.
        val nestedPath =
            PathData(
                persistentListOf(
                    PathCommand.MoveTo(0f, 0f),
                    PathCommand.LineTo(40f, 0f),
                    PathCommand.LineTo(40f, 40f),
                    PathCommand.LineTo(0f, 40f),
                    PathCommand.Close,
                    PathCommand.MoveTo(10f, 10f),
                    PathCommand.LineTo(30f, 10f),
                    PathCommand.LineTo(30f, 30f),
                    PathCommand.LineTo(10f, 30f),
                    PathCommand.Close,
                ),
            )

        val evenOdd =
            PathTranslator().buildClipRegion(
                ClipDefinition(
                    persistentListOf(
                        ClipChild(nestedPath, Affine.identity(), FillRule.EvenOdd),
                    ),
                ),
            )
        val nonZero =
            PathTranslator().buildClipRegion(
                ClipDefinition(
                    persistentListOf(
                        ClipChild(nestedPath, Affine.identity(), FillRule.NonZero),
                    ),
                ),
            )

        assertFalse(evenOdd.getBounds().isEmpty, "EvenOdd region should be non-empty")
        assertFalse(nonZero.getBounds().isEmpty, "NonZero region should be non-empty")
        // Outer bounds identical regardless of winding rule.
        assertBounds(evenOdd, left = 0f, top = 0f, right = 40f, bottom = 40f)
        assertBounds(nonZero, left = 0f, top = 0f, right = 40f, bottom = 40f)
        assertEquals(
            nonZero.getBounds(),
            evenOdd.getBounds(),
            "winding rule must not affect outer bounds",
        )
    }

    @Test
    fun `empty children returns a non-null empty path`() {
        val def = ClipDefinition(persistentListOf())

        val region = PathTranslator().buildClipRegion(def).let(::assertNotNull)

        // An empty path clips everything; the function never throws on
        // empty children.
        assertTrue(region.getBounds().isEmpty, "empty-children region should be an empty path")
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
        abs(b.left - left) <= BOUNDS_EPSILON &&
            abs(b.top - top) <= BOUNDS_EPSILON &&
            abs(b.right - right) <= BOUNDS_EPSILON &&
            abs(b.bottom - bottom) <= BOUNDS_EPSILON,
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
): ClipChild = ClipChild(rectPath(x, y, width, height), ctm, fillRule, intersect)

private fun rectPath(
    x: Float,
    y: Float,
    width: Float,
    height: Float,
): PathData =
    PathData(
        persistentListOf(
            PathCommand.MoveTo(x, y),
            PathCommand.LineTo(x + width, y),
            PathCommand.LineTo(x + width, y + height),
            PathCommand.LineTo(x, y + height),
            PathCommand.Close,
        ),
    )
