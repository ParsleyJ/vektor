package com.parsleyj.vektor.core

import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertSame

/**
 * RED-phase specification for [ContainerScope.add] (issue #22).
 *
 * Each test drives the **new** `add(Build.<factory>(...))` DSL surface
 * introduced by AC2 of the issue.  The `add` body is `TODO(...)` in the
 * current scaffolding, so every test throws [NotImplementedError] until
 * the GREEN agent implements `node.also(children::add)`.
 *
 * These tests are intentionally independent of the Group-L leaf
 * forwarders (`ContainerScope.circle`, `.rect`, …) that will be
 * deleted during the GREEN phase.  They remain a regression net for
 * the *new* append primitive, not for the old forwarders.
 */
class ContainerAddTest {
    /**
     * `add` must append the node to the container's children list and
     * return the **exact same instance** (not a copy) so the caller
     * can capture the subtype and its [NodeId] in one step.
     */
    @Test
    fun `add appends the node and returns the same instance`() {
        lateinit var built: SvgCircle
        val doc =
            Build.document {
                svg(viewBox = null) {
                    built = add(Build.circle(cx = 5f, cy = 6f, r = 7f))
                }
            }
        assertSame(built, doc.root.children.single())
    }

    /**
     * Multiple `add` calls inside the same scope must preserve
     * declaration order across different node types.
     */
    @Test
    fun `add preserves declaration order across mixed node types`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    add(Build.title("t"))
                    add(Build.rect(x = 0f, y = 0f, width = 1f, height = 1f))
                    add(Build.circle(cx = 0f, cy = 0f, r = 1f))
                }
            }
        assertEquals(
            listOf("SvgTitle", "SvgRect", "SvgCircle"),
            doc.root.children.map { it::class.simpleName },
        )
    }

    /**
     * `add` must return the **precise subtype** `N` (not `SvgNode`),
     * so the compiler allows the result to be assigned directly to a
     * typed variable and its [NodeId] used in subsequent
     * [SvgDocument.set] / [SvgDocument.get] calls without an explicit
     * cast.
     */
    @Test
    fun `add returns the precise subtype so NodeId is reachable end-to-end`() {
        var captured: SvgCircle? = null
        val doc =
            Build.document {
                svg(viewBox = null) {
                    captured = add(Build.circle(cx = 1f, cy = 2f, r = 3f))
                }
            }
        val c = captured.let(::assertNotNull)
        val updated = doc.set(c.nodeId, SvgCircle.R, 9f)
        assertEquals(9f, updated.get(c.nodeId, SvgCircle.R))
    }

    /**
     * The children list produced by `add(...)` inside a DSL block must
     * be structurally equal to the equivalent list passed through the
     * imperative `Build.svg(children = persistentListOf(...))` factory.
     * This bridges the two entry points and guards against `add`
     * silently copying or wrapping the node.
     */
    @Test
    fun `add result equals the equivalent manually-wrapped svg children`() {
        val circ = Build.circle(cx = 4f, cy = 4f, r = 2f)
        val viaImperative = Build.svg(viewBox = null, children = persistentListOf(circ))
        val viaDsl =
            Build
                .document {
                    svg(viewBox = null) { add(circ) }
                }.root
        assertEquals(viaImperative.children, viaDsl.children)
    }

    /**
     * `add` must work inside a nested container (`g { ... }`) as well
     * as at the top `svg` level.  The returned subtype is the same
     * regardless of nesting depth.
     */
    @Test
    fun `add inside a nested g block appends to the inner container`() {
        lateinit var innerCircle: SvgCircle
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g {
                        innerCircle = add(Build.circle(cx = 10f, cy = 10f, r = 5f))
                    }
                }
            }
        val outerChildren = doc.root.children
        assertEquals(1, outerChildren.size)
        val group = assertIs<SvgG>(outerChildren.single())
        assertSame(innerCircle, group.children.single())
    }
}
