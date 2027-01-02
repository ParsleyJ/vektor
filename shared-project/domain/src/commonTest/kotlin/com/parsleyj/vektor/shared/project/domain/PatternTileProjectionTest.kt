package com.parsleyj.vektor.shared.project.domain

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.PatternUnits
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.replace
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.MaskValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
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
                width = Length(value = 10f, unit = LengthUnit.USER),
                height = Length(value = 10f, unit = LengthUnit.USER),
                tileChildren = listOf(tileR, tileC),
            )
        val resolution = resolvePat(doc = doc)
        val paint = resolution.paint
        val issues = resolution.issues

        assertTrue(actual = issues.isEmpty(), message = "clean pattern must not warn; got $issues")
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                value = paint,
                message =
                    "fill=url(#pat) must resolve to ResolvedPaint.Pattern. " +
                        "FAILS at scaffold: resolvePattern stub returns None.",
            )
        assertEquals(
            expected = 2,
            actual = pattern.tile.size,
            message = "projected tile must contain 2 Renderables.",
        )
    }

    /** @covers SVG11.13.3.02 */
    @Test
    fun `tile Renderable carries localBounds reflecting the child geometry`() {
        val tileChild = Build.rect(x = 1f, y = 2f, width = 4f, height = 3f)
        val doc =
            docWithPattern(
                width = Length(value = 10f, unit = LengthUnit.USER),
                height = Length(value = 10f, unit = LengthUnit.USER),
                tileChildren = listOf(element = tileChild),
            )
        val paint = resolvePat(doc = doc).paint
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                value = paint,
                message = "FAILS at scaffold: resolvePattern stub returns None.",
            )
        val tilePath = asPathLike(node = pattern.tile.single())
        assertTrue(
            actual = tilePath.localBounds.width >= 4f && tilePath.localBounds.height >= 3f,
            message = "tile PathLike.localBounds must enclose the 4×3 child geometry.",
        )
    }

    @Test
    fun `tileRect reflects pattern width and height in user-space units`() {
        val doc =
            docWithPattern(
                width = Length(value = 20f, unit = LengthUnit.USER),
                height = Length(value = 15f, unit = LengthUnit.USER),
                patternUnits = PatternUnits.USER_SPACE_ON_USE,
            )
        val paint = resolvePat(doc = doc).paint
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                value = paint,
                message = "FAILS at scaffold: resolvePattern stub returns None.",
            )
        assertEquals(expected = 20f, actual = pattern.tileRect.width, message = "tileRect.width must equal 20u")
        assertEquals(expected = 15f, actual = pattern.tileRect.height, message = "tileRect.height must equal 15u")
    }

    @Test
    fun `userSpaceOnUse percentages measure the viewport`() {
        val doc =
            docWithPattern(
                x = Length(value = 5f, unit = LengthUnit.PERCENT),
                y = Length(value = 5f, unit = LengthUnit.PERCENT),
                width = Length(value = 50f, unit = LengthUnit.PERCENT),
                height = Length(value = 50f, unit = LengthUnit.PERCENT),
                patternUnits = PatternUnits.USER_SPACE_ON_USE,
            )
        val pattern = assertIs<ResolvedPaint.Pattern>(value = resolvePat(doc = doc).paint)
        assertEquals(
            expected = Rect(x = 10f, y = 5f, width = 100f, height = 50f),
            actual = pattern.tileRect,
            message = "half of the 200 by 100 viewBox",
        )
    }

    @Test
    fun `objectBoundingBox percentages stay fractions of the box`() {
        val half = Length(value = 50f, unit = LengthUnit.PERCENT)
        val doc = docWithPattern(width = half, height = half, patternUnits = PatternUnits.OBJECT_BOUNDING_BOX)
        val pattern = assertIs<ResolvedPaint.Pattern>(value = resolvePat(doc = doc).paint)
        assertEquals(expected = Rect(x = 0f, y = 0f, width = 0.5f, height = 0.5f), actual = pattern.tileRect)
    }

    // =========================================================================
    // 10. Tile <image> and expanded <use>
    // =========================================================================

    @Test
    fun `pattern tile with an image child projects an image bearing renderable`() {
        // Arrange: tile = [SvgImage with Resolved href]. The image is already
        // resolved (simulating post-loadAssets state).  Construct it directly via
        // Build.image(href = ImageRef.Resolved(...)) so we bypass loadAssets.
        val stubKey = StubKeyForPatternTest(bytes = ByteArray(size = 0))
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
                width = Length(value = 10f, unit = LengthUnit.USER),
                height = Length(value = 10f, unit = LengthUnit.USER),
                patternUnits = PatternUnits.USER_SPACE_ON_USE,
                tileChildren = listOf(element = tileImage),
            )

        val resolution = resolvePat(doc = doc)
        val paint = resolution.paint
        val issues = resolution.issues

        assertTrue(actual = issues.isEmpty(), message = "no issues expected; got $issues")
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                value = paint,
                message = "pattern with resolved image tile must project to ResolvedPaint.Pattern",
            )
        assertTrue(
            actual = pattern.tile.isNotEmpty(),
            message = "projected tile must contain at least one Renderable for the image child; was empty",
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
            actual = hasImageLike,
            message =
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
        val stubKey = StubKeyForPatternTest(bytes = ByteArray(size = 0))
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
                width = Length(value = 10f, unit = LengthUnit.USER),
                height = Length(value = 10f, unit = LengthUnit.USER),
                patternUnits = PatternUnits.USER_SPACE_ON_USE,
                tileChildren = listOf(element = tileImage),
            )

        val resolution = resolvePat(doc = doc)
        val paint = resolution.paint
        val issues = resolution.issues

        assertTrue(actual = issues.isEmpty(), message = "no issues expected; got $issues")
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                value = paint,
                message = "pattern with opacity=0.5 image tile must resolve to ResolvedPaint.Pattern",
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
                }.let(block = ::assertNotNull)
        // Cast is safe: the when above confirmed it is ImageLike.
        val imageLikeNode = assertIs<ImageLike>(value = imageLike)
        assertEquals(
            expected = 0.5f,
            actual = imageLikeNode.opacity,
            message =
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
                width = Length(value = 10f, unit = LengthUnit.USER),
                height = Length(value = 10f, unit = LengthUnit.USER),
                patternUnits = PatternUnits.USER_SPACE_ON_USE,
                tileChildren = listOf(element = tileRect),
            )

        val resolution = resolvePat(doc = doc)
        val paint = resolution.paint
        val issues = resolution.issues

        // This PASSES at current code already (shape tiles work) and must keep passing.
        // It locks: tileRect = Rect(0,0,10,10) and transform = Affine.identity().
        assertTrue(actual = issues.isEmpty(), message = "no issues expected; got $issues")
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                value = paint,
                message = "shape tile must still resolve to Pattern after the tile-use expansion lands",
            )
        assertEquals(
            expected = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
            actual = pattern.tileRect,
            message = "tileRect must be unchanged for userSpaceOnUse pattern",
        )
        assertEquals(
            expected = Affine.identity(),
            actual = pattern.transform,
            message = "transform must be Affine.identity() for userSpaceOnUse with no patternTransform",
        )
    }

    /** @covers SVG11.13.3.02 */
    @Test
    fun `tile children keep their text and their clip path and mask and filter`() {
        val doc =
            docWithPattern(
                tileChildren =
                    listOf(
                        Build.text(y = 10f, runs = persistentListOf(SvgTextRun.Text(content = "A"))),
                        tileSquare(style = Style(clipPath = ClipPathValue.Ref(id = "c"))),
                        tileSquare(style = Style(mask = MaskValue.Ref(id = "m"))),
                        tileSquare(style = Style(filter = FilterValue.Ref(id = "f"))),
                    ),
                definitions =
                    listOf(
                        Build.clipPath(children = persistentListOf(tileSquare()), id = "c"),
                        Build.mask(children = persistentListOf(tileSquare()), id = "m"),
                        Build.filter(
                            id = "f",
                            primitives = persistentListOf(FilterPrimitive.GaussianBlur(stdDeviation = 2f)),
                        ),
                    ),
            )

        val resolution = resolvePat(doc = doc)

        val tile = assertIs<ResolvedPaint.Pattern>(value = resolution.paint).tile
        assertEquals(expected = 4, actual = tile.size, message = "projected tile children")
        assertIs<TextLike>(value = tile[0])
        assertNotNull(actual = assertIs<PathLike>(value = tile[1]).clip, message = "clip-path")
        assertNotNull(actual = assertIs<Container>(value = tile[2]).mask, message = "mask")
        assertNotNull(actual = assertIs<Container>(value = tile[3]).effect, message = "filter")
        assertTrue(actual = resolution.issues.isEmpty(), message = "issues: ${resolution.issues}")
    }

    @Test
    fun `a tile masked by content painted with the same pattern ends with one cyclic warning`() {
        val doc =
            docWithPattern(
                tileChildren = listOf(element = tileSquare(style = Style(mask = MaskValue.Ref(id = "m")))),
                definitions =
                    listOf(
                        element =
                            Build.mask(
                                children = persistentListOf(tileSquare(style = Style(fill = Paint.Ref(id = "pat")))),
                                id = "m",
                            ),
                    ),
            )

        val issue = resolvePat(doc = doc).issues.single()

        assertEquals(expected = Severity.Warning, actual = issue.severity)
        assertTrue(actual = "cyclic" in issue.message, message = issue.message)
    }

    @Test
    fun `an image that is not loaded is reported once from inside a tile`() {
        val image = Build.image(href = ImageRef.Unresolved(href = "missing.png"), width = 5f, height = 5f)
        val doc = docWithPattern(tileChildren = listOf(element = Build.g(children = persistentListOf(image))))

        val issue = resolvePat(doc = doc).issues.single()

        assertEquals(expected = Severity.Warning, actual = issue.severity)
        assertTrue(actual = "image not loaded" in issue.message, message = issue.message)
    }
}

/** A square as large as the tile. */
private fun tileSquare(style: Style = Style()): SvgRect =
    Build.rect(x = 0f, y = 0f, width = 10f, height = 10f, style = style)

/**
 * A minimal [ImageRef.CustomKey] for the tile-image projection tests —
 * distinct from StubKey in [ImageAssetsTest] to avoid any cross-test coupling.
 * Not sealed: any foreign decoder mints its own [ImageRef.CustomKey] subtype,
 * and the built-in renderer treats one it does not recognise as lenient-skip.
 */
private class StubKeyForPatternTest(
    val bytes: ByteArray,
) : ImageRef.CustomKey
