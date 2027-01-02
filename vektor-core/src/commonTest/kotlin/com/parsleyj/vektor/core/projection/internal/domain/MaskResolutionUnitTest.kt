package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.MaskContentUnits
import com.parsleyj.vektor.document.model.MaskType
import com.parsleyj.vektor.document.model.MaskUnits
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.scene.projection.MaskSpec
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.core.projection.internal.domain.MaskProjection.MaskResolution
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.MaskValue
import com.parsleyj.vektor.document.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.PI
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Unit contracts for [MaskProjection.project], migrated to the scope-taking
 * overload: driven directly with a test-built
 * [com.parsleyj.vektor.core.projection.internal.domain.ProjectionScope] whose injected
 * `NodeLowering` stubs the mask-child re-entry — no full projection stage
 * required. Mirrors [ClipResolutionUnitTest].
 *
 * Every stub built with [renderedLowering] additionally asserts it is only
 * ever invoked in [com.parsleyj.vektor.core.projection.internal.domain.ProjectionMode.Rendered]
 * — mask children are projected through the FULL entry, per the mode
 * contract stated once on [com.parsleyj.vektor.core.projection.internal.domain.ProjectionScope.lower].
 *
 * Tests cover the [MaskResolution.Masked] and [MaskResolution.Hidden]
 * outcomes of the full resolve path.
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
        val spec = extractMasked(resolution = resolve(doc = doc, mask = MaskValue.Ref(id = "m"), lower = alwaysLower))
        assertRegionMatchesDefault(region = spec.region, bbox = targetBounds, label = "objectBoundingBox default")
    }

    // ---- T6: userSpaceOnUse region ----------------------------------------------

    /** @covers SVG11.14.4.04, SVG11.14.4.09, SVG11.14.4.10 */
    @Test
    fun `userSpaceOnUse mask without a region is the default share of the viewport as if written out`() {
        val viewBox = Rect(x = 50f, y = 20f, width = 200f, height = 100f)
        val measured = Rect(x = 0f, y = 0f, width = viewBox.width, height = viewBox.height)
        val start = Length(value = -10f, unit = LengthUnit.PERCENT)
        val size = Length(value = 120f, unit = LengthUnit.PERCENT)
        val absent = docWithRegion(id = "m", x = null, y = null, w = null, h = null, viewBox = viewBox)
        val written = docWithRegion(id = "m", x = start, y = start, w = size, h = size, viewBox = viewBox)
        val onlySize = docWithRegion(id = "m", x = null, y = null, w = size, h = size, viewBox = viewBox)

        for (doc in listOf(absent, written, onlySize)) {
            assertRegionMatchesDefault(
                region =
                    extractMasked(
                        resolution = resolve(doc = doc, mask = MaskValue.Ref(id = "m"), lower = alwaysLower),
                    ).region,
                bbox = measured,
                label = "of the viewport",
            )
        }
    }

    @Test
    fun `userSpaceOnUse mask without a viewport has the outset of the element whether its region is absent or written out`() {
        val start = Length(value = -10f, unit = LengthUnit.PERCENT)
        val size = Length(value = 120f, unit = LengthUnit.PERCENT)
        val absent = docWithRegion(id = "m", x = null, y = null, w = null, h = null)
        val written = docWithRegion(id = "m", x = start, y = start, w = size, h = size)

        for (doc in listOf(absent, written)) {
            assertRegionMatchesDefault(
                region =
                    extractMasked(
                        resolution = resolve(doc = doc, mask = MaskValue.Ref(id = "m"), lower = alwaysLower),
                    ).region,
                bbox = targetBounds,
                label = "of the element",
            )
        }
    }

    @Test
    fun `em region lengths resolve against the threaded fontSize not a fixed 16`() {
        // userSpaceOnUse region with em lengths must scale by the
        // masked element's cascaded font-size passed to resolve(), not the
        // hardcoded CSS-medium 16. With fontSize=32: x=1em → 32, y=0.5em → 16,
        // w=2em → 64, h=3em → 96. (A fixed 16 would produce 16/8/32/48.)
        val doc =
            docWithRegion(
                id = "m",
                x = Length(value = 1f, unit = LengthUnit.EM),
                y = Length(value = 0.5f, unit = LengthUnit.EM),
                w = Length(value = 2f, unit = LengthUnit.EM),
                h = Length(value = 3f, unit = LengthUnit.EM),
            )
        val scope = projectionTestScope(doc = doc, lower = alwaysLower)
        val spec =
            extractMasked(
                resolution =
                    MaskProjection.project(
                        scope = scope,
                        mask = MaskValue.Ref(id = "m"),
                        targetBounds = targetBounds,
                        fontSize = 32f,
                    ),
            )
        assertCloseTo(expected = 32f, actual = spec.region.x, message = "em region.x at fontSize=32")
        assertCloseTo(expected = 16f, actual = spec.region.y, message = "em region.y at fontSize=32")
        assertCloseTo(expected = 64f, actual = spec.region.width, message = "em region.width at fontSize=32")
        assertCloseTo(expected = 96f, actual = spec.region.height, message = "em region.height at fontSize=32")
    }

    /** @covers SVG11.14.4.04 */
    @Test
    fun `userSpaceOnUse percentages measure the viewport and not the masked element`() {
        val doc =
            docWithRegion(
                id = "m",
                x = Length(value = 50f, unit = LengthUnit.PERCENT),
                y = Length(value = 10f, unit = LengthUnit.PERCENT),
                w = Length(value = 100f, unit = LengthUnit.PERCENT),
                h = Length(value = 100f, unit = LengthUnit.PERCENT),
                viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f),
            )
        val spec = extractMasked(resolution = resolve(doc = doc, mask = MaskValue.Ref(id = "m"), lower = alwaysLower))
        assertEquals(expected = Rect(x = 100f, y = 10f, width = 200f, height = 100f), actual = spec.region)
    }

    @Test
    fun `userSpaceOnUse percentages without a viewport fall back to the masked element`() {
        val full = Length(value = 100f, unit = LengthUnit.PERCENT)
        val doc =
            docWithRegion(
                id = "m",
                x = Length(value = 0f, unit = LengthUnit.USER),
                y = Length(value = 0f, unit = LengthUnit.USER),
                w = full,
                h = full,
            )
        val spec = extractMasked(resolution = resolve(doc = doc, mask = MaskValue.Ref(id = "m"), lower = alwaysLower))
        assertEquals(
            expected = Rect(x = 0f, y = 0f, width = targetBounds.width, height = targetBounds.height),
            actual = spec.region,
        )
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
        val spec = extractMasked(resolution = resolve(doc = doc, mask = MaskValue.Ref(id = "m"), lower = alwaysLower))
        assertCloseTo(expected = 5f, actual = spec.region.x, message = "explicit region.x")
        assertCloseTo(expected = 10f, actual = spec.region.y, message = "explicit region.y")
        assertCloseTo(expected = 80f, actual = spec.region.width, message = "explicit region.width")
        assertCloseTo(expected = 90f, actual = spec.region.height, message = "explicit region.height")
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
        extractMasked(resolution = resolve(doc = doc, mask = MaskValue.Ref(id = "m"), lower = capturingLower))
        assertEquals(expected = 1, actual = capturedTransforms.size, message = "exactly one child must be lowered")
        val ctm = capturedTransforms.single()
        // The child's transform must incorporate scale(bw, bh) and translate(bx, by).
        val bw = targetBounds.width // 40f
        val bh = targetBounds.height // 60f
        val bx = targetBounds.x // 10f
        val by = targetBounds.y // 20f
        assertCloseTo(expected = bw, actual = ctm.a, message = "CTM a (x-scale) must equal bbox width")
        assertCloseTo(expected = bh, actual = ctm.d, message = "CTM d (y-scale) must equal bbox height")
        assertCloseTo(expected = bx, actual = ctm.e, message = "CTM e (x-translate) must equal bbox x")
        assertCloseTo(expected = by, actual = ctm.f, message = "CTM f (y-translate) must equal bbox y")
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
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf(mask)))
        val spec = extractMasked(resolution = resolve(doc = doc, mask = MaskValue.Ref(id = "m"), lower = alwaysLower))
        // Region must be the -10%..120% default of the target bbox, unaffected by skew.
        assertRegionMatchesDefault(region = spec.region, bbox = targetBounds, label = "transform-ignored")
    }

    // ---- T9: maskType flows into MaskSpec ---------------------------------------

    @Test
    fun `luminance mask-type default flows into MaskSpec`() {
        val doc = docWithMaskUnits(id = "m", maskUnits = MaskUnits.OBJECT_BOUNDING_BOX, withChild = true)
        val spec = extractMasked(resolution = resolve(doc = doc, mask = MaskValue.Ref(id = "m"), lower = alwaysLower))
        assertEquals(
            expected = MaskType.LUMINANCE,
            actual = spec.maskType,
            message = "default mask-type must be LUMINANCE",
        )
    }

    @Test
    fun `alpha mask-type on the mask element flows into MaskSpec`() {
        val mask =
            Build.mask(
                children = persistentListOf(Build.rect(x = 0f, y = 0f, width = 1f, height = 1f)),
                id = "m",
                style = Style(maskType = MaskType.ALPHA),
            )
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf(mask)))
        val spec = extractMasked(resolution = resolve(doc = doc, mask = MaskValue.Ref(id = "m"), lower = alwaysLower))
        assertEquals(
            expected = MaskType.ALPHA,
            actual = spec.maskType,
            message = "mask-type=alpha must be reflected in MaskSpec",
        )
    }

    // ---- T10: cycle guard -------------------------------------------------------

    @Test
    fun `a refId already in the visited set resolves to None without invoking the lowering`() {
        // Simulate a cycle: "m" is already in visited (a prior ancestor resolved it).
        val doc = docWithMaskUnits(id = "m", maskUnits = MaskUnits.OBJECT_BOUNDING_BOX, withChild = true)
        val scope = projectionTestScope(doc = doc, visited = setOf(element = "m"))
        val resolution =
            MaskProjection.project(
                scope = scope,
                mask = MaskValue.Ref(id = "m"),
                targetBounds = targetBounds,
            )
        assertEquals(
            expected = MaskResolution.None,
            actual = resolution,
            message = "cycle in visited must short-circuit to None",
        )
    }

    @Test
    fun `a fresh ref adds its id to visited before lowering children`() {
        // After resolving ref "m", visited must contain "m" when the child is lowered.
        val seenVisited = mutableListOf<Set<String>>()
        val doc = docWithMaskUnits(id = "m", maskUnits = MaskUnits.OBJECT_BOUNDING_BOX, withChild = true)
        val scope =
            projectionTestScope(
                doc = doc,
                lower =
                    renderedLowering { _, visited ->
                        seenVisited += visited
                        stubPathLike()
                    },
            )
        MaskProjection.project(scope = scope, mask = MaskValue.Ref(id = "m"), targetBounds = targetBounds)
        assertEquals(
            expected = 1,
            actual = seenVisited.size,
            message = "the single mask child must be lowered exactly once",
        )
        assertTrue(actual = "m" in seenVisited.single(), message = "\"m\" must be in visited when children are lowered")
    }

    // ---- T11: Hidden — empty mask -----------------------------------------------

    @Test
    fun `an empty mask resolves to Hidden`() {
        // A mask with NO children — resolution must be Hidden so the masked element
        // renders nothing (fully-transparent coverage).
        val mask = Build.mask(children = persistentListOf(), id = "m")
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf(mask)))
        val scope = projectionTestScope(doc = doc)
        val resolution =
            MaskProjection.project(
                scope = scope,
                mask = MaskValue.Ref(id = "m"),
                targetBounds = targetBounds,
            )
        assertEquals(
            expected = MaskResolution.Hidden,
            actual = resolution,
            message = "empty mask must resolve to Hidden",
        )
    }

    @Test
    fun `a mask whose only child lowers to null resolves to Hidden`() {
        val doc = docWithMaskUnits(id = "m", maskUnits = MaskUnits.OBJECT_BOUNDING_BOX, withChild = true)
        val droppingLower = renderedLowering { _, _ -> null }
        val resolution = resolve(doc = doc, mask = MaskValue.Ref(id = "m"), lower = droppingLower)
        assertEquals(
            expected = MaskResolution.Hidden,
            actual = resolution,
            message = "all-null lowering must resolve to Hidden",
        )
    }

    // ---- None: lenient corners (regression locks) --------------------------------

    @Test
    fun `a null mask resolves to None without invoking the lowering`() {
        val doc = docWithMaskUnits(id = "m", maskUnits = MaskUnits.OBJECT_BOUNDING_BOX, withChild = true)
        val scope = projectionTestScope(doc = doc)
        val resolution =
            MaskProjection.project(
                scope = scope,
                mask = null,
                targetBounds = targetBounds,
            )
        assertEquals(expected = MaskResolution.None, actual = resolution)
    }

    @Test
    fun `an explicit MaskValue None resolves to None without invoking the lowering`() {
        val doc = docWithMaskUnits(id = "m", maskUnits = MaskUnits.OBJECT_BOUNDING_BOX, withChild = true)
        val scope = projectionTestScope(doc = doc)
        val resolution =
            MaskProjection.project(
                scope = scope,
                mask = MaskValue.None,
                targetBounds = targetBounds,
            )
        assertEquals(expected = MaskResolution.None, actual = resolution)
    }

    @Test
    fun `a Ref pointing at a missing id resolves to None`() {
        val doc = docWithMaskUnits(id = "m", maskUnits = MaskUnits.OBJECT_BOUNDING_BOX, withChild = true)
        val resolution = resolve(doc = doc, mask = MaskValue.Ref(id = "absent"), lower = alwaysLower)
        assertEquals(expected = MaskResolution.None, actual = resolution, message = "missing id is lenient-ignored")
    }

    // ---- private helper: canonical resolve call --------------------------------

    private fun resolve(
        doc: SvgDocument,
        mask: MaskValue,
        lower: NodeLowering,
    ): MaskResolution {
        val scope = projectionTestScope(doc = doc, lower = lower)
        return MaskProjection.project(scope = scope, mask = mask, targetBounds = targetBounds)
    }
}

// ---- file-level private helpers (no local funs) --------------------------------

/** Extract [MaskSpec] from a [MaskResolution], failing informatively if not [MaskResolution.Masked]. */
private fun extractMasked(resolution: MaskResolution): MaskSpec =
    when (resolution) {
        MaskResolution.None -> {
            fail(message = "expected MaskResolution.Masked but got None (stub still active — implement resolve)")
        }

        MaskResolution.Hidden -> {
            fail(message = "expected MaskResolution.Masked but got Hidden")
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
    return Build.document(root = Build.svg(viewBox = null, children = persistentListOf(mask)))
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
    return Build.document(root = Build.svg(viewBox = null, children = persistentListOf(mask)))
}

/** A document with a user-space mask and the authored region lengths, `null` for an absent one. */
private fun docWithRegion(
    id: String,
    x: Length?,
    y: Length?,
    w: Length?,
    h: Length?,
    viewBox: Rect? = null,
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
    return Build.document(root = Build.svg(viewBox = viewBox, children = persistentListOf(mask)))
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
            x = Length(value = x, unit = LengthUnit.USER),
            y = Length(value = y, unit = LengthUnit.USER),
            width = Length(value = w, unit = LengthUnit.USER),
            height = Length(value = h, unit = LengthUnit.USER),
        )
    return Build.document(root = Build.svg(viewBox = null, children = persistentListOf(mask)))
}

/** A minimal [PathLike] stub sufficient for lowering assertions. */
private fun stubPathLike(): PathLike =
    PathLike(
        nodeId = NodeId.mint(),
        ctm = Affine.identity(),
        path =
            PathData(
                commands =
                    persistentListOf(
                        PathCommand.MoveTo(x = 0f, y = 0f),
                        PathCommand.LineTo(x = 1f, y = 0f),
                        PathCommand.LineTo(x = 1f, y = 1f),
                        PathCommand.Close,
                    ),
            ),
        fill = ResolvedPaint.None,
        fillRule = FillRule.NonZero,
        stroke = null,
        bounds = Rect(x = 0f, y = 0f, width = 1f, height = 1f),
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
    assertCloseTo(expected = expectedX, actual = region.x, message = "$label region.x")
    assertCloseTo(expected = expectedY, actual = region.y, message = "$label region.y")
    assertCloseTo(expected = expectedW, actual = region.width, message = "$label region.width")
    assertCloseTo(expected = expectedH, actual = region.height, message = "$label region.height")
}

private fun assertCloseTo(
    expected: Float,
    actual: Float,
    message: String,
    tolerance: Float = 0.001f,
) {
    assertTrue(
        actual = abs(x = expected - actual) <= tolerance,
        message = "$message: expected $expected ± $tolerance but got $actual",
    )
}
