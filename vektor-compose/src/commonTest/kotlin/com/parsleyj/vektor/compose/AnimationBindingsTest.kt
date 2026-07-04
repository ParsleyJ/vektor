package com.parsleyj.vektor.compose

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.get
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Pure (non-composition) tests of the [AnimatedVektor] binding fold:
 * collection semantics of [AnimationBindingScope], declaration-order /
 * last-wins application, and the warn-and-skip policy for missing or
 * type-mismatched targets. Runs in the default `jvmTest` (no gating).
 */
class AnimationBindingsTest {
    private fun sampleDoc(): SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                circle(cx = 25f, cy = 50f, r = 10f, id = "dot")
                rect(x = 60f, y = 40f, width = 20f, height = 20f, id = "box")
            }
        }

    private fun collect(block: context(AnimationBindingScope) () -> Unit): List<AttributeBinding<*, *>> {
        val scope = AnimationBindingScope()
        with(scope) { block() }
        return scope.collected
    }

    private fun fold(
        doc: SvgDocument,
        issues: MutableList<SvgIssue> = mutableListOf(),
        block: context(AnimationBindingScope) () -> Unit,
    ): SvgDocument = applyBindings(doc, collect(block), issues::add)

    @Test
    fun direct_binding_by_node_id_edits_value_and_shares_siblings() {
        val doc = sampleDoc()
        val circleId = doc.root.children[0].nodeId
        val untouchedSibling = doc.root.children[1]

        val issues = mutableListOf<SvgIssue>()
        val out = fold(doc, issues) { animate(circleId, SvgCircle.R, 33f) }

        assertEquals(33f, out.get(circleId, SvgCircle.R))
        assertSame(untouchedSibling, out.root.children[1], "untouched sibling must stay reference-equal")
        assertTrue(issues.isEmpty())
    }

    @Test
    fun direct_binding_by_svg_id_edits_value() {
        val doc = sampleDoc()
        val out = fold(doc) { animate("dot", SvgCircle.R, 42f) }
        assertEquals(42f, out.get("dot", SvgCircle.R))
    }

    @Test
    fun transform_binding_reads_current_value() {
        val doc = sampleDoc()
        val out = fold(doc) { animate("dot", SvgCircle.R) { it * 2f } }
        assertEquals(20f, out.get("dot", SvgCircle.R))
    }

    @Test
    fun duplicate_bindings_last_wins() {
        val doc = sampleDoc()
        val out =
            fold(doc) {
                animate("dot", SvgCircle.R, 11f)
                animate("dot", SvgCircle.R, 22f)
            }
        assertEquals(22f, out.get("dot", SvgCircle.R))
    }

    @Test
    fun transform_after_direct_sees_folded_value() {
        val doc = sampleDoc()
        val out =
            fold(doc) {
                animate("dot", SvgCircle.R, 5f)
                animate("dot", SvgCircle.R) { it + 1f }
            }
        assertEquals(6f, out.get("dot", SvgCircle.R))
    }

    @Test
    fun missing_node_id_warns_and_returns_same_instance() {
        val doc = sampleDoc()
        val issues = mutableListOf<SvgIssue>()
        val out = fold(doc, issues) { animate(NodeId.mint(), SvgCircle.R, 99f) }

        assertSame(doc, out, "all-skipped fold must return the base instance")
        assertEquals(1, issues.size)
        assertEquals(Severity.Warning, issues[0].severity)
    }

    @Test
    fun missing_svg_id_warns_and_returns_same_instance() {
        val doc = sampleDoc()
        val issues = mutableListOf<SvgIssue>()
        val out = fold(doc, issues) { animate("nope", SvgCircle.R, 99f) }

        assertSame(doc, out)
        assertEquals(1, issues.size)
        assertEquals(Severity.Warning, issues[0].severity)
    }

    @Test
    fun type_mismatch_warns_skips_and_later_binding_still_applies() {
        val doc = sampleDoc()
        val issues = mutableListOf<SvgIssue>()
        val out =
            fold(doc, issues) {
                // "box" is an SvgRect; the SvgCircle.R lens cannot apply.
                animate("box", SvgCircle.R, 99f)
                animate("box", SvgRect.Width, 44f)
            }

        assertEquals(1, issues.size)
        assertEquals(Severity.Warning, issues[0].severity)
        assertEquals(44f, out.get("box", SvgRect.Width))
    }

    @Test
    fun empty_bindings_return_same_instance() {
        val doc = sampleDoc()
        assertSame(doc, fold(doc) {})
    }

    @Test
    fun scope_reset_drops_prior_batch() {
        val doc = sampleDoc()
        val scope = AnimationBindingScope()
        with(scope) { animate("dot", SvgCircle.R, 77f) }
        scope.reset()
        with(scope) { animate("dot", SvgCircle.R, 12f) }

        assertEquals(1, scope.collected.size)
        val out = applyBindings(doc, scope.collected, {})
        assertEquals(12f, out.get("dot", SvgCircle.R))
    }
}
