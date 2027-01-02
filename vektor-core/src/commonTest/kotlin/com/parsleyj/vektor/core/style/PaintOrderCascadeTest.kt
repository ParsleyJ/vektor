package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.style.PaintOrderSlot
import com.parsleyj.vektor.document.style.ResolvedStyle
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import com.parsleyj.vektor.build.document

/**
 * Cascade tests for `paint-order`.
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
 * Test 1 pins the resolved boundary: [ResolvedStyle.paintOrder] defaults
 * `null` → the canonical order via [SvgInitialValues.PAINT_ORDER].
 * Tests 2 and 3 require that the cascade wire `own ?: inherited` correctly
 * propagates a non-default [PaintOrderSlot] list from parent to unset child.
 * All three are regression guards that confirm the wiring in
 * [CascadeStyle.resolveStyle] stays connected.
 *
 * The parser tests (in `PaintOrderCoercionTest`) cover populating
 * `Style.paintOrder` from SVG source.
 */
class PaintOrderCascadeTest {
    private val cascade = InheritingCascadeStyle()

    // =========================================================================
    // Resolved-boundary defaulting: unset paintOrder → FILL, STROKE, MARKERS
    // ResolvedStyle.paintOrder defaults null →
    //   SvgInitialValues.PAINT_ORDER.  Regression guard.
    // =========================================================================

    @Test
    fun `unset paint-order resolves to canonical via ResolvedStyle default`() {
        // ResolvedStyle.paintOrder = style.paintOrder ?: SvgInitialValues.PAINT_ORDER.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style())
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = assertIs<SvgRect>(value = out.root.children.single())
        assertEquals(
            expected = persistentListOf(PaintOrderSlot.FILL, PaintOrderSlot.STROKE, PaintOrderSlot.MARKERS),
            actual = ResolvedStyle(style = child.style).paintOrder,
            message =
                "ResolvedStyle must default unset paintOrder to [FILL, STROKE, MARKERS]; " +
                    "got ${ResolvedStyle(style = child.style).paintOrder}",
        )
    }

    // =========================================================================
    // Inheritance: unset child resolves to the parent's explicit paint-order.
    // The cascade wire is own.paintOrder ?: inherited.paintOrder.
    // Regression guard confirming the wire stays connected.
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
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = assertIs<SvgRect>(value = out.root.children.single())
        assertEquals(
            expected = parentOrder,
            actual = child.style.paintOrder,
            message =
                "child must inherit paintOrder=[STROKE, FILL, MARKERS] from parent svg " +
                    "(child had no own value); got ${child.style.paintOrder}",
        )
    }

    // =========================================================================
    // Child explicit value overrides parent.
    // Own value wins in `own ?: inherited`.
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
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = assertIs<SvgRect>(value = out.root.children.single())
        assertEquals(
            expected = childOrder,
            actual = child.style.paintOrder,
            message =
                "child's explicit paintOrder=[FILL, MARKERS, STROKE] must survive cascade unchanged " +
                    "(overrides parent order [STROKE, FILL, MARKERS]); got ${child.style.paintOrder}",
        )
    }
}
