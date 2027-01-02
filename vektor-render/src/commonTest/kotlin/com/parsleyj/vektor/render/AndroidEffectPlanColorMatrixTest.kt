package com.parsleyj.vektor.render

import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import com.parsleyj.vektor.render.internal.domain.AndroidEffectPlan
import com.parsleyj.vektor.render.internal.domain.planAndroidEffect
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertIs

/**
 * Android planner tests for [RenderEffectSpec.ColorMatrix].
 *
 * [planAndroidEffect] is already fully implemented for ColorMatrix: it returns
 * [AndroidEffectPlan.ColorMatrix] unconditionally (no hw/api branching). These
 * tests are forward regression locks — they will PASS at the current scaffold
 * and guard the behavior that the ColorMatrix plan is independent of
 * `hardwareAccelerated` / `apiLevel`.
 *
 * The matrix values are forwarded verbatim from [RenderEffectSpec.ColorMatrix.matrix]
 * into [AndroidEffectPlan.ColorMatrix.matrix].
 *
 * Structure mirrors [AndroidEffectPlanTest]: file-level private helpers for
 * fixture building; exhaustive `when` (no `else`) at all dispatch sites.
 */
class AndroidEffectPlanColorMatrixTest {
    // ---- T1: ColorMatrix always plans to AndroidEffectPlan.ColorMatrix -------

    @Test
    fun `color matrix effect plans to a color matrix render node when hardware accelerated`() {
        val spec = colorMatrixSpec(matrix = CHANNEL_SWAP_R_TO_G)
        val plan =
            planAndroidEffect(
                effect = spec,
                bounds = Rect(x = 0f, y = 0f, width = 16f, height = 4f),
                hardwareAccelerated = true,
                apiLevel = 31,
            )
        // A ColorMatrix effect routes to AndroidEffectPlan.ColorMatrix regardless of
        // hw acceleration or API level — no blur radii, no RenderNode/Fallback split.
        assertIs<AndroidEffectPlan.ColorMatrix>(
            value = plan,
            message = "ColorMatrix effect with hw=true/api=31 must plan to AndroidEffectPlan.ColorMatrix",
        )
    }

    @Test
    fun `color matrix effect plans to ColorMatrix even on a software canvas`() {
        // "offscreen fallback" for ColorMatrix means AndroidEffectPlan.ColorMatrix (not
        // OffscreenFallback) — there's no software-path vs RenderNode split for colour
        // matrix transforms; the plan is always ColorMatrix regardless of hw/api.
        val spec = colorMatrixSpec(matrix = CHANNEL_SWAP_R_TO_G)
        val plan =
            planAndroidEffect(
                effect = spec,
                bounds = Rect(x = 0f, y = 0f, width = 16f, height = 4f),
                hardwareAccelerated = false,
                apiLevel = 24,
            )
        assertIs<AndroidEffectPlan.ColorMatrix>(
            value = plan,
            message = "ColorMatrix effect with hw=false/api=24 must also plan to AndroidEffectPlan.ColorMatrix",
        )
    }

    @Test
    fun `color matrix plan matrix is forwarded from the spec`() {
        val spec = colorMatrixSpec(matrix = CHANNEL_SWAP_R_TO_G)
        val plan =
            planAndroidEffect(
                effect = spec,
                bounds = Rect(x = 0f, y = 0f, width = 16f, height = 4f),
                hardwareAccelerated = true,
                apiLevel = 31,
            )
        val cmPlan = assertIs<AndroidEffectPlan.ColorMatrix>(value = plan)
        // The 20 coefficients must be forwarded verbatim — no additional processing.
        val expected = CHANNEL_SWAP_R_TO_G
        expected.forEachIndexed { i, v ->
            val actual = cmPlan.matrix[i]
            val diff = kotlin.math.abs(x = v - actual)
            kotlin.test.assertTrue(
                actual = diff <= 0.0001f,
                message = "plan.matrix[$i]: expected $v got $actual (diff=$diff)",
            )
        }
    }
}

// ---------------------------------------------------------------------------
// File-level private helpers (no local functions)
// ---------------------------------------------------------------------------

/**
 * A channel-swap matrix mapping R input → G output (and setting other channels
 * to zero), useful as a clearly non-identity fixture.
 *
 * Row-major (R, G, B, A rows; 5 elements each — Rr, Rg, Rb, Ra, Rbias):
 *   R' = 0          (no output on R channel)
 *   G' = R_src      (G output gets R input)
 *   B' = 0
 *   A' = A          (alpha pass-through)
 */
private val CHANNEL_SWAP_R_TO_G =
    persistentListOf(
        0f,
        0f,
        0f,
        0f,
        0f, // R row: zero
        1f,
        0f,
        0f,
        0f,
        0f, // G row: G' = R_src
        0f,
        0f,
        0f,
        0f,
        0f, // B row: zero
        0f,
        0f,
        0f,
        1f,
        0f, // A row: pass-through
    )

private fun colorMatrixSpec(matrix: kotlinx.collections.immutable.ImmutableList<Float>): RenderEffectSpec =
    RenderEffectSpec.ColorMatrix(matrix = matrix)
