package com.parsleyj.vektor.core.projection.internal

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.MaskContentUnits
import com.parsleyj.vektor.core.model.MaskType
import com.parsleyj.vektor.core.model.MaskUnits
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.projection.MaskSpec
import com.parsleyj.vektor.core.projection.NodeLowering
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.internal.MaskProjection.MaskResolution
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.MaskValue
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.PI
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Unit contracts for [MaskProjection.resolve], migrated to the scope-taking
 * overload (arch-review-2): driven directly with a test-built
 * [com.parsleyj.vektor.core.projection.ProjectionScope] whose injected
 * `NodeLowering` stubs the mask-child re-entry — no full projection stage
 * required. Mirrors [ClipResolutionUnitTest].
 *
 * Every stub built with [renderedLowering] additionally asserts it is only
 * ever invoked in [com.parsleyj.vektor.core.projection.ProjectionMode.Rendered]
 * — mask children are projected through the FULL entry, per the mode
 * contract stated once on [com.parsleyj.vektor.core.projection.ProjectionScope.lower].
 *
 * Tests cover the [MaskResolution.Masked] and [MaskResolution.Hidden]
 * outcomes of the full resolve path (#167).
 *
 * Tests asserting [MaskResolution.None] for null/MaskValue.None/missing-id
 * pin the lenient corners and serve as regression locks.
 */
class MaskResolutionUnitTest {
    // The masked element's geometry bounding box used across all tests.
    private val targetBounds = Rect(x = 10f, y = 20f, width = 40f, height = 60f)

    /** A lowering that always returns the canonical stub renderable. */
    private val alwaysLower = renderedLowering { _, _ -> stubPathLike() }

    // ---- T5: objectBoundingBox default region -----------------------------------

    /** @covers SVG11.14.4.09, SVG11.14.4.10 */
    @Test
    fun `objectBoundingBox mask with no explicit region produces the SVG default expansion`() {
        // Default mask: maskUnits=OBJECT_BOUNDING_BOX, no x/y/w/h authored.
        // Region must be the SVG-specified -10%..120% outset of the target bbox.
        val doc = docWithMaskUnits(id = "m", maskUnits = MaskUnits.OBJECT_BOUNDING_BOX, withChild = true)
        val spec = extractMasked(resolve(doc, MaskValue.Ref("m"), alwaysLower))
        assertRegionMatchesDefault(spec.region, targetBounds, "objectBoundingBox default")
    }

    // ---- T6: userSpaceOnUse region ----------------------------------------------

    @Test
    fun `userSpaceOnUse mask with no explicit region still uses the SVG default expansion`() {
        // Per SVG / resvg: even userSpaceOnUse falls back to -10%..120% when absent.
        val doc = docWithMaskUnits(id = "m", maskUnits = MaskUnits.USER_SPACE_ON_USE, withChild = true)
        val spec = extractMasked(resolve(doc, MaskValue.Ref("m"), alwaysLower))
        assertRegionMatchesDefault(spec.region, targetBounds, "userSpaceOnUse default")
    }

    @Test
    fun `em region lengths resolve against the threaded fontSize not a fixed 16`() {
        // Issue #234: userSpaceOnUse region with em lengths must scale by the
        // masked element's cascaded font-size passed to resolve(), not the
        // hardcoded CSS-medium 16. With fontSize=32: x=1em → 32, y=0.5em → 16,
        // w=2em → 64, h=3em → 96. (Pre-#234 code produced 16/8/32/48.)
        val doc =
            docWithEmRegion(
                id = "m",
                x = Length(1f, LengthUnit.EM),
                y = Length(0.5f, LengthUnit.EM),
                w = Length(2f, LengthUnit.EM),
                h = Length(3f, LengthUnit.EM),
            )
        val scope = projectionTestScope(doc, lower = alwaysLower)
        val spec =
            extractMasked(
                MaskProjection.resolve(
                    scope = scope,
                    mask = MaskValue.Ref("m"),
                    targetBounds = targetBounds,
                    fontSize = 32f,
                ),
            )
        assertCloseTo(32f, spec.region.x, "em region.x at fontSize=32")
        assertCloseTo(16f, spec.region.y, "em region.y at fontSize=32")
        assertCloseTo(64f, spec.region.width, "em region.width at fontSize=32")
        assertCloseTo(96f, spec.region.height, "em region.height at fontSize=32")
    }

    /** @covers SVG11.14.4.04 */
    @Test
    fun `userSpaceOnUse mask with explicit region uses that rect verbatim`() {
        val doc =
            docWithExplicitRegion(
                id = "m",
                maskUnits = MaskUnits.USER_SPACE_ON_USE,
                x = 5f,
                y = 10f,
                w = 80f,
                h = 90f,
            )
        val spec = extractMasked(resolve(doc, MaskValue.Ref("m"), alwaysLower))
        assertCloseTo(5f, spec.region.x, "explicit region.x")
        assertCloseTo(10f, spec.region.y, "explicit region.y")
        assertCloseTo(80f, spec.region.width, "explicit region.width")
        assertCloseTo(90f, spec.region.height, "explicit region.height")
    }

    // ---- T7: maskContentUnits=objectBoundingBox content CTM --------------------

    /** @covers SVG11.14.4.07 */
    @Test
    fun `maskContentUnits objectBoundingBox lowering receives node with bbox-scaled transform`() {
        // When maskContentUnits=OBJECT_BOUNDING_BOX the implementation must compose a
        // translate(bx,by)·scale(bw,bh) CTM into the child node's transform before
        // the lowering callback is invoked.
        val capturedTransforms = mutableListOf<Affine>()
        val capturingLower =
            renderedLowering { node, _ ->
                capturedTransforms += node.transform
                stubPathLike()
            }
        val doc = docWithMaskContentUnits(id = "m", maskContentUnits = MaskContentUnits.OBJECT_BOUNDING_BOX)
        // The resolve must produce Masked.
        extractMasked(resolve(doc, MaskValue.Ref("m"), capturingLower))
        assertEquals(1, capturedTransforms.size, "exactly one child must be lowered")
        val ctm = capturedTransforms.single()
        // The child's transform must incorporate scale(bw, bh) and translate(bx, by).
        val bw = targetBounds.width // 40f
        val bh = targetBounds.height // 60f
        val bx = targetBounds.x // 10f
        val by = targetBounds.y // 20f
        assertCloseTo(bw, ctm.a, "CTM a (x-scale) must equal bbox width")
        assertCloseTo(bh, ctm.d, "CTM d (y-scale) must equal bbox height")
        assertCloseTo(bx, ctm.e, "CTM e (x-translate) must equal bbox x")
        assertCloseTo(by, ctm.f, "CTM f (y-translate) must equal bbox y")
    }

    // ---- T8: mask transform is IGNORED -----------------------------------------

    @Test
    fun `the mask element own transform does not affect the region`() {
        // A <mask transform="skewX(45)"> — the mask's own transform must be ignored.
        val mask =
            Build.mask(
                children = persistentListOf(Build.rect(x = 0f, y = 0f, width = 1f, height = 1f)),
                id = "m",
                maskUnits = MaskUnits.OBJECT_BOUNDING_BOX,
                transform = Affine.skewX(radians = (PI / 4).toFloat()),
            )
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf(mask)))
        val spec = extractMasked(resolve(doc, MaskValue.Ref("m"), alwaysLower))
        // Region must be the -10%..120% default of the target bbox, unaffected by skew.
        assertRegionMatchesDefault(spec.region, targetBounds, "transform-ignored")
    }

    // ---- T9: maskType flows into MaskSpec ---------------------------------------

    @Test
    fun `luminance mask-type default flows into MaskSpec`() {
        val doc = docWithMaskUnits(id = "m", maskUnits = MaskUnits.OBJECT_BOUNDING_BOX, withChild = true)
        val spec = extractMasked(resolve(doc, MaskValue.Ref("m"), alwaysLower))
        assertEquals(MaskType.LUMINANCE, spec.maskType, "default mask-type must be LUMINANCE")
    }

    @Test
    fun `alpha mask-type on the mask element flows into MaskSpec`() {
        val mask =
            Build.mask(
                children = persistentListOf(Build.rect(x = 0f, y = 0f, width = 1f, height = 1f)),
                id = "m",
                style = Style(maskType = MaskType.ALPHA),
            )
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf(mask)))
        val spec = extractMasked(resolve(doc, MaskValue.Ref("m"), alwaysLower))
        assertEquals(MaskType.ALPHA, spec.maskType, "mask-type=alpha must be reflected in MaskSpec")
    }

    // ---- T10: cycle guard -------------------------------------------------------

    @Test
    fun `a refId already in the visited set resolves to None without invoking the lowering`() {
        // Simulate a cycle: "m" is already in visited (a prior ancestor resolved it).
        val doc = docWithMaskUnits(id = "m", maskUnits = MaskUnits.OBJECT_BOUNDING_BOX, withChild = true)
        val scope = projectionTestScope(doc, visited = setOf("m"))
        val resolution =
            MaskProjection.resolve(
                scope = scope,
                mask = MaskValue.Ref("m"),
                targetBounds = targetBounds,
            )
        assertEquals(MaskResolution.None, resolution, "cycle in visited must short-circuit to None")
    }

    @Test
    fun `a fresh ref adds its id to visited before lowering children`() {
        // After resolving ref "m", visited must contain "m" when the child is lowered.
        val seenVisited = mutableListOf<Set<String>>()
        val doc = docWithMaskUnits(id = "m", maskUnits = MaskUnits.OBJECT_BOUNDING_BOX, withChild = true)
        val scope =
            projectionTestScope(
                doc,
                lower =
                    renderedLowering { _, visited ->
                        seenVisited += visited
                        stubPathLike()
                    },
            )
        MaskProjection.resolve(scope = scope, mask = MaskValue.Ref("m"), targetBounds = targetBounds)
        assertEquals(1, seenVisited.size, "the single mask child must be lowered exactly once")
        assertTrue("m" in seenVisited.single(), "\"m\" must be in visited when children are lowered")
    }

    // ---- T11: Hidden — empty mask -----------------------------------------------

    @Test
    fun `an empty mask resolves to Hidden`() {
        // A mask with NO children — resolution must be Hidden so the masked element
        // renders nothing (fully-transparent coverage).
        val mask = Build.mask(children = persistentListOf(), id = "m")
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf(mask)))
        val scope = projectionTestScope(doc)
        val resolution =
            MaskProjection.resolve(
                scope = scope,
                mask = MaskValue.Ref("m"),
                targetBounds = targetBounds,
            )
        assertEquals(MaskResolution.Hidden, resolution, "empty mask must resolve to Hidden")
    }

    @Test
    fun `a mask whose only child lowers to null resolves to Hidden`() {
        val doc = docWithMaskUnits(id = "m", maskUnits = MaskUnits.OBJECT_BOUNDING_BOX, withChild = true)
        val droppingLower = renderedLowering { _, _ -> null }
        val resolution = resolve(doc, MaskValue.Ref("m"), droppingLower)
        assertEquals(MaskResolution.Hidden, resolution, "all-null lowering must resolve to Hidden")
    }

    // ---- None: lenient corners (regression locks) --------------------------------

    @Test
    fun `a null mask resolves to None without invoking the lowering`() {
        val doc = docWithMaskUnits(id = "m", maskUnits = MaskUnits.OBJECT_BOUNDING_BOX, withChild = true)
        val scope = projectionTestScope(doc)
        val resolution =
            MaskProjection.resolve(
                scope = scope,
                mask = null,
                targetBounds = targetBounds,
            )
        assertEquals(MaskResolution.None, resolution)
    }

    @Test
    fun `an explicit MaskValue None resolves to None without invoking the lowering`() {
        val doc = docWithMaskUnits(id = "m", maskUnits = MaskUnits.OBJECT_BOUNDING_BOX, withChild = true)
        val scope = projectionTestScope(doc)
        val resolution =
            MaskProjection.resolve(
                scope = scope,
                mask = MaskValue.None,
                targetBounds = targetBounds,
            )
        assertEquals(MaskResolution.None, resolution)
    }

    @Test
    fun `a Ref pointing at a missing id resolves to None`() {
        val doc = docWithMaskUnits(id = "m", maskUnits = MaskUnits.OBJECT_BOUNDING_BOX, withChild = true)
        val resolution = resolve(doc, MaskValue.Ref("absent"), alwaysLower)
        assertEquals(MaskResolution.None, resolution, "missing id is lenient-ignored")
    }

    // ---- private helper: canonical resolve call --------------------------------

    private fun resolve(
        doc: SvgDocument,
        mask: MaskValue,
        lower: NodeLowering,
    ): MaskResolution {
        val scope = projectionTestScope(doc, lower = lower)
        return MaskProjection.resolve(scope = scope, mask = mask, targetBounds = targetBounds)
    }
}

// ---- file-level private helpers (no local funs) --------------------------------

/** Extract [MaskSpec] from a [MaskResolution], failing informatively if not [MaskResolution.Masked]. */
private fun extractMasked(resolution: MaskResolution): MaskSpec =
    when (resolution) {
        MaskResolution.None -> {
            fail("expected MaskResolution.Masked but got None (stub still active — implement resolve)")
        }

        MaskResolution.Hidden -> {
            fail("expected MaskResolution.Masked but got Hidden")
        }

        is MaskResolution.Masked -> {
            resolution.spec
        }
    }

/**
 * Build a document whose root svg contains a `<mask id=[id]>` with
 * [maskUnits] and optionally a single child [SvgRect].
 */
private fun docWithMaskUnits(
    id: String,
    maskUnits: MaskUnits,
    withChild: Boolean,
): SvgDocument {
    val children =
        if (withChild) {
            persistentListOf(Build.rect(x = 0f, y = 0f, width = 1f, height = 1f))
        } else {
            persistentListOf()
        }
    val mask = Build.mask(children = children, id = id, maskUnits = maskUnits)
    return Build.document(Build.svg(viewBox = null, children = persistentListOf(mask)))
}

/**
 * Build a document whose root svg contains a `<mask id=[id]>` with
 * [maskContentUnits] and a single child rect.
 */
private fun docWithMaskContentUnits(
    id: String,
    maskContentUnits: MaskContentUnits,
): SvgDocument {
    val child = Build.rect(x = 0f, y = 0f, width = 1f, height = 1f)
    val mask =
        Build.mask(
            children = persistentListOf(child),
            id = id,
            maskContentUnits = maskContentUnits,
        )
    return Build.document(Build.svg(viewBox = null, children = persistentListOf(mask)))
}

/** A mask document whose region lengths are authored in `em` units (issue #234). */
private fun docWithEmRegion(
    id: String,
    x: Length,
    y: Length,
    w: Length,
    h: Length,
): SvgDocument {
    val child = Build.rect(x = 0f, y = 0f, width = 1f, height = 1f)
    val mask =
        Build.mask(
            children = persistentListOf(child),
            id = id,
            maskUnits = MaskUnits.USER_SPACE_ON_USE,
            x = x,
            y = y,
            width = w,
            height = h,
        )
    return Build.document(Build.svg(viewBox = null, children = persistentListOf(mask)))
}

/**
 * Build a document whose root svg contains a `<mask id=[id]>` with explicit
 * region `x`/`y`/`w`/`h` Lengths and a single child rect.
 */
private fun docWithExplicitRegion(
    id: String,
    maskUnits: MaskUnits,
    x: Float,
    y: Float,
    w: Float,
    h: Float,
): SvgDocument {
    val child = Build.rect(x = 0f, y = 0f, width = 1f, height = 1f)
    val mask =
        Build.mask(
            children = persistentListOf(child),
            id = id,
            maskUnits = maskUnits,
            x = Length(x, LengthUnit.USER),
            y = Length(y, LengthUnit.USER),
            width = Length(w, LengthUnit.USER),
            height = Length(h, LengthUnit.USER),
        )
    return Build.document(Build.svg(viewBox = null, children = persistentListOf(mask)))
}

/** A minimal [PathLike] stub sufficient for lowering assertions. */
private fun stubPathLike(): PathLike =
    PathLike(
        nodeId = NodeId.mint(),
        ctm = Affine.identity(),
        path =
            PathData(
                persistentListOf(
                    PathCommand.MoveTo(0f, 0f),
                    PathCommand.LineTo(1f, 0f),
                    PathCommand.LineTo(1f, 1f),
                    PathCommand.Close,
                ),
            ),
        fill = ResolvedPaint.None,
        fillRule = FillRule.NonZero,
        stroke = null,
        bounds = Rect(0f, 0f, 1f, 1f),
    )

/** Assert [region] matches the SVG default -10%..120% outset of [bbox]. */
private fun assertRegionMatchesDefault(
    region: Rect,
    bbox: Rect,
    label: String,
) {
    val expectedX = bbox.x - 0.1f * bbox.width
    val expectedY = bbox.y - 0.1f * bbox.height
    val expectedW = 1.2f * bbox.width
    val expectedH = 1.2f * bbox.height
    assertCloseTo(expectedX, region.x, "$label region.x")
    assertCloseTo(expectedY, region.y, "$label region.y")
    assertCloseTo(expectedW, region.width, "$label region.width")
    assertCloseTo(expectedH, region.height, "$label region.height")
}

private fun assertCloseTo(
    expected: Float,
    actual: Float,
    message: String,
    tolerance: Float = 0.001f,
) {
    assertTrue(
        abs(expected - actual) <= tolerance,
        "$message: expected $expected ± $tolerance but got $actual",
    )
}
