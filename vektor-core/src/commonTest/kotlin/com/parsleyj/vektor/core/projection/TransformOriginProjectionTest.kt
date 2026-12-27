package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses
import com.parsleyj.vektor.core.style.OriginComponent
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.TransformOrigin
import com.parsleyj.vektor.core.writeSvg
import kotlin.math.PI
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Projection tests for `transform-origin`.
 *
 * The semantics under test:
 *   effective ctm = T(ox, oy) · nodeTransform · T(−ox, −oy)
 *
 * where (ox, oy) is the resolved pivot:
 *   - [OriginComponent.Percent]: pivot = fraction · viewport.extent
 *   - [OriginComponent.Len]:     pivot = length.value (absolute in
 *     viewport coords, NOT relative to the element bbox)
 *
 * SVG2 default `transform-box` is `view-box`, so the reference box for
 * `transform-origin` is the nearest SVG viewport (here the root `<svg>` viewBox),
 * NOT the element's own bounding box.
 *
 * All tests drive [BasicShapesProjectGeometry] directly (identity cascade) so
 * the cascade stage's state does not interfere.
 *
 * What each test pins:
 *  T1 `rotate with center origin pivots about viewBox center` — the pivot
 *     resolves against the viewBox, not the element bbox.
 *  T2 `zero zero default leaves ctm equal to node transform` — regression
 *     lock: no transform-origin → ctm stays node.transform; the pivot wrap
 *     is never entered.
 *  T3 `percentage origin resolves against the viewBox` — 100% resolves
 *     against the viewBox extent (200), not the bbox extent (80).
 *  T4 `length origin is a point in the viewport` — the length is
 *     the coordinate, not added to bbox.min (10).
 *  T5 `element without transform-origin has unchanged ctm` — regression
 *     lock: no transform-origin → ctm stays node.transform.
 *  T6 `keyword origin on an off-center element pivots about the viewBox not the element bbox` —
 *     the pivot is the viewBox top-left (0,0), not the bbox corner (10,10).
 *  T7 `percentage origin on an off-center element resolves to viewBox max not bbox max` —
 *     the pivot is the viewBox max (100,100), not the bbox max corner (30,30).
 */
class TransformOriginProjectionTest {
    private val pg = BasicShapesProjectGeometry()
    private val eps = 1e-5f

    // =========================================================================
    // Helpers
    // =========================================================================

    @Test
    fun `rotate with center origin pivots about viewBox center`() {
        // viewBox 0 0 200 200.
        // Rect at (10, 10, 80, 80); bbox center = (50,50), viewBox center = (100,100).
        // transform-origin="center" → Percent(0.5) on each axis.
        // SVG2 view-box reference: pivot = (0 + 0.5*200, 0 + 0.5*200) = (100,100).
        // Effective ctm = T(100,100) * rotate(90°) * T(-100,-100)
        //               = Affine.rotate(90°, 100f, 100f).
        //
        // A bbox-relative pivot would instead be
        //   (10 + 0.5*80, 10 + 0.5*80) = (50,50) — deliberately different.
        val rotate90 = Affine.rotate(radians(90f))
        val centerOrigin =
            TransformOrigin(
                x = OriginComponent.Percent(0.5f),
                y = OriginComponent.Percent(0.5f),
            )
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 200f, 200f)) {
                    rect(
                        x = 10f,
                        y = 10f,
                        width = 80f,
                        height = 80f,
                        transform = rotate90,
                        style = Style(transformOrigin = centerOrigin),
                    )
                }
            }

        val root = assertIs<Container>(pg(doc, null, NoopIssueSink).single())
        val leaf = assertIs<PathLike>(root.children.single())

        // Expected: T(100,100) * rotate(90°) * T(-100,-100) = Affine.rotate(π/2, 100f, 100f).
        // A bbox-based pivot would produce Affine.rotate(π/2, 50f, 50f) — different.
        val expectedCtm = Affine.rotate(radians(90f), 100f, 100f)
        assertAffineEquals(
            expected = expectedCtm,
            actual = leaf.ctm,
            message =
                "center transform-origin must pivot rotate(90°) about viewBox center (100,100), " +
                    "not bbox center (50,50); expected $expectedCtm but got ${leaf.ctm}",
        )

        // Sanity-check via point mapping: corner (10,10) under Affine.rotate(90°, 100, 100):
        //   x' = 100 + (10-100)*cos90 - (10-100)*sin90 = 100 + 0 - (-90) = 190
        //   y' = 100 + (10-100)*sin90 + (10-100)*cos90 = 100 + (-90) + 0   = 10
        val corner = applyAffine(leaf.ctm, Point(10f, 10f))
        assertTrue(
            abs(corner.x - 190f) <= eps && abs(corner.y - 10f) <= eps,
            "corner (10,10) under pivoted rotate(90° about viewBox center 100,100) must land at (190,10); got $corner",
        )
    }

    @Test
    fun `em length origin resolves against the cascaded font-size`() {
        // viewBox 0 0 200 200; element fontSize=32.
        // transform-origin="2em 2em" → pivot = (0 + 2·32, 0 + 2·32) = (64,64).
        // An em-unaware implementation would use fontSize=16 → pivot (32,32).
        val rotate90 = Affine.rotate(radians(90f))
        val emOrigin =
            TransformOrigin(
                x = OriginComponent.Len(Length(2f, LengthUnit.EM)),
                y = OriginComponent.Len(Length(2f, LengthUnit.EM)),
            )
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 200f, 200f)) {
                    rect(
                        x = 10f,
                        y = 10f,
                        width = 80f,
                        height = 80f,
                        transform = rotate90,
                        style = Style(transformOrigin = emOrigin, fontSize = 32f),
                    )
                }
            }

        val root = assertIs<Container>(pg(doc, null, NoopIssueSink).single())
        val leaf = assertIs<PathLike>(root.children.single())

        val expectedCtm = Affine.rotate(radians(90f), 64f, 64f)
        assertAffineEquals(
            expected = expectedCtm,
            actual = leaf.ctm,
            message =
                "2em transform-origin at fontSize=32 must pivot about (64,64) — the cascaded " +
                    "font-size — not (32,32) from the fixed 16px fallback",
        )
    }

    @Test
    fun `an expanded copy keeps origins that measure a viewport of unknown size`() {
        val center = Style(transformOrigin = TransformOrigin(OriginComponent.Percent(0.5f), OriginComponent.Percent(0.5f)))
        val twice = Affine.scale(2f, 2f)
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs { rect(x = 0f, y = 0f, width = 10f, height = 10f, id = "target", style = center, transform = twice) }
                    use(href = "#target", style = center, transform = twice, id = "copy")
                }
            }

        val expanded = InliningExpandUses()(doc, NoopIssueSink)

        val placed = """transform="matrix(2 0 0 2 0 0)" transform-origin="50% 50%""""
        val copy = """<g id="copy" $placed><rect x="0" y="0" width="10" height="10" $placed/></g>"""
        val written = writeSvg(expanded).svg
        assertTrue(copy in written, written)
    }

    @Test
    fun `zero zero default leaves ctm equal to node transform`() {
        // No transform-origin set → null → initial 0 0.
        // Pivot at (0,0): T(0,0)*m*T(0,0) == m, so ctm must equal node.transform exactly.
        val rotate45 = Affine.rotate(radians(45f))
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(
                        x = 10f,
                        y = 10f,
                        width = 80f,
                        height = 80f,
                        transform = rotate45,
                        // NO style.transformOrigin — null by default
                    )
                }
            }

        val root = assertIs<Container>(pg(doc, null, NoopIssueSink).single())
        val leaf = assertIs<PathLike>(root.children.single())

        // Pivot (0,0) → no change to ctm; expect exactly node.transform.
        assertEquals(
            rotate45,
            leaf.ctm,
            "null transform-origin (initial 0 0) must leave ctm == node.transform; got ${leaf.ctm}",
        )
    }

    // =========================================================================
    // T1 — center origin must pivot about the viewBox center, not the
    //      element bbox center
    // =========================================================================

    @Test
    fun `percentage origin resolves against the viewBox`() {
        // viewBox 0 0 200 200.
        // Rect at (10, 10, 80, 80); bbox max corner = (90,90).
        // transform-origin="100% 100%".
        // SVG2 view-box reference: pivot = (0 + 1*200, 0 + 1*200) = (200,200).
        // Effective ctm = T(200,200) * rotate(90°) * T(-200,-200)
        //               = Affine.rotate(90°, 200f, 200f).
        //
        // A bbox-relative pivot would instead be
        //   (10 + 1*80, 10 + 1*80) = (90,90) — deliberately different.
        val rotate90 = Affine.rotate(radians(90f))
        val maxCornerOrigin =
            TransformOrigin(
                x = OriginComponent.Percent(1f),
                y = OriginComponent.Percent(1f),
            )
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 200f, 200f)) {
                    rect(
                        x = 10f,
                        y = 10f,
                        width = 80f,
                        height = 80f,
                        transform = rotate90,
                        style = Style(transformOrigin = maxCornerOrigin),
                    )
                }
            }

        val root = assertIs<Container>(pg(doc, null, NoopIssueSink).single())
        val leaf = assertIs<PathLike>(root.children.single())

        // Expected: T(200,200) * rotate(90°) * T(-200,-200) = Affine.rotate(π/2, 200f, 200f).
        // A bbox-based pivot would produce Affine.rotate(π/2, 90f, 90f) — different.
        val expectedCtm = Affine.rotate(radians(90f), 200f, 200f)
        assertAffineEquals(
            expected = expectedCtm,
            actual = leaf.ctm,
            message =
                "100% 100% transform-origin must pivot about viewBox max corner (200,200), " +
                    "not bbox max corner (90,90); expected $expectedCtm but got ${leaf.ctm}",
        )

        // Sanity check: corner (10,10) under Affine.rotate(90°, 200, 200):
        //   x' = 200 + (10-200)*cos90 - (10-200)*sin90 = 200 + 0 - (-190) = 390
        //   y' = 200 + (10-200)*sin90 + (10-200)*cos90 = 200 + (-190) + 0   = 10
        val corner = applyAffine(leaf.ctm, Point(10f, 10f))
        assertTrue(
            abs(corner.x - 390f) <= eps && abs(corner.y - 10f) <= eps,
            "corner (10,10) under 100%-origin rotate(90°) about viewBox max (200,200) must land at (390,10); got $corner",
        )
    }

    // =========================================================================
    // T1b — em pivot lengths resolve against the element's cascaded font-size,
    // not the fixed CSS-medium 16.
    // =========================================================================

    @Test
    fun `length origin is a point in the viewport`() {
        // viewBox 0 0 200 200.
        // Rect at (10, 10, 80, 80); bbox.min = (10,10).
        // transform-origin="10px 10px".
        // SVG2 view-box reference: pivot = (0 + 10, 0 + 10) = (10,10).
        // Effective ctm = T(10,10) * rotate(90°) * T(-10,-10)
        //               = Affine.rotate(90°, 10f, 10f).
        //
        // A bbox-relative pivot would instead be
        //   (bbox.min.x + 10, bbox.min.y + 10) = (20,20) — deliberately different.
        val rotate90 = Affine.rotate(radians(90f))
        val lengthOrigin =
            TransformOrigin(
                x = OriginComponent.Len(Length(10f, LengthUnit.PX)),
                y = OriginComponent.Len(Length(10f, LengthUnit.PX)),
            )
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 200f, 200f)) {
                    rect(
                        x = 10f,
                        y = 10f,
                        width = 80f,
                        height = 80f,
                        transform = rotate90,
                        style = Style(transformOrigin = lengthOrigin),
                    )
                }
            }

        val root = assertIs<Container>(pg(doc, null, NoopIssueSink).single())
        val leaf = assertIs<PathLike>(root.children.single())

        // Expected: T(10,10) * rotate(90°) * T(-10,-10) = Affine.rotate(π/2, 10f, 10f).
        // A bbox-based pivot would produce Affine.rotate(π/2, 20f, 20f) — different.
        val expectedCtm = Affine.rotate(radians(90f), 10f, 10f)
        assertAffineEquals(
            expected = expectedCtm,
            actual = leaf.ctm,
            message =
                "10px 10px length transform-origin must pivot about (10,10), " +
                    "not bbox.min + 10 = (20,20); expected $expectedCtm but got ${leaf.ctm}",
        )

        // Sanity check: corner (10,10) under Affine.rotate(90°, 10, 10):
        //   x' = 10 + (10-10)*cos90 - (10-10)*sin90 = 10 + 0 - 0 = 10
        //   y' = 10 + (10-10)*sin90 + (10-10)*cos90 = 10 + 0 + 0 = 10
        // (the pivot point itself maps to itself, as expected)
        val corner = applyAffine(leaf.ctm, Point(10f, 10f))
        assertTrue(
            abs(corner.x - 10f) <= eps && abs(corner.y - 10f) <= eps,
            "corner (10,10) is the pivot of rotate(90° about 10,10) and must stay at (10,10); got $corner",
        )
    }

    // =========================================================================
    // T2 — regression lock: null transform-origin == 0 0 == no-op
    // =========================================================================

    @Test
    fun `element without transform-origin has unchanged ctm`() {
        // A plain rect with no transform-origin and no transform at all.
        // The projector must emit ctm = Affine.identity() (node.transform).
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(
                        x = 5f,
                        y = 5f,
                        width = 40f,
                        height = 40f,
                        // no transform, no transformOrigin
                    )
                }
            }

        val root = assertIs<Container>(pg(doc, null, NoopIssueSink).single())
        val leaf = assertIs<PathLike>(root.children.single())

        assertEquals(
            Affine.identity(),
            leaf.ctm,
            "a plain rect with no transform-origin and no transform must have ctm = identity; got ${leaf.ctm}",
        )
    }

    // =========================================================================
    // T3 — percentage origin must resolve against the viewBox, not the bbox
    // =========================================================================

    @Test
    fun `keyword origin on an off-center element pivots about the viewBox not the element bbox`() {
        // viewBox 0 0 100 100.
        // Rect at (10, 10, 20, 20) — clearly off-center; bbox = (10,10)-(30,30).
        // transform-origin="left top" = (0%, 0%) on each axis.
        // SVG2 view-box reference: pivot = (0 + 0*100, 0 + 0*100) = (0,0).
        // Effective ctm = T(0,0) * rotate(90°) * T(0,0) = Affine.rotate(90°) = Affine.rotate(90°, 0f, 0f).
        //
        // A bbox-relative pivot would instead be
        //   (bbox.min.x + 0*20, bbox.min.y + 0*20) = (10,10), i.e.
        //   Affine.rotate(90°, 10f, 10f) ≠ Affine.rotate(90°, 0f, 0f).
        //
        // This is the canonical discriminating case: bbox corner = (10,10),
        // viewBox corner = (0,0) — unambiguously different.
        val rotate90 = Affine.rotate(radians(90f))
        val topLeftOrigin =
            TransformOrigin(
                x = OriginComponent.Percent(0f),
                y = OriginComponent.Percent(0f),
            )
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                    rect(
                        x = 10f,
                        y = 10f,
                        width = 20f,
                        height = 20f,
                        transform = rotate90,
                        style = Style(transformOrigin = topLeftOrigin),
                    )
                }
            }

        val root = assertIs<Container>(pg(doc, null, NoopIssueSink).single())
        val leaf = assertIs<PathLike>(root.children.single())

        // Expected: T(0,0) * rotate(90°) * T(0,0) = Affine.rotate(90°, 0f, 0f).
        // A bbox-based pivot would produce Affine.rotate(90°, 10f, 10f) — different.
        val expectedCtm = Affine.rotate(radians(90f), 0f, 0f)
        assertAffineEquals(
            expected = expectedCtm,
            actual = leaf.ctm,
            message =
                "left-top transform-origin must pivot about viewBox top-left (0,0), " +
                    "not bbox corner (10,10); expected $expectedCtm but got ${leaf.ctm}",
        )

        // Sanity check: point (10,10) under Affine.rotate(90°, 0, 0):
        //   rotate(90°): (x,y) → (-y, x)
        //   (10,10) → (-10, 10)
        val mappedCorner = applyAffine(leaf.ctm, Point(10f, 10f))
        assertTrue(
            abs(mappedCorner.x - (-10f)) <= eps && abs(mappedCorner.y - 10f) <= eps,
            "point (10,10) under rotate(90° about origin 0,0) must land at (-10,10); got $mappedCorner",
        )
    }

    // =========================================================================
    // T4 — length origin is a point in the viewport, not one from bbox.min
    // =========================================================================

    @Test
    fun `percentage origin on an off-center element resolves to viewBox max not bbox max`() {
        // viewBox 0 0 100 100.
        // Rect at (10, 10, 20, 20); bbox max corner = (30,30).
        // transform-origin="100% 100%".
        // SVG2 view-box reference: pivot = (0 + 1*100, 0 + 1*100) = (100,100).
        // Effective ctm = T(100,100) * rotate(90°) * T(-100,-100)
        //               = Affine.rotate(90°, 100f, 100f).
        //
        // A bbox-relative pivot would instead be
        //   (10 + 1*20, 10 + 1*20) = (30,30), i.e.
        //   Affine.rotate(90°, 30f, 30f) ≠ Affine.rotate(90°, 100f, 100f).
        val rotate90 = Affine.rotate(radians(90f))
        val maxPercentOrigin =
            TransformOrigin(
                x = OriginComponent.Percent(1f),
                y = OriginComponent.Percent(1f),
            )
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                    rect(
                        x = 10f,
                        y = 10f,
                        width = 20f,
                        height = 20f,
                        transform = rotate90,
                        style = Style(transformOrigin = maxPercentOrigin),
                    )
                }
            }

        val root = assertIs<Container>(pg(doc, null, NoopIssueSink).single())
        val leaf = assertIs<PathLike>(root.children.single())

        // Expected: T(100,100) * rotate(90°) * T(-100,-100) = Affine.rotate(π/2, 100f, 100f).
        // A bbox-based pivot would produce Affine.rotate(π/2, 30f, 30f) — different.
        val expectedCtm = Affine.rotate(radians(90f), 100f, 100f)
        assertAffineEquals(
            expected = expectedCtm,
            actual = leaf.ctm,
            message =
                "100%% 100%% transform-origin must pivot about viewBox max corner (100,100), " +
                    "not bbox max corner (30,30); expected $expectedCtm but got ${leaf.ctm}",
        )

        // Sanity check: corner (10,10) under Affine.rotate(90°, 100, 100):
        //   x' = 100 + (10-100)*cos90 - (10-100)*sin90 = 100 + 0 - (-90) = 190
        //   y' = 100 + (10-100)*sin90 + (10-100)*cos90 = 100 + (-90) + 0   = 10
        val corner = applyAffine(leaf.ctm, Point(10f, 10f))
        assertTrue(
            abs(corner.x - 190f) <= eps && abs(corner.y - 10f) <= eps,
            "corner (10,10) under 100%%-origin rotate(90°) about viewBox max (100,100) must land at (190,10); got $corner",
        )
    }

    // =========================================================================
    // T5 — regression lock: plain shape, no transform-origin
    // =========================================================================

    private fun radians(degrees: Float): Float = degrees / 180f * PI.toFloat()

    // =========================================================================
    // T6 — discriminating: keyword origin on an off-center element must
    //      pivot about the viewBox corner, not the element bbox corner
    // =========================================================================

    private fun assertAffineEquals(
        expected: Affine,
        actual: Affine,
        message: String = "",
    ) {
        val prefix =
            if (message.isEmpty()) {
                ""
            } else {
                "$message — "
            }
        assertTrue(
            abs(expected.a - actual.a) <= eps &&
                abs(expected.b - actual.b) <= eps &&
                abs(expected.c - actual.c) <= eps &&
                abs(expected.d - actual.d) <= eps &&
                abs(expected.e - actual.e) <= eps &&
                abs(expected.f - actual.f) <= eps,
            "${prefix}expected $expected but got $actual (tolerance=$eps)",
        )
    }

    // =========================================================================
    // T7 — 100% 100% on an off-center element resolves to viewBox max,
    //      not the bbox max corner
    // =========================================================================

    /**
     * Apply [affine] to [point] and return the result.
     * Named helper so there are no local funs in the tests.
     */
    private fun applyAffine(
        affine: Affine,
        point: Point,
    ): Point = affine.apply(point)
}
