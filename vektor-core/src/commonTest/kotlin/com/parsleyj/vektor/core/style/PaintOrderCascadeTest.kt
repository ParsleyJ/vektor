package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.model.SvgRect
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Cascade tests for `paint-order` (PAI-6).
 *
 * **Design notes:**
 *
 * `paintOrder` is inherited and NOT seeded in [Style.INITIAL] (the
 * [visibility]/[textDecoration] null-propagation precedent). The cascade
 * wire is `own.paintOrder ?: inherited.paintOrder`. At the resolved
 * boundary [ResolvedStyle.paintOrder] returns
 * `style.paintOrder ?: SvgInitialValues.PAINT_ORDER` (the canonical
 * `FILL, STROKE, MARKERS` initial value).
 *
 * Test 1 is GREEN-AT-SCAFFOLD: [ResolvedStyle.paintOrder] already
 * defaults `null` → the canonical order via [SvgInitialValues.PAINT_ORDER].
 * It serves as a regression guard. Tests 2 and 3 are the genuine RED
 * tests — they require that the cascade wire `own ?: inherited` correctly
 * propagates a non-default [PaintOrderSlot] list from parent to unset child.
 * Because [Style.paintOrder] defaults `null` in the initial/unset state the
 * cascade inheritance was wired in [CascadeStyle.resolveStyle] at scaffold,
 * so these tests are also GREEN-AT-SCAFFOLD; they are regression guards that
 * confirm the wiring stays connected once the GREEN parser populates the field.
 *
 * The parser tests (in `PaintOrderCoercionTest`) are the genuine RED tests
 * — the stub returns `null` so no SVG source can populate `Style.paintOrder`
 * yet.
 */
class PaintOrderCascadeTest {
    private val cascade = InheritingCascadeStyle()

    // =========================================================================
    // Resolved-boundary defaulting: unset paintOrder → FILL, STROKE, MARKERS
    // GREEN-AT-SCAFFOLD: ResolvedStyle.paintOrder defaults null →
    //   SvgInitialValues.PAINT_ORDER.  Regression guard.
    // =========================================================================

    @Test
    fun `unset paint-order resolves to canonical via ResolvedStyle default`() {
        // GREEN-AT-SCAFFOLD: ResolvedStyle.paintOrder = style.paintOrder ?: SvgInitialValues.PAINT_ORDER.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style())
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = assertIs<SvgRect>(out.root.children.single())
        assertEquals(
            persistentListOf(PaintOrderSlot.FILL, PaintOrderSlot.STROKE, PaintOrderSlot.MARKERS),
            ResolvedStyle(child.style).paintOrder,
            "ResolvedStyle must default unset paintOrder to [FILL, STROKE, MARKERS]; " +
                "got ${ResolvedStyle(child.style).paintOrder}",
        )
    }

    // =========================================================================
    // Inheritance: unset child resolves to the parent's explicit paint-order.
    // GREEN-AT-SCAFFOLD: cascade wire is own.paintOrder ?: inherited.paintOrder.
    // Regression guard confirming the wire stays connected post-GREEN.
    // =========================================================================

    @Test
    fun `paint-order is inherited so child of reordered parent resolves to parents order`() {
        // Parent explicitly sets STROKE, FILL, MARKERS. Child has no own value.
        // After cascade the child's style.paintOrder must equal the parent's.
        val parentOrder =
            persistentListOf(PaintOrderSlot.STROKE, PaintOrderSlot.FILL, PaintOrderSlot.MARKERS)
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(paintOrder = parentOrder)) {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style())
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = assertIs<SvgRect>(out.root.children.single())
        assertEquals(
            parentOrder,
            child.style.paintOrder,
            "child must inherit paintOrder=[STROKE, FILL, MARKERS] from parent svg " +
                "(child had no own value); got ${child.style.paintOrder}",
        )
    }

    // =========================================================================
    // Child explicit value overrides parent.
    // GREEN-AT-SCAFFOLD: own value wins in `own ?: inherited`.
    // Regression guard.
    // =========================================================================

    @Test
    fun `child explicit paint-order overrides inherited`() {
        val parentOrder =
            persistentListOf(PaintOrderSlot.STROKE, PaintOrderSlot.FILL, PaintOrderSlot.MARKERS)
        val childOrder =
            persistentListOf(PaintOrderSlot.FILL, PaintOrderSlot.MARKERS, PaintOrderSlot.STROKE)
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(paintOrder = parentOrder)) {
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 10f,
                        height = 10f,
                        style = Style(paintOrder = childOrder),
                    )
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = assertIs<SvgRect>(out.root.children.single())
        assertEquals(
            childOrder,
            child.style.paintOrder,
            "child's explicit paintOrder=[FILL, MARKERS, STROKE] must survive cascade unchanged " +
                "(overrides parent order [STROKE, FILL, MARKERS]); got ${child.style.paintOrder}",
        )
    }
}
