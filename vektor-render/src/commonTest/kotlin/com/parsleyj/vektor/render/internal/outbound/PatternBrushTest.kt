package com.parsleyj.vektor.render.internal.outbound

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.scene.paint.ResolvedPaint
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
            assertEquals(
                expected = listOf(30, 30),
                actual = nestedBitmapSize(outer = Rect(x = 0f, y = 0f, width = 64f, height = 64f)),
            )
            // 1.5 pixels become 2.
            assertEquals(
                expected = listOf(40, 40),
                actual = nestedBitmapSize(outer = Rect(x = 0f, y = 0f, width = .5f, height = .5f)),
            )
            assertEquals(
                expected = listOf(60, 60),
                actual = nestedBitmapSize(outer = Rect(x = 0f, y = 0f, width = .001f, height = .001f)),
            )
            // The width limit leaves the outer bitmap a quarter of its pixels.
            assertEquals(
                expected = listOf(8, 30),
                actual =
                    nestedBitmapSize(
                        outer =
                            Rect(
                                x = 0f,
                                y = 0f,
                                width =
                                    32768f / 3,
                                height = 1f,
                            ),
                    ),
            )
        }
}

/** Bitmap size for a 10x10 nested tile inside [outer], at three device pixels per unit. */
private fun nestedBitmapSize(outer: Rect): List<Int> {
    var nestedTransform = Affine.identity()
    patternBrush(
        pattern =
            ResolvedPaint.Pattern(
                tile = persistentListOf(),
                tileRect = outer,
                transform = Affine.identity(),
                alpha = 1f,
            ),
        deviceTransform = Affine.scale(sx = 3f, sy = 3f),
    ) { adjustment ->
        nestedTransform = adjustment * drawContext.canvas.deviceMatrix()
    }.close()
    val nested =
        patternTileGeometry(
            tileRect = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
            transform = Affine.identity(),
            deviceTransform = nestedTransform,
        )
    return listOf(nested.bitmapWidth, nested.bitmapHeight)
}
