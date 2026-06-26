package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.model.SvgText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Cascade tests for `direction` (TXT-3 #190).
 *
 * `direction` IS **inherited** — the `letter-spacing`/`visibility`
 * precedent. It is NOT seeded in [Style.INITIAL] (the `textDecoration`/
 * `visibility` null-propagation convention), so `null` propagates through
 * the cascade and [ResolvedStyle.direction] defaults `null` → [Direction.LTR]
 * at the resolved boundary.
 *
 * **What is GREEN-at-scaffold vs RED:**
 * - The cascade already wires `direction = own.direction ?: inherited.direction`
 *   (see [InheritingCascadeStyle.resolveStyle]).
 * - [ResolvedStyle.direction] already defaults `null` → [Direction.LTR].
 *
 * Therefore:
 * - The boundary-default guard (unset → LTR) is GREEN-at-scaffold.
 * - The inheritance test (child of RTL parent resolves to RTL) is
 *   GREEN-at-scaffold because the cascade wiring is already in place.
 * - The child-override test (child LTR under RTL parent) is also
 *   GREEN-at-scaffold.
 *
 * All three tests serve as regression guards that confirm the inheritance
 * contract remains correct throughout implementation (#190 GREEN phase).
 * They also confirm that a direct `Style(direction = ...)` construction
 * reaches the cascade correctly, independently of the parser stub.
 */
class DirectionCascadeTest {
    private val cascade = InheritingCascadeStyle()

    // =========================================================================
    // Resolved-boundary default: unset direction → LTR via ResolvedStyle.
    // GREEN-AT-SCAFFOLD: ResolvedStyle.direction already returns
    //   style.direction ?: SvgInitialValues.DIRECTION (Direction.LTR).
    // Regression guard.
    // =========================================================================

    @Test
    fun `unset direction resolves to LTR at the resolved boundary`() {
        // GREEN-AT-SCAFFOLD: ResolvedStyle defaults null → Direction.LTR.
        val style = Style()
        assertEquals(
            Direction.LTR,
            ResolvedStyle(style).direction,
            "ResolvedStyle must default unset direction to Direction.LTR; " +
                "got ${ResolvedStyle(style).direction}",
        )
    }

    // =========================================================================
    // Inheritance: child of RTL parent inherits RTL.
    // GREEN-AT-SCAFFOLD: cascade wires direction = own.direction ?: inherited.direction.
    // Regression guard.
    // =========================================================================

    @Test
    fun `direction is inherited so child of rtl parent resolves to RTL`() {
        // GREEN-AT-SCAFFOLD: cascade inheritance wire for direction is already in place.
        // Parent <svg> sets direction=RTL; child <text> has Style() (no own direction).
        // After cascade the child's style.direction must be Direction.RTL (inherited).
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(direction = Direction.RTL)) {
                    text(x = 0f, y = 0f, style = Style()) { +"hi" }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = assertIs<SvgText>(out.root.children.single())
        assertEquals(
            Direction.RTL,
            child.style.direction,
            "text must inherit direction=RTL from parent svg; " +
                "got ${child.style.direction}",
        )
    }

    // =========================================================================
    // Child explicit value overrides inherited parent value.
    // GREEN-AT-SCAFFOLD: own wins via the ?: chain in resolveStyle.
    // Regression guard.
    // =========================================================================

    @Test
    fun `child direction LTR overrides inherited RTL from parent`() {
        // GREEN-AT-SCAFFOLD: own.direction ?: inherited.direction → own value wins.
        // Parent sets RTL; child explicitly sets LTR — the child should stay LTR.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(direction = Direction.RTL)) {
                    text(x = 0f, y = 0f, style = Style(direction = Direction.LTR)) { +"hi" }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = assertIs<SvgText>(out.root.children.single())
        assertEquals(
            Direction.LTR,
            child.style.direction,
            "child's own direction=LTR must win over inherited RTL from parent; " +
                "got ${child.style.direction}",
        )
    }
}
