package com.parsleyj.vektor.render.internal.outbound

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.render.awaitSkiaRuntime
import com.parsleyj.vektor.render.internal.domain.patternTileGeometry
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class PatternBrushTest {
    @Test
    fun nestedBitmapResolutionFollowsEachBoundedTileAxis() =
        runTest {
            awaitSkiaRuntime()
            assertEquals(listOf(30, 30), nestedBitmapSize(Rect(0f, 0f, 64f, 64f)))
            // 1.5 pixels become 2.
            assertEquals(listOf(40, 40), nestedBitmapSize(Rect(0f, 0f, .5f, .5f)))
            assertEquals(listOf(60, 60), nestedBitmapSize(Rect(0f, 0f, .001f, .001f)))
            // The width limit leaves the outer bitmap a quarter of its pixels.
            assertEquals(listOf(8, 30), nestedBitmapSize(Rect(0f, 0f, 32768f / 3, 1f)))
        }
}

/** Bitmap size for a 10x10 nested tile inside [outer], at three device pixels per unit. */
private fun nestedBitmapSize(outer: Rect): List<Int> {
    var nestedTransform = Affine.identity()
    patternBrush(
        ResolvedPaint.Pattern(persistentListOf(), outer, Affine.identity(), alpha = 1f),
        deviceTransform = Affine.scale(3f, 3f),
    ) { adjustment ->
        nestedTransform = adjustment * drawContext.canvas.deviceMatrix()
    }.close()
    val nested = patternTileGeometry(Rect(0f, 0f, 10f, 10f), Affine.identity(), nestedTransform)
    return listOf(nested.bitmapWidth, nested.bitmapHeight)
}
