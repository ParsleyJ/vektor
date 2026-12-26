package com.parsleyj.vektor.core.paint

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.PatternUnits
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.MaskValue
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.replace
import com.parsleyj.vektor.testsupport.asPathLike
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * `<pattern>` paint-server resolution — tile projection: basic tile
 * contents, tile `<image>` children, and use-expanded shapes inside the tile.
 *
 * Split from the original PatternResolutionTest by scenario; shared fixture
 * helpers live in PatternResolutionTestSupport.kt.
 */
class PatternTileProjectionTest {
    // =========================================================================
    // 2. BASIC TILE — fill url(#pat) with a 2-shape tile
    // =========================================================================

    @Test
    fun `fill url ref to pat with a 2-shape tile resolves to Pattern with tile size 2`() {
        val tileR = Build.rect(x = 0f, y = 0f, width = 10f, height = 10f)
        val tileC = Build.circle(cx = 5f, cy = 5f, r = 3f)
        val doc =
            docWithPattern(
                width = Length(10f, LengthUnit.USER),
                height = Length(10f, LengthUnit.USER),
                tileChildren = listOf(tileR, tileC),
            )
        val resolution = resolvePat(doc)
        val paint = resolution.paint
        val issues = resolution.issues

        assertTrue(issues.isEmpty(), "clean pattern must not warn; got $issues")
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                paint,
                "fill=url(#pat) must resolve to ResolvedPaint.Pattern. " +
                    "FAILS at scaffold: resolvePattern stub returns None.",
            )
        assertEquals(
            2,
            pattern.tile.size,
            "projected tile must contain 2 Renderables.",
        )
    }

    /** @covers SVG11.13.3.02 */
    @Test
    fun `tile Renderable carries localBounds reflecting the child geometry`() {
        val tileChild = Build.rect(x = 1f, y = 2f, width = 4f, height = 3f)
        val doc =
            docWithPattern(
                width = Length(10f, LengthUnit.USER),
                height = Length(10f, LengthUnit.USER),
                tileChildren = listOf(tileChild),
            )
        val paint = resolvePat(doc).paint
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                paint,
                "FAILS at scaffold: resolvePattern stub returns None.",
            )
        val tilePath = asPathLike(pattern.tile.single())
        assertTrue(
            tilePath.localBounds.width >= 4f && tilePath.localBounds.height >= 3f,
            "tile PathLike.localBounds must enclose the 4×3 child geometry.",
        )
    }

    @Test
    fun `tileRect reflects pattern width and height in user-space units`() {
        val doc =
            docWithPattern(
                width = Length(20f, LengthUnit.USER),
                height = Length(15f, LengthUnit.USER),
                patternUnits = PatternUnits.USER_SPACE_ON_USE,
            )
        val paint = resolvePat(doc).paint
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                paint,
                "FAILS at scaffold: resolvePattern stub returns None.",
            )
        assertEquals(20f, pattern.tileRect.width, "tileRect.width must equal 20u")
        assertEquals(15f, pattern.tileRect.height, "tileRect.height must equal 15u")
    }

    @Test
    fun `userSpaceOnUse percentages measure the viewport`() {
        val doc =
            docWithPattern(
                x = Length(5f, LengthUnit.PERCENT),
                y = Length(5f, LengthUnit.PERCENT),
                width = Length(50f, LengthUnit.PERCENT),
                height = Length(50f, LengthUnit.PERCENT),
                patternUnits = PatternUnits.USER_SPACE_ON_USE,
            )
        val pattern = assertIs<ResolvedPaint.Pattern>(resolvePat(doc).paint)
        assertEquals(Rect(10f, 5f, 100f, 50f), pattern.tileRect, "half of the 200 by 100 viewBox")
    }

    @Test
    fun `objectBoundingBox percentages stay fractions of the box`() {
        val half = Length(50f, LengthUnit.PERCENT)
        val doc = docWithPattern(width = half, height = half, patternUnits = PatternUnits.OBJECT_BOUNDING_BOX)
        val pattern = assertIs<ResolvedPaint.Pattern>(resolvePat(doc).paint)
        assertEquals(Rect(0f, 0f, 0.5f, 0.5f), pattern.tileRect)
    }

    // =========================================================================
    // 10. Tile <image> and expanded <use>
    // =========================================================================

    @Test
    fun `pattern tile with an image child projects an image bearing renderable`() {
        // Arrange: tile = [SvgImage with Resolved href]. The image is already
        // resolved (simulating post-loadAssets state).  Construct it directly via
        // Build.image(href = ImageRef.Resolved(...)) so we bypass loadAssets.
        val stubKey = StubKeyForPatternTest(ByteArray(0))
        val tileImage =
            Build.image(
                href = ImageRef.Resolved(key = stubKey, width = 8, height = 8),
                x = 0f,
                y = 0f,
                width = 10f,
                height = 10f,
            )
        val doc =
            docWithPattern(
                width = Length(10f, LengthUnit.USER),
                height = Length(10f, LengthUnit.USER),
                patternUnits = PatternUnits.USER_SPACE_ON_USE,
                tileChildren = listOf(tileImage),
            )

        val resolution = resolvePat(doc)
        val paint = resolution.paint
        val issues = resolution.issues

        assertTrue(issues.isEmpty(), "no issues expected; got $issues")
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                paint,
                "pattern with resolved image tile must project to ResolvedPaint.Pattern",
            )
        assertTrue(
            pattern.tile.isNotEmpty(),
            "projected tile must contain at least one Renderable for the image child; was empty",
        )
        // Assert that the tile contains an ImageLike (proves the tile projection handles SvgImage).
        val hasImageLike =
            pattern.tile.any { r ->
                when (r) {
                    is ImageLike -> true

                    is PathLike,
                    is Container,
                    is TextLike,
                    is SlotMarker,
                    -> false
                }
            }
        assertTrue(
            hasImageLike,
            "tile must contain an ImageLike Renderable for the resolved <image> child; " +
                "tile was ${pattern.tile.map { it::class.simpleName }}",
        )
    }

    @Test
    fun `pattern tile image honors element opacity`() {
        // Arrange: tile = [SvgImage with opacity=0.5]. The image is pre-resolved
        // (simulating post-loadAssets state) so projectTileImage can reach it.
        // projectTileImage currently leaves ImageLike.opacity at 1f (bug: it
        // omits the resolved.opacity field that tilePath/buildTileContainer apply),
        // so this test must fail with expected=0.5 but was=1.0.
        val stubKey = StubKeyForPatternTest(ByteArray(0))
        val tileImage =
            Build.image(
                href = ImageRef.Resolved(key = stubKey, width = 8, height = 8),
                x = 0f,
                y = 0f,
                width = 10f,
                height = 10f,
                style = Style(opacity = 0.5f),
            )
        val doc =
            docWithPattern(
                width = Length(10f, LengthUnit.USER),
                height = Length(10f, LengthUnit.USER),
                patternUnits = PatternUnits.USER_SPACE_ON_USE,
                tileChildren = listOf(tileImage),
            )

        val resolution = resolvePat(doc)
        val paint = resolution.paint
        val issues = resolution.issues

        assertTrue(issues.isEmpty(), "no issues expected; got $issues")
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                paint,
                "pattern with opacity=0.5 image tile must resolve to ResolvedPaint.Pattern",
            )
        val imageLike =
            pattern.tile
                .firstOrNull { r ->
                    when (r) {
                        is ImageLike -> true

                        is PathLike,
                        is Container,
                        is TextLike,
                        is SlotMarker,
                        -> false
                    }
                }.let(::assertNotNull)
        // Cast is safe: the when above confirmed it is ImageLike.
        val imageLikeNode = assertIs<ImageLike>(imageLike)
        assertEquals(
            0.5f,
            imageLikeNode.opacity,
            "ImageLike.opacity must equal the element opacity (0.5f); " +
                "projectTileImage currently drops it, leaving 1f. " +
                "FAILS at current code: expected 0.5 but was 1.0",
        )
    }

    /** @covers SVG11.13.3.03, SVG11.13.3.04, SVG11.13.3.05 */
    @Test
    fun `pattern tile with an expanded shape still tiles with patternUnits userSpaceOnUse`() {
        // Arrange: tile = [SvgRect] (a use-expanded shape, already inlined).
        // After the GREEN change, ExpandUses will replace the tile SvgUse with a shape;
        // here we feed a shape directly to pin that tileRect + transform are unchanged.
        val tileRect = Build.rect(x = 0f, y = 0f, width = 5f, height = 5f)
        val doc =
            docWithPattern(
                width = Length(10f, LengthUnit.USER),
                height = Length(10f, LengthUnit.USER),
                patternUnits = PatternUnits.USER_SPACE_ON_USE,
                tileChildren = listOf(tileRect),
            )

        val resolution = resolvePat(doc)
        val paint = resolution.paint
        val issues = resolution.issues

        // This PASSES at current code already (shape tiles work) and must keep passing.
        // It locks: tileRect = Rect(0,0,10,10) and transform = Affine.identity().
        assertTrue(issues.isEmpty(), "no issues expected; got $issues")
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                paint,
                "shape tile must still resolve to Pattern after the tile-use expansion lands",
            )
        assertEquals(
            Rect(0f, 0f, 10f, 10f),
            pattern.tileRect,
            "tileRect must be unchanged for userSpaceOnUse pattern",
        )
        assertEquals(
            Affine.identity(),
            pattern.transform,
            "transform must be Affine.identity() for userSpaceOnUse with no patternTransform",
        )
    }

    /** @covers SVG11.13.3.02 */
    @Test
    fun `tile children keep their text and their clip path and mask and filter`() {
        val doc =
            docWithPattern(
                tileChildren =
                    listOf(
                        Build.text(y = 10f, runs = persistentListOf(SvgTextRun.Text("A"))),
                        tileSquare(Style(clipPath = ClipPathValue.Ref("c"))),
                        tileSquare(Style(mask = MaskValue.Ref("m"))),
                        tileSquare(Style(filter = FilterValue.Ref("f"))),
                    ),
                definitions =
                    listOf(
                        Build.clipPath(persistentListOf(tileSquare()), id = "c"),
                        Build.mask(persistentListOf(tileSquare()), id = "m"),
                        Build.filter(id = "f", primitives = persistentListOf(FilterPrimitive.GaussianBlur(stdDeviation = 2f))),
                    ),
            )

        val resolution = resolvePat(doc)

        val tile = assertIs<ResolvedPaint.Pattern>(resolution.paint).tile
        assertEquals(4, tile.size, "projected tile children")
        assertIs<TextLike>(tile[0])
        assertNotNull(assertIs<PathLike>(tile[1]).clip, "clip-path")
        assertNotNull(assertIs<Container>(tile[2]).mask, "mask")
        assertNotNull(assertIs<Container>(tile[3]).effect, "filter")
        assertTrue(resolution.issues.isEmpty(), "issues: ${resolution.issues}")
    }

    @Test
    fun `a tile masked by content painted with the same pattern ends with one cyclic warning`() {
        val doc =
            docWithPattern(
                tileChildren = listOf(tileSquare(Style(mask = MaskValue.Ref("m")))),
                definitions = listOf(Build.mask(persistentListOf(tileSquare(Style(fill = Paint.Ref("pat")))), id = "m")),
            )

        val issue = resolvePat(doc).issues.single()

        assertEquals(Severity.Warning, issue.severity)
        assertTrue("cyclic" in issue.message, issue.message)
    }

    @Test
    fun `an image that is not loaded is reported once from inside a tile`() {
        val image = Build.image(ImageRef.Unresolved("missing.png"), width = 5f, height = 5f)
        val doc = docWithPattern(tileChildren = listOf(Build.g(persistentListOf(image))))

        val issue = resolvePat(doc).issues.single()

        assertEquals(Severity.Warning, issue.severity)
        assertTrue("image not loaded" in issue.message, issue.message)
    }
}

/** A square as large as the tile. */
private fun tileSquare(style: Style = Style()): SvgRect = Build.rect(x = 0f, y = 0f, width = 10f, height = 10f, style = style)

/**
 * A minimal [ImageRef.CustomKey] for the tile-image projection tests —
 * distinct from StubKey in [ImageAssetsTest] to avoid any cross-test coupling.
 * Not sealed: any foreign decoder mints its own [ImageRef.CustomKey] subtype,
 * and the built-in renderer treats one it does not recognise as lenient-skip.
 */
private class StubKeyForPatternTest(
    val bytes: ByteArray,
) : ImageRef.CustomKey
