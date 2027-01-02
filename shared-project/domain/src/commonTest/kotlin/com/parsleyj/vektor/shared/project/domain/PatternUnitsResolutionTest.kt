package com.parsleyj.vektor.shared.project.domain

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.PatternContentUnits
import com.parsleyj.vektor.document.model.PatternUnits
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.testsupport.asPathLike
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * `<pattern>` paint-server resolution — unit systems:
 * `patternUnits` objectBoundingBox vs userSpaceOnUse, and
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
                width = Length(value = 0.25f, unit = LengthUnit.USER),
                height = Length(value = 0.25f, unit = LengthUnit.USER),
                // patternUnits null → defaults to objectBoundingBox
            )
        val bounds = Rect(x = 10f, y = 20f, width = 40f, height = 30f)
        val paint = resolvePat(doc = doc, bounds = bounds).paint
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                value = paint,
                message = "FAILS at scaffold: resolvePattern stub returns None.",
            )
        val expectedCtm =
            Affine.translate(tx = bounds.x, ty = bounds.y) * Affine.scale(sx = bounds.width, sy = bounds.height)
        assertEquals(
            expected = expectedCtm,
            actual = pattern.transform,
            message =
                "OBB: transform must be translate(bx,by)*scale(bw,bh). " +
                    "FAILS at scaffold: resolvePattern stub returns None.",
        )
    }

    @Test
    fun `patternUnits objectBoundingBox - tileRect carries fraction values`() {
        val bounds = Rect(x = 10f, y = 20f, width = 40f, height = 30f)
        val doc =
            docWithPattern(
                width = Length(value = 0.5f, unit = LengthUnit.USER),
                height = Length(value = 0.25f, unit = LengthUnit.USER),
            )
        val paint = resolvePat(doc = doc, bounds = bounds).paint
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                value = paint,
                message = "FAILS at scaffold: resolvePattern stub returns None.",
            )
        assertEquals(
            expected = 0.5f,
            actual = pattern.tileRect.width,
            message = "OBB tileRect.width must be 0.5 fraction",
        )
        assertEquals(
            expected = 0.25f,
            actual = pattern.tileRect.height,
            message = "OBB tileRect.height must be 0.25 fraction",
        )
    }

    @Test
    fun `patternTransform applies in user space after the bounding box map`() {
        val translate = Affine.translate(tx = 5f, ty = 0f)
        val doc =
            docWithPattern(
                width = Length(value = 0.25f, unit = LengthUnit.USER),
                height = Length(value = 0.25f, unit = LengthUnit.USER),
                patternTransform = translate,
            )
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                value = resolvePat(doc = doc, bounds = Rect(x = 10f, y = 20f, width = 40f, height = 30f)).paint,
            )
        assertEquals(
            expected = translate * Affine.translate(tx = 10f, ty = 20f) * Affine.scale(sx = 40f, sy = 30f),
            actual = pattern.transform,
        )
    }

    @Test
    fun `patternUnits userSpaceOnUse - transform is just patternTransform`() {
        val translate = Affine.translate(tx = 3f, ty = 7f)
        val doc =
            docWithPattern(
                width = Length(value = 20f, unit = LengthUnit.USER),
                height = Length(value = 10f, unit = LengthUnit.USER),
                patternUnits = PatternUnits.USER_SPACE_ON_USE,
                patternTransform = translate,
            )
        val paint = resolvePat(doc = doc).paint
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                value = paint,
                message = "FAILS at scaffold: resolvePattern stub returns None.",
            )
        assertEquals(
            expected = translate,
            actual = pattern.transform,
            message =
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
        val bounds = Rect(x = 10f, y = 20f, width = 40f, height = 30f)
        val doc =
            docWithPattern(
                width = Length(value = 1f, unit = LengthUnit.USER),
                height = Length(value = 1f, unit = LengthUnit.USER),
                patternContentUnits = PatternContentUnits.OBJECT_BOUNDING_BOX,
                tileChildren = listOf(element = tileChild),
            )
        val paint = resolvePat(doc = doc, bounds = bounds).paint
        val pattern =
            assertIs<ResolvedPaint.Pattern>(
                value = paint,
                message = "FAILS at scaffold: resolvePattern stub returns None.",
            )
        val tilePath = asPathLike(node = pattern.tile.single())
        val mappedBounds = tilePath.ctm.apply(r = tilePath.localBounds)
        assertTrue(
            actual = mappedBounds.width >= 39f,
            message = "OBB contentUnits: mapped width must approach bbox.w (40).",
        )
        assertTrue(
            actual = mappedBounds.height >= 29f,
            message = "OBB contentUnits: mapped height must approach bbox.h (30).",
        )
    }

    // =========================================================================
    // 5. scaling patternTransform → tile content scaled with the tile
    // =========================================================================

    @Test
    fun `a scaling patternTransform scales the tile children in every unit combination`() {
        // A quarter of the 40x30 host box, in fractions or in user units. The
        // child covers the tile, and the scaled tile is 20x15.
        val fractions = Rect(x = 0f, y = 0f, width = 0.25f, height = 0.25f)
        val userUnits = Rect(x = 0f, y = 0f, width = 10f, height = 7.5f)
        for (units in PatternUnits.entries) {
            val tile =
                when (units) {
                    PatternUnits.OBJECT_BOUNDING_BOX -> fractions
                    PatternUnits.USER_SPACE_ON_USE -> userUnits
                }
            for (contentUnits in PatternContentUnits.entries) {
                val content =
                    when (contentUnits) {
                        PatternContentUnits.OBJECT_BOUNDING_BOX -> fractions
                        PatternContentUnits.USER_SPACE_ON_USE -> userUnits
                    }
                val doc =
                    docWithPattern(
                        width = Length(value = tile.width, unit = LengthUnit.USER),
                        height = Length(value = tile.height, unit = LengthUnit.USER),
                        patternUnits = units,
                        patternContentUnits = contentUnits,
                        patternTransform = Affine.scale(sx = 2f, sy = 2f),
                        tileChildren =
                            listOf(
                                element = Build.rect(x = 0f, y = 0f, width = content.width, height = content.height),
                            ),
                    )
                val pattern = assertIs<ResolvedPaint.Pattern>(value = resolvePat(doc = doc).paint)
                val child = asPathLike(node = pattern.tile.single())
                assertEquals(
                    expected = Rect(x = 0f, y = 0f, width = 20f, height = 15f),
                    actual = child.ctm.apply(r = child.localBounds),
                    message = "patternUnits=$units, patternContentUnits=$contentUnits",
                )
            }
        }
    }
}
