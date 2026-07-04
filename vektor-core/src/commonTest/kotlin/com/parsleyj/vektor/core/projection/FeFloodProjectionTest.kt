package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Projection / lowering contracts for `feFlood` (issue #202, FLT-5).
 *
 * Each test builds a document containing a [FilterPrimitive.Flood] via
 * [Build.document] (bypassing the parser stub entirely), projects it, and
 * asserts on the resulting [RenderEffectSpec.Flood] and the wrapper
 * [Container.bounds].
 *
 * What's real vs. stubbed:
 * - `primitiveToSpec` for [FilterPrimitive.Flood] is REAL: it correctly folds
 *   `flood-opacity` into the color alpha. All three tests below are therefore
 *   FORWARD LOCKS that verify the projection path works and protect it from
 *   regression.
 * - `spreadPadding` for [RenderEffectSpec.Flood] is REAL: it returns (0, 0)
 *   because `feFlood` is a generator (no kernel spread). The bounds lock below
 *   guards this contract.
 *
 * Structure mirrors [FeMorphologyProjectionTest]: `Build.document { svg { filter rect } }`,
 * project via [BasicShapesProjectGeometry], inspect the wrapper [Container].
 */
class FeFloodProjectionTest {
    // ---- T1: primitive → RenderEffectSpec carries the color (forward lock) ---

    /**
     * `primitiveToSpec` for [FilterPrimitive.Flood] is REAL, so the wrapper
     * Container must carry a [RenderEffectSpec.Flood] with the exact flood color.
     *
     * FORWARD LOCK: passes at scaffold and guards that `primitiveToSpec` maps
     * [FilterPrimitive.Flood] to [RenderEffectSpec.Flood] and threads the color.
     */
    @Test
    fun `feFlood primitive projects to a Flood effect carrying the color`() {
        val floodColor = Color.Resolved(0f, 0f, 1f, 1f) // opaque blue
        val doc = docWithFlood(floodColor = floodColor, floodOpacity = 1f)
        val wrapper = resolveWrapper(doc)
        val effect = assertNotNull(wrapper.effect, "wrapper must carry a Flood effect")
        val floodEffect = assertIs<RenderEffectSpec.Flood>(effect.singleOp)
        assertTrue(
            abs(floodEffect.color.b - 1f) <= 0.0001f,
            "Flood effect color must be blue (b≈1); got ${floodEffect.color}",
        )
        assertTrue(
            abs(floodEffect.color.r) <= 0.0001f,
            "Flood effect color red must be 0; got ${floodEffect.color.r}",
        )
        assertTrue(
            abs(floodEffect.color.g) <= 0.0001f,
            "Flood effect color green must be 0; got ${floodEffect.color.g}",
        )
    }

    // ---- T2: flood-opacity is folded into the color alpha (forward lock) -----

    /**
     * `Flood(color=green a=1, opacity=0.5)` must project to a
     * [RenderEffectSpec.Flood] whose `color.a ≈ 1 * 0.5 = 0.5`.
     *
     * The projection folds `flood-opacity` into the alpha channel before
     * storing it in `RenderEffectSpec.Flood.color` (mirroring DropShadow),
     * so renderers do NOT need to apply flood-opacity separately.
     *
     * FORWARD LOCK: `primitiveToSpec` is REAL and performs this fold.
     * Passes at scaffold and guards the opacity-fold contract.
     */
    @Test
    fun `feFlood folds flood-opacity into the color alpha`() {
        val doc = docWithFlood(floodColor = Color.Resolved(0f, 1f, 0f, 1f), floodOpacity = 0.5f)
        val wrapper = resolveWrapper(doc)
        val effect = assertNotNull(wrapper.effect, "wrapper must carry a Flood effect")
        val floodEffect = assertIs<RenderEffectSpec.Flood>(effect.singleOp)
        assertTrue(
            abs(floodEffect.color.a - 0.5f) <= 0.001f,
            "flood-opacity=0.5 must be folded into color.a; got a=${floodEffect.color.a}",
        )
        assertTrue(
            abs(floodEffect.color.g - 1f) <= 0.001f,
            "green channel must be preserved (1f); got g=${floodEffect.color.g}",
        )
    }

    // ---- T3: bounds outset to the default SVG filter region (RED) -------------

    /**
     * `feFlood` fills the *default SVG filter region*, which is the filtered
     * element's bounding box expanded by 10% on each side
     * (`x=-10% y=-10% width=120% height=120%`).
     *
     * For a 100×100 rect at (50, 50):
     *   - child bbox: Rect(x=50, y=50, w=100, h=100)
     *   - 10% of w/h = 10
     *   - expected filter region: Rect(x=40, y=40, w=120, h=120)
     *
     * Confirmed by the resvg reference: a 160×160 rect floods region (4,4,192,192).
     *
     * RED: `outsetBounds` currently returns 0 for Flood → Container.bounds
     * equals the un-outset child bounds. This test will PASS once the GREEN fix
     * makes `outsetBounds` return a 10%-of-bbox outset for [RenderEffectSpec.Flood].
     */
    @Test
    fun `feFlood outsets bounds to the default filter region`() {
        // Child bbox: 100×100 at (50,50). 10% outset = 10 on each side.
        val childX = 50f
        val childY = 50f
        val childW = 100f
        val childH = 100f

        val expectedX = childX - 0.1f * childW // 40
        val expectedY = childY - 0.1f * childH // 40
        val expectedW = childW * 1.2f // 120
        val expectedH = childH * 1.2f // 120

        val doc =
            Build.document {
                svg(viewBox = null) {
                    filter(
                        id = "flood-filter-region",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.Flood(
                                    floodColor = Color.Resolved(1f, 0f, 0f, 1f),
                                    floodOpacity = 1f,
                                ),
                            ),
                    )
                    rect(
                        x = childX,
                        y = childY,
                        width = childW,
                        height = childH,
                        style = Style(filter = FilterValue.Ref("flood-filter-region")),
                    )
                }
            }

        val wrapper = resolveWrapper(doc)

        assertTrue(
            abs(wrapper.bounds.x - expectedX) <= 0.5f,
            "feFlood Container.bounds.x must be $expectedX (10% outset); " +
                "got ${wrapper.bounds.x}",
        )
        assertTrue(
            abs(wrapper.bounds.y - expectedY) <= 0.5f,
            "feFlood Container.bounds.y must be $expectedY (10% outset); " +
                "got ${wrapper.bounds.y}",
        )
        assertTrue(
            abs(wrapper.bounds.width - expectedW) <= 0.5f,
            "feFlood Container.bounds.width must be $expectedW (120% of child); " +
                "got ${wrapper.bounds.width}",
        )
        assertTrue(
            abs(wrapper.bounds.height - expectedH) <= 0.5f,
            "feFlood Container.bounds.height must be $expectedH (120% of child); " +
                "got ${wrapper.bounds.height}",
        )
    }
}

// ---------------------------------------------------------------------------
// File-level private helpers (no local functions)
// ---------------------------------------------------------------------------

private fun docWithFlood(
    floodColor: Color.Resolved,
    floodOpacity: Float,
): SvgDocument =
    Build.document {
        svg(viewBox = null) {
            filter(
                id = "flood",
                primitives =
                    persistentListOf(
                        FilterPrimitive.Flood(
                            floodColor = floodColor,
                            floodOpacity = floodOpacity,
                        ),
                    ),
            )
            rect(
                x = 0f,
                y = 0f,
                width = 10f,
                height = 10f,
                style = Style(filter = FilterValue.Ref("flood")),
            )
        }
    }

/** Project [doc] and return the wrapper [Container] that carries the effect. */
private fun resolveWrapper(doc: SvgDocument): Container {
    val pg = BasicShapesProjectGeometry()
    val rootContainer =
        assertIs<Container>(
            pg(doc, { false }, NoopIssueSink).single(),
            "root must project to a Container",
        )
    return assertIs<Container>(
        rootContainer.children.single(),
        "filtered rect must project to a wrapping Container",
    )
}

/** Convenience: project [doc] using [BasicShapesProjectGeometry] with no viewport. */
private operator fun BasicShapesProjectGeometry.invoke(
    doc: SvgDocument,
    isSlot: (SvgNode) -> Boolean,
    onIssue: com.parsleyj.vektor.core.IssueSink,
): List<Renderable> = this(doc, isSlot, null, onIssue)
