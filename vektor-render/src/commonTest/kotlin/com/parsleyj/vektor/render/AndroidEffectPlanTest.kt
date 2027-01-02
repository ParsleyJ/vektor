package com.parsleyj.vektor.render

import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.MorphologyOperator
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import com.parsleyj.vektor.render.internal.domain.AndroidEffectPlan
import com.parsleyj.vektor.render.internal.domain.ShadowGeometry
import com.parsleyj.vektor.render.internal.domain.planAndroidEffect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

private val LAYER_BOUNDS = Rect(x = 0f, y = 0f, width = 16f, height = 4f)

/**
 * Specification for [planAndroidEffect], which must:
 *   - branch on `hardwareAccelerated && apiLevel >= 31` → [AndroidEffectPlan.RenderNode]
 *   - map [RenderEffectSpec.Blur.radius] straight-through as (σ, σ) on both paths
 *   - map [RenderEffectSpec.DropShadow] to (σ, σ) + [ShadowGeometry](dx, dy, color)
 */
class AndroidEffectPlanTest {
    // -------------------------------------------------------------------------
    // T0 — Morphology radii end at the layer: a kernel as wide as the layer
    // already reaches every pixel of it.
    // -------------------------------------------------------------------------

    @Test
    fun `T0a morphology radius is at most the layer on each axis`() {
        val plan =
            planAndroidEffect(
                effect = RenderEffectSpec.Morphology(operator = MorphologyOperator.Dilate, rx = 6f, ry = 1_000_000f),
                bounds = LAYER_BOUNDS,
                hardwareAccelerated = false,
                apiLevel = 33,
            )
        val morphology = assertIs<AndroidEffectPlan.Morphology>(value = plan)
        assertEquals(expected = 6f, actual = morphology.rx, message = "a radius inside the layer is kept")
        assertEquals(
            expected = LAYER_BOUNDS.height,
            actual = morphology.ry,
            message = "a radius beyond the layer ends at its height",
        )
    }

    // -------------------------------------------------------------------------
    // T1 — Path selection: parametrised four-way table
    //
    // RenderNode iff hardwareAccelerated=true AND apiLevel>=31; all other
    // combinations must yield OffscreenFallback.
    // -------------------------------------------------------------------------

    @Test
    fun `T1a hardware accelerated and api 31 yields RenderNode`() {
        val plan =
            planAndroidEffect(
                effect = blurSpec(sigma = 4f),
                bounds = LAYER_BOUNDS,
                hardwareAccelerated = true,
                apiLevel = 31,
            )
        assertIs<AndroidEffectPlan.RenderNode>(value = plan)
    }

    @Test
    fun `T1b hardware accelerated and api 30 yields OffscreenFallback`() {
        val plan =
            planAndroidEffect(
                effect = blurSpec(sigma = 4f),
                bounds = LAYER_BOUNDS,
                hardwareAccelerated = true,
                apiLevel = 30,
            )
        assertIs<AndroidEffectPlan.OffscreenFallback>(value = plan)
    }

    @Test
    fun `T1c not hardware accelerated and api 33 yields OffscreenFallback`() {
        val plan =
            planAndroidEffect(
                effect = blurSpec(sigma = 4f),
                bounds = LAYER_BOUNDS,
                hardwareAccelerated = false,
                apiLevel = 33,
            )
        assertIs<AndroidEffectPlan.OffscreenFallback>(value = plan)
    }

    @Test
    fun `T1d not hardware accelerated and api 24 yields OffscreenFallback`() {
        val plan =
            planAndroidEffect(
                effect = blurSpec(sigma = 4f),
                bounds = LAYER_BOUNDS,
                hardwareAccelerated = false,
                apiLevel = 24,
            )
        assertIs<AndroidEffectPlan.OffscreenFallback>(value = plan)
    }

    // -------------------------------------------------------------------------
    // T2 — API boundary: exactly 31 (both sides, hw=true)
    //
    // api=30 → fallback; api=31 → RenderNode.
    // -------------------------------------------------------------------------

    @Test
    fun `T2a api 30 with hardware acceleration yields OffscreenFallback`() {
        val plan =
            planAndroidEffect(
                effect = blurSpec(sigma = 2f),
                bounds = LAYER_BOUNDS,
                hardwareAccelerated = true,
                apiLevel = 30,
            )
        assertIs<AndroidEffectPlan.OffscreenFallback>(value = plan)
    }

    @Test
    fun `T2b api 31 with hardware acceleration yields RenderNode`() {
        val plan =
            planAndroidEffect(
                effect = blurSpec(sigma = 2f),
                bounds = LAYER_BOUNDS,
                hardwareAccelerated = true,
                apiLevel = 31,
            )
        assertIs<AndroidEffectPlan.RenderNode>(value = plan)
    }

    // -------------------------------------------------------------------------
    // T3 — Blur radii are σ straight-through on the RenderNode path
    //
    // Blur(radius=r) → blurRadiusX == r and blurRadiusY == r.
    // The radii are carried as (σ,σ) — no multiplication factor.
    // -------------------------------------------------------------------------

    @Test
    fun `T3a Blur radii carried straight through on RenderNode path`() {
        val sigma = 6.5f
        val plan =
            planAndroidEffect(
                effect = blurSpec(sigma = sigma),
                bounds = LAYER_BOUNDS,
                hardwareAccelerated = true,
                apiLevel = 31,
            )
        val node = assertIs<AndroidEffectPlan.RenderNode>(value = plan)
        assertEquals(
            expected = sigma,
            actual = node.blurRadiusX,
            message = "blurRadiusX should equal σ=$sigma on RenderNode path",
        )
        assertEquals(
            expected = sigma,
            actual = node.blurRadiusY,
            message = "blurRadiusY should equal σ=$sigma on RenderNode path",
        )
    }

    // -------------------------------------------------------------------------
    // T4 — Blur radii are σ straight-through on the OffscreenFallback path
    // -------------------------------------------------------------------------

    @Test
    fun `T4a Blur radii carried straight through on OffscreenFallback path`() {
        val sigma = 3.25f
        val plan =
            planAndroidEffect(
                effect = blurSpec(sigma = sigma),
                bounds = LAYER_BOUNDS,
                hardwareAccelerated = false,
                apiLevel = 24,
            )
        val fallback = assertIs<AndroidEffectPlan.OffscreenFallback>(value = plan)
        assertEquals(
            expected = sigma,
            actual = fallback.blurRadiusX,
            message = "blurRadiusX should equal σ=$sigma on OffscreenFallback path",
        )
        assertEquals(
            expected = sigma,
            actual = fallback.blurRadiusY,
            message = "blurRadiusY should equal σ=$sigma on OffscreenFallback path",
        )
    }

    // -------------------------------------------------------------------------
    // T5 — Blur → shadow is null (both paths)
    // -------------------------------------------------------------------------

    @Test
    fun `T5a Blur on RenderNode path has null shadow`() {
        val plan =
            planAndroidEffect(
                effect = blurSpec(sigma = 5f),
                bounds = LAYER_BOUNDS,
                hardwareAccelerated = true,
                apiLevel = 31,
            )
        val node = assertIs<AndroidEffectPlan.RenderNode>(value = plan)
        assertNull(actual = node.shadow, message = "Blur effect must produce null shadow on RenderNode path")
    }

    @Test
    fun `T5b Blur on OffscreenFallback path has null shadow`() {
        val plan =
            planAndroidEffect(
                effect = blurSpec(sigma = 5f),
                bounds = LAYER_BOUNDS,
                hardwareAccelerated = false,
                apiLevel = 24,
            )
        val fallback = assertIs<AndroidEffectPlan.OffscreenFallback>(value = plan)
        assertNull(actual = fallback.shadow, message = "Blur effect must produce null shadow on OffscreenFallback path")
    }

    // -------------------------------------------------------------------------
    // T6 — DropShadow populates ShadowGeometry on the RenderNode path
    //
    // dx, dy, color carried through; blurRadiusX/Y == σ.
    // -------------------------------------------------------------------------

    @Test
    fun `T6a DropShadow on RenderNode path carries shadow geometry`() {
        val shadowColor = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 0.8f)
        val spec = RenderEffectSpec.DropShadow(dx = 3f, dy = 4f, radius = 2f, color = shadowColor)
        val plan =
            planAndroidEffect(
                effect = spec,
                bounds = LAYER_BOUNDS,
                hardwareAccelerated = true,
                apiLevel = 31,
            )
        val node = assertIs<AndroidEffectPlan.RenderNode>(value = plan)
        val shadow =
            assertNotNull(
                actual = node.shadow,
                message = "shadow must be non-null for a DropShadow effect on RenderNode path",
            )
        assertEquals(expected = 3f, actual = shadow.dx, message = "shadow dx must carry through on RenderNode path")
        assertEquals(expected = 4f, actual = shadow.dy, message = "shadow dy must carry through on RenderNode path")
        assertEquals(
            expected = shadowColor,
            actual = shadow.color,
            message = "shadow color must carry through on RenderNode path",
        )
        assertEquals(
            expected = 2f,
            actual = node.blurRadiusX,
            message = "blurRadiusX should equal σ on RenderNode drop shadow path",
        )
        assertEquals(
            expected = 2f,
            actual = node.blurRadiusY,
            message = "blurRadiusY should equal σ on RenderNode drop shadow path",
        )
    }

    // -------------------------------------------------------------------------
    // T7 — DropShadow populates ShadowGeometry on the OffscreenFallback path
    // -------------------------------------------------------------------------

    @Test
    fun `T7a DropShadow on OffscreenFallback path carries shadow geometry`() {
        val shadowColor = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)
        val spec = RenderEffectSpec.DropShadow(dx = -2f, dy = 5f, radius = 7f, color = shadowColor)
        val plan =
            planAndroidEffect(
                effect = spec,
                bounds = LAYER_BOUNDS,
                hardwareAccelerated = false,
                apiLevel = 24,
            )
        val fallback = assertIs<AndroidEffectPlan.OffscreenFallback>(value = plan)
        val shadow =
            assertNotNull(
                actual = fallback.shadow,
                message = "shadow must be non-null for a DropShadow effect on OffscreenFallback path",
            )
        assertEquals(
            expected = -2f,
            actual = shadow.dx,
            message = "shadow dx must carry through on OffscreenFallback path",
        )
        assertEquals(
            expected = 5f,
            actual = shadow.dy,
            message = "shadow dy must carry through on OffscreenFallback path",
        )
        assertEquals(
            expected = shadowColor,
            actual = shadow.color,
            message = "shadow color must carry through on OffscreenFallback path",
        )
        assertEquals(
            expected = 7f,
            actual = fallback.blurRadiusX,
            message = "blurRadiusX should equal σ on OffscreenFallback drop shadow path",
        )
        assertEquals(
            expected = 7f,
            actual = fallback.blurRadiusY,
            message = "blurRadiusY should equal σ on OffscreenFallback drop shadow path",
        )
    }
}

// ---------------------------------------------------------------------------
// Private fixture builders — hoisted to file-level (no local functions)
// ---------------------------------------------------------------------------

private fun blurSpec(sigma: Float): RenderEffectSpec = RenderEffectSpec.Blur(radius = sigma)
