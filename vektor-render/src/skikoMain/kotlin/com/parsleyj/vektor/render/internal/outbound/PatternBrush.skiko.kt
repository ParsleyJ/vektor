package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeShader
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.render.TreeRenderer
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.Matrix33
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

/*
 * Skia-backed pattern brush.
 *
 * Renders the resolved `pattern.tile` once to an offscreen ImageBitmap sized
 * to the tile cell, then wraps the result as a `ShaderBrush` over a Skia
 * `Image.makeShader` with `FilterTileMode.REPEAT` on both axes and
 * `localMatrix = effectiveLocalMatrix(pattern)`.
 *
 * **Coordinate model**: the tile bitmap represents user-space coordinates,
 * additionally scaled by [renderScale] so children fill the whole (possibly
 * higher-resolution) bitmap rather than just their original,
 * pre-`renderScale` footprint. Tile children carry CTMs in that pre-scale
 * user space (already aligned to `tileRect.{width,height} × scaleX/scaleY`
 * BEFORE the `× renderScale` factor below — 1:1 for userSpaceOnUse, or the
 * OBB-bbox pixel footprint for objectBoundingBox); [TreeRenderer.draw] (via [tileRenderer]) places
 * them at those coordinates, and the enclosing `scale(renderScale,
 * renderScale)` grows that footprint to match the bitmap's actual size. The
 * Skia REPEAT mode handles periodicity automatically. The `localMatrix`
 * encodes the tile-start offset plus any OBB/patternTransform, so the shader
 * maps canvas positions back to bitmap coordinates correctly.
 *
 * **Bitmap size**: `max(1, ceil(tileRect.w × scaleX)) × max(1, ceil(tileRect.h × scaleY))`
 * where `scaleX = ||(transform.a, transform.b)|| × renderScale` (the x-column
 * magnitude of `transform`, scaled by the caller's accumulated device-pixel
 * factor — see [renderScale]). For `patternUnits=userSpaceOnUse` with no
 * patternTransform and `renderScale=1` this yields `ceil(tileRect.w) ×
 * ceil(tileRect.h)` (1:1 with user-space units). For
 * `patternUnits=objectBoundingBox` this expands fractions to physical pixel
 * counts (e.g., fraction 0.2 of a 160-unit bbox → 32 pixels).
 *
 * **localMatrix** = `transform × translate(tileRect.x, tileRect.y) × scale(tileRect.w/bitmapW, tileRect.h/bitmapH)`.
 * Skia inverts this to sample the bitmap at the correct position for each
 * canvas pixel. The `Affine.toMatrix33()` private helper (shared with
 * `GradientBrush.skiko.kt`) converts the affine to a Skia `Matrix33`.
 *
 * **patternContentUnits=objectBoundingBox**: the `projectTileChildren` step
 * prepends `contentCtm = scale(bw,bh)` (NO translate) to each tile child's
 * CTM. The translate component of the OBB mapping lives in [ResolvedPaint.Pattern.transform]
 * and is consumed by the `localMatrix` above; including it here too would
 * double-map tile children outside the bitmap for typical bbox positions.
 *
 * Text in the tile: [TreeRenderer.draw] (via [tileRenderer]) is called with `textMeasurer = null`.
 * Text nodes draw nothing in headless tile renders (known limitation;
 * `TODO(follow-up)` — supply a measurer for text-in-pattern support).
 */

/** Maximum tile-bitmap side length in pixels; guards against adversarial SVGs. */
private const val MAX_TILE_PX = 8192

internal actual fun patternBrush(
    pattern: ResolvedPaint.Pattern,
    renderScale: Float,
    tileRenderer: TreeRenderer,
): Brush {
    val tileRect = pattern.tileRect
    val transform = pattern.transform

    // Scale factors from the transform's column magnitudes — the user-space
    // extent of one tile-local unit in each axis — further scaled by the
    // caller's accumulated device-pixel factor so the tile bitmap resolves
    // at the actual on-screen pixel density, not just at the pattern's own
    // local transform.
    val scaleX = sqrt(transform.a * transform.a + transform.b * transform.b) * renderScale
    val scaleY = sqrt(transform.c * transform.c + transform.d * transform.d) * renderScale

    // Tile bitmap dimensions in pixels (at density 1), capped to prevent an
    // adversarial patternTransform/size from allocating an unbounded tile bitmap
    // (the shader still tiles correctly; an overscaled tile just renders at cap resolution).
    val bitmapW = max(1, ceil(tileRect.width * scaleX).toInt()).coerceAtMost(MAX_TILE_PX)
    val bitmapH = max(1, ceil(tileRect.height * scaleY).toInt()).coerceAtMost(MAX_TILE_PX)

    // Render tile children into an offscreen ARGB_8888 bitmap. Children were
    // already aligned (via their CTMs) to the pre-renderScale bitmap
    // footprint `tileRect.{width,height} × scaleX_original/scaleY_original`
    // (1:1 for userSpaceOnUse, or the OBB-bbox pixel footprint for
    // objectBoundingBox). `renderScale` is the ADDITIONAL factor this bitmap
    // just grew by, so scaling children by exactly `renderScale` (not
    // `bitmapW/tileRect.width` — tileRect.width is a tiny OBB *fraction* in
    // the objectBoundingBox case, not the pixel footprint children are
    // aligned to) grows their content to match, instead of leaving them in
    // the original, smaller corner with the rest of the bitmap blank.
    val bitmap = ImageBitmap(bitmapW, bitmapH, ImageBitmapConfig.Argb8888)
    val canvas = Canvas(bitmap)
    CanvasDrawScope().draw(
        density = Density(1f),
        layoutDirection = LayoutDirection.Ltr,
        canvas = canvas,
        size = Size(bitmapW.toFloat(), bitmapH.toFloat()),
    ) {
        scale(renderScale, renderScale, pivot = Offset.Zero) {
            tileRenderer.draw(this, pattern.tile, null, null, null, 1f)
        }
    }

    // localMatrix: maps bitmap pixel (px,py) → user-space canvas position.
    // Derivation: transform × translate(tileRect.x, tileRect.y) × scale(tw/bW, th/bH).
    // Skia inverts this to go canvas → bitmap for sampling.
    val twOverBW = tileRect.width / bitmapW.toFloat()
    val thOverBH = tileRect.height / bitmapH.toFloat()
    val localMatrix =
        transform *
            Affine.translate(tileRect.x, tileRect.y) *
            Affine.scale(twOverBW, thOverBH)

    // Convert the offscreen bitmap to a Skia Image and build a repeating shader.
    val skiaBitmap = bitmap.asSkiaBitmap()
    val skiaImage = Image.makeFromBitmap(skiaBitmap)
    val skiaShader =
        skiaImage.makeShader(
            FilterTileMode.REPEAT,
            FilterTileMode.REPEAT,
            localMatrix.toMatrix33(),
        )
    return object : ShaderBrush() {
        override fun createShader(size: Size): Shader = skiaShader.asComposeShader()
    }
}

/**
 * Row-major 3×3 from the affine `[a c e; b d f; 0 0 1]`.
 *
 * **Gotcha:** [Affine] stores columns `(a b)`, `(c d)`, `(e f)`;
 * Matrix33's vararg is row-major — the interleave below is deliberate.
 *
 * Mirrors the identical private helper in `GradientBrush.skiko.kt`; kept
 * separate so each file is self-contained.
 * TODO(follow-up): consolidate into a shared internal extension.
 */
private fun Affine.toMatrix33(): Matrix33 = Matrix33(a, c, e, b, d, f, 0f, 0f, 1f)
