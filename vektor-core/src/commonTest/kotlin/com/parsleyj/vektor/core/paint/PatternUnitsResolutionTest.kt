package com.parsleyj.vektor.core.paint

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.PatternContentUnits
import com.parsleyj.vektor.core.model.PatternUnits
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.testsupport.asPathLike
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * `<pattern>` paint-server resolution — unit systems (issue #71, groups 3
 * and 4): `patternUnits` objectBoundingBox vs userSpaceOnUse, and
 * `patternContentUnits` objectBoundingBox scaling of tile content.
 *
 * Split from the original PatternResolutionTest by scenario; shared fixture
 * helpers live in PatternResolutionTestSupport.kt.
 */
class PatternUnitsResolutionTest {
    // =========================================================================
    // 3. patternUnits: objectBoundingBox vs userSpaceOnUse
    // =========================================================================

    /** @covers SVG11.13.3.01 */
    @Test
    fun `patternUnits objectBoundingBox - transform folds the bbox map`() {
        // Default patternUnits is OBB; bounds = Rect(10,20,40,30).
        // Expected: transform == translate(10,20) * scale(40,30).
        val doc =
            docWithPattern(
                width = Length(0.25f, LengthUnit.USER),
                height = Length(0.25f, LengthUnit.USER),
                // patternUnits null → defaults to objectBoundingBox
            )
        val bounds = Rect(10f, 20f, 40f, 30f)
        val paint = resolvePat(doc, bounds = bounds).paint
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                paint,
                "FAILS at scaffold: resolvePattern stub returns None.",
            )
        val expectedCtm = Affine.translate(bounds.x, bounds.y) * Affine.scale(bounds.width, bounds.height)
        assertEquals(
            expectedCtm,
            pattern.transform,
            "OBB: transform must be translate(bx,by)*scale(bw,bh). " +
                "FAILS at scaffold: resolvePattern stub returns None.",
        )
    }

    @Test
    fun `patternUnits objectBoundingBox - tileRect carries fraction values`() {
        val bounds = Rect(10f, 20f, 40f, 30f)
        val doc =
            docWithPattern(
                width = Length(0.5f, LengthUnit.USER),
                height = Length(0.25f, LengthUnit.USER),
            )
        val paint = resolvePat(doc, bounds = bounds).paint
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                paint,
                "FAILS at scaffold: resolvePattern stub returns None.",
            )
        assertEquals(0.5f, pattern.tileRect.width, "OBB tileRect.width must be 0.5 fraction")
        assertEquals(0.25f, pattern.tileRect.height, "OBB tileRect.height must be 0.25 fraction")
    }

    @Test
    fun `patternUnits userSpaceOnUse - transform is just patternTransform`() {
        val translate = Affine.translate(3f, 7f)
        val doc =
            docWithPattern(
                width = Length(20f, LengthUnit.USER),
                height = Length(10f, LengthUnit.USER),
                patternUnits = PatternUnits.USER_SPACE_ON_USE,
                patternTransform = translate,
            )
        val paint = resolvePat(doc).paint
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                paint,
                "FAILS at scaffold: resolvePattern stub returns None.",
            )
        assertEquals(
            translate,
            pattern.transform,
            "userSpaceOnUse: transform must equal patternTransform alone. " +
                "FAILS at scaffold: resolvePattern stub returns None.",
        )
    }

    // =========================================================================
    // 4. patternContentUnits objectBoundingBox → tile coords scaled into bbox
    // =========================================================================

    @Test
    fun `patternContentUnits objectBoundingBox scales tile child coords into bbox`() {
        // Tile child: rect (0,0,1,1) in OBB → maps to the full 40×30 host bbox.
        val tileChild = Build.rect(x = 0f, y = 0f, width = 1f, height = 1f)
        val bounds = Rect(10f, 20f, 40f, 30f)
        val doc =
            docWithPattern(
                width = Length(1f, LengthUnit.USER),
                height = Length(1f, LengthUnit.USER),
                patternContentUnits = PatternContentUnits.OBJECT_BOUNDING_BOX,
                tileChildren = listOf(tileChild),
            )
        val paint = resolvePat(doc, bounds = bounds).paint
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                paint,
                "FAILS at scaffold: resolvePattern stub returns None.",
            )
        val tilePath = asPathLike(pattern.tile.single())
        val mappedBounds = tilePath.ctm.apply(tilePath.localBounds)
        assertTrue(
            mappedBounds.width >= 39f,
            "OBB contentUnits: mapped width must approach bbox.w (40).",
        )
        assertTrue(
            mappedBounds.height >= 29f,
            "OBB contentUnits: mapped height must approach bbox.h (30).",
        )
    }
}
