package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.writer.internal.inbound.color
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import com.parsleyj.vektor.scene.projection.Renderable
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Projection / lowering contracts for `feFlood`.
 *
 * Each test builds a document containing a [FilterPrimitive.Flood] via
 * [Build.document] (bypassing the parser entirely), projects it, and
 * asserts on the resulting [RenderEffectSpec.Flood] and the wrapper
 * [Container.bounds].
 *
 * - `primitiveToSpec` for [FilterPrimitive.Flood] folds `flood-opacity` into
 *   the color alpha.
 * - `spreadPadding` for [RenderEffectSpec.Flood] returns (0, 0) because
 *   `feFlood` is a generator (no kernel spread). The bounds lock below
 *   guards this contract.
 *
 * Structure mirrors [FeMorphologyProjectionTest]: `Build.document { svg { filter rect } }`,
 * project via [BasicShapesProjectGeometry], inspect the wrapper [Container].
 */
class FeFloodProjectionTest {
    // ---- T1: primitive → RenderEffectSpec carries the color (forward lock) ---

    /**
     * The wrapper Container must carry a [RenderEffectSpec.Flood] with the exact
     * flood color.
     *
     * FORWARD LOCK: guards that `primitiveToSpec` maps [FilterPrimitive.Flood]
     * to [RenderEffectSpec.Flood] and threads the color.
     */
    @Test
    fun `feFlood primitive projects to a Flood effect carrying the color`() {
        val floodColor = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f) // opaque blue
        val doc = docWithFlood(floodColor = floodColor, floodOpacity = 1f)
        val wrapper = resolveWrapper(doc = doc)
        val effect = assertNotNull(actual = wrapper.effect, message = "wrapper must carry a Flood effect")
        val floodEffect = assertIs<RenderEffectSpec.Flood>(value = effect.singleOp)
        assertTrue(
            actual = abs(x = floodEffect.color.b - 1f) <= 0.0001f,
            message = "Flood effect color must be blue (b≈1); got ${floodEffect.color}",
        )
        assertTrue(
            actual = abs(x = floodEffect.color.r) <= 0.0001f,
            message = "Flood effect color red must be 0; got ${floodEffect.color.r}",
        )
        assertTrue(
            actual = abs(x = floodEffect.color.g) <= 0.0001f,
            message = "Flood effect color green must be 0; got ${floodEffect.color.g}",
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
     * FORWARD LOCK: guards the opacity-fold contract.
     */
    @Test
    fun `feFlood folds flood-opacity into the color alpha`() {
        val doc = docWithFlood(floodColor = Color.Resolved(r = 0f, g = 1f, b = 0f, a = 1f), floodOpacity = 0.5f)
        val wrapper = resolveWrapper(doc = doc)
        val effect = assertNotNull(actual = wrapper.effect, message = "wrapper must carry a Flood effect")
        val floodEffect = assertIs<RenderEffectSpec.Flood>(value = effect.singleOp)
        assertTrue(
            actual = abs(x = floodEffect.color.a - 0.5f) <= 0.001f,
            message = "flood-opacity=0.5 must be folded into color.a; got a=${floodEffect.color.a}",
        )
        assertTrue(
            actual = abs(x = floodEffect.color.g - 1f) <= 0.001f,
            message = "green channel must be preserved (1f); got g=${floodEffect.color.g}",
        )
    }

    // ---- T3: bounds outset to the default SVG filter region -------------------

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
     * `outsetBounds` returns a 10%-of-bbox outset for [RenderEffectSpec.Flood].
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
                                    floodColor = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f),
                                    floodOpacity = 1f,
                                ),
                            ),
                    )
                    rect(
                        x = childX,
                        y = childY,
                        width = childW,
                        height = childH,
                        style = Style(filter = FilterValue.Ref(id = "flood-filter-region")),
                    )
                }
            }

        val wrapper = resolveWrapper(doc = doc)

        assertTrue(
            actual = abs(x = wrapper.bounds.x - expectedX) <= 0.5f,
            message =
                "feFlood Container.bounds.x must be $expectedX (10% outset); " +
                    "got ${wrapper.bounds.x}",
        )
        assertTrue(
            actual = abs(x = wrapper.bounds.y - expectedY) <= 0.5f,
            message =
                "feFlood Container.bounds.y must be $expectedY (10% outset); " +
                    "got ${wrapper.bounds.y}",
        )
        assertTrue(
            actual = abs(x = wrapper.bounds.width - expectedW) <= 0.5f,
            message =
                "feFlood Container.bounds.width must be $expectedW (120% of child); " +
                    "got ${wrapper.bounds.width}",
        )
        assertTrue(
            actual = abs(x = wrapper.bounds.height - expectedH) <= 0.5f,
            message =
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
                style = Style(filter = FilterValue.Ref(id = "flood")),
            )
        }
    }

/** Project [doc] and return the wrapper [Container] that carries the effect. */
private fun resolveWrapper(doc: SvgDocument): Container {
    val pg = BasicShapesProjectGeometry()
    val rootContainer =
        assertIs<Container>(
            value = pg.projectUnculled(doc = doc, onIssue = NoopIssueSink).single(),
            message = "root must project to a Container",
        )
    return assertIs<Container>(
        value = rootContainer.children.single(),
        message = "filtered rect must project to a wrapping Container",
    )
}

/** Convenience: project [doc] using [BasicShapesProjectGeometry] with no viewport. */
private fun BasicShapesProjectGeometry.projectUnculled(
    doc: SvgDocument,
    onIssue: com.parsleyj.vektor.document.IssueSink,
): List<Renderable> = this(doc = doc, viewport = null, onIssue = onIssue)
