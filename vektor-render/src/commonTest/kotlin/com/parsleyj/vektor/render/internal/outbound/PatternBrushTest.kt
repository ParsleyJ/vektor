package com.parsleyj.vektor.render.internal.outbound

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.render.TreeRenderer
import com.parsleyj.vektor.render.awaitSkiaRuntime
import com.parsleyj.vektor.render.internal.domain.patternTileGeometry
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class PatternBrushTest {
    @Test
    fun theBitmapOfANestedTileFollowsTheOuterBitmapUpToTwiceTheDeviceScale() =
        runTest {
            awaitSkiaRuntime()
            assertEquals(30, nestedBitmapWidth(Rect(0f, 0f, 64f, 64f)))
            // 1.5 pixels become 2.
            assertEquals(40, nestedBitmapWidth(Rect(0f, 0f, .5f, .5f)))
            assertEquals(60, nestedBitmapWidth(Rect(0f, 0f, .001f, .001f)))
            // The width limit leaves the outer bitmap a quarter of its pixels.
            assertEquals(15, nestedBitmapWidth(Rect(0f, 0f, 32768f / 3, 1f)))
        }
}

/** The bitmap width of a 10x10 tile inside an [outer] tile, at three device pixels per unit. */
private fun nestedBitmapWidth(outer: Rect): Int {
    var nestedScale = 0f
    val recorder = TreeRenderer { _, _, _, _, _, initialAmbientScale -> nestedScale = initialAmbientScale }
    patternBrush(
        ResolvedPaint.Pattern(persistentListOf(), outer, Affine.identity(), alpha = 1f),
        renderScale = 3f,
        recorder,
        textMeasurer = null,
        fontResolver = null,
    )
    return patternTileGeometry(Rect(0f, 0f, 10f, 10f), Affine.identity(), nestedScale).bitmapWidth
}
