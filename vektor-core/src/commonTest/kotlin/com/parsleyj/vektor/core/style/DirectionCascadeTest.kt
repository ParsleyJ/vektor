package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.style.Direction
import com.parsleyj.vektor.document.style.ResolvedStyle
import com.parsleyj.vektor.document.style.Style
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import com.parsleyj.vektor.build.document

/**
 * Cascade tests for `direction`.
 *
 * `direction` IS **inherited** — the `letter-spacing`/`visibility`
 * precedent. It is NOT seeded in [Style.INITIAL] (the `textDecoration`/
 * `visibility` null-propagation convention), so `null` propagates through
 * the cascade and [ResolvedStyle.direction] defaults `null` → [Direction.LTR]
 * at the resolved boundary.
 *
 * **How it is wired:**
 * - The cascade wires `direction = own.direction ?: inherited.direction`
 *   (see [InheritingCascadeStyle.resolveStyle]).
 * - [ResolvedStyle.direction] defaults `null` → [Direction.LTR].
 *
 * All three tests serve as regression guards that confirm the inheritance
 * contract remains correct. They also confirm that a direct
 * `Style(direction = ...)` construction reaches the cascade correctly,
 * independently of the parser.
 */
class DirectionCascadeTest {
    private val cascade = InheritingCascadeStyle()

    // =========================================================================
    // Resolved-boundary default: unset direction → LTR via ResolvedStyle.
    // ResolvedStyle.direction returns
    //   style.direction ?: SvgInitialValues.DIRECTION (Direction.LTR).
    // Regression guard.
    // =========================================================================

    @Test
    fun `unset direction resolves to LTR at the resolved boundary`() {
        // ResolvedStyle defaults null → Direction.LTR.
        val style = Style()
        assertEquals(
            expected = Direction.LTR,
            actual = ResolvedStyle(style = style).direction,
            message =
                "ResolvedStyle must default unset direction to Direction.LTR; " +
                    "got ${ResolvedStyle(style = style).direction}",
        )
    }

    // =========================================================================
    // Inheritance: child of RTL parent inherits RTL.
    // The cascade wires direction = own.direction ?: inherited.direction.
    // Regression guard.
    // =========================================================================

    @Test
    fun `direction is inherited so child of rtl parent resolves to RTL`() {
        // Parent <svg> sets direction=RTL; child <text> has Style() (no own direction).
        // After cascade the child's style.direction must be Direction.RTL (inherited).
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(direction = Direction.RTL)) {
                    text(x = 0f, y = 0f, style = Style()) { +"hi" }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = assertIs<SvgText>(value = out.root.children.single())
        assertEquals(
            expected = Direction.RTL,
            actual = child.style.direction,
            message =
                "text must inherit direction=RTL from parent svg; " +
                    "got ${child.style.direction}",
        )
    }

    // =========================================================================
    // Child explicit value overrides inherited parent value.
    // Own wins via the ?: chain in resolveStyle.
    // Regression guard.
    // =========================================================================

    @Test
    fun `child direction LTR overrides inherited RTL from parent`() {
        // own.direction ?: inherited.direction → own value wins.
        // Parent sets RTL; child explicitly sets LTR — the child should stay LTR.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(direction = Direction.RTL)) {
                    text(x = 0f, y = 0f, style = Style(direction = Direction.LTR)) { +"hi" }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = assertIs<SvgText>(value = out.root.children.single())
        assertEquals(
            expected = Direction.LTR,
            actual = child.style.direction,
            message =
                "child's own direction=LTR must win over inherited RTL from parent; " +
                    "got ${child.style.direction}",
        )
    }
}
