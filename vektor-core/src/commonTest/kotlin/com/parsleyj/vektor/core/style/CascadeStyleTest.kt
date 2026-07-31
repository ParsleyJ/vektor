package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.linearGradient
import com.parsleyj.vektor.build.radialGradient
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.title
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgStylable
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.model.attribute
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.CascadeStyle
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.InheritingCascadeStyle
import com.parsleyj.vektor.core.style.StrokeLineCap
import com.parsleyj.vektor.core.style.StrokeLineJoin
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.TextAnchor
import com.parsleyj.vektor.set
import com.parsleyj.vektor.testsupport.TestColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.fail

/**
 * Tests for [InheritingCascadeStyle].
 *
 * All tests drive [InheritingCascadeStyle] directly — no Koin needed.
 * Tests are organised into:
 * - Replacement inheritance (fill, fillOpacity)
 * - Opacity baking (non-inheriting group opacity)
 * - currentColor resolution
 * - Root seeding from [Style.INITIAL]
 * - Copy-on-write / structural sharing
 * - Document validity post-cascade
 */
class CascadeStyleTest {
    private val cascade = InheritingCascadeStyle()

    // Convenience colours
    private val green = Color.Resolved(0f, 0.5f, 0f, 1f)

    /** Narrow to [SvgStylable] without a cast, per the sealed-hierarchy house rule. */
    private fun stylable(node: SvgNode): SvgStylable =
        when (node) {
            is SvgStylable -> node

            is SvgFilter,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            is SvgLinearGradient,
            is SvgRadialGradient,
            is SvgPattern,
            is SvgSolidColor,
            is SvgView,
            -> fail("expected a stylable node, got ${node::class.simpleName}")
        }

    // ---- Replacement inheritance: fill ----------------------------------------

    /** @covers SVG11.6.4.07, SVG11.6.14.01 */
    @Test
    fun `child with unset fill inherits parent fill`() {
        // svg(fill=red) { circle(unset fill) } → circle gets red
        val doc =
            Build.document {
                svg(
                    viewBox = null,
                    style = Style(fill = Paint.Solid(TestColors.RED)),
                ) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style())
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = stylable(out.root.children.single())
        assertEquals(
            Paint.Solid(TestColors.RED),
            child.style.fill,
            "child should inherit parent's red fill",
        )
    }

    @Test
    fun `child explicit fill wins over parent fill`() {
        // svg(fill=red) { circle(fill=blue) } → circle stays blue
        val doc =
            Build.document {
                svg(
                    viewBox = null,
                    style = Style(fill = Paint.Solid(TestColors.RED)),
                ) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style(fill = Paint.Solid(TestColors.BLUE)))
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = stylable(out.root.children.single())
        assertEquals(
            Paint.Solid(TestColors.BLUE),
            child.style.fill,
            "child explicit blue fill must win over parent red",
        )
    }

    @Test
    fun `fillOpacity inherits by replacement not multiplication - unset child gets parent value`() {
        // svg(fillOpacity=0.5) { circle(unset) } → circle.fillOpacity == 0.5
        val doc =
            Build.document {
                svg(
                    viewBox = null,
                    style = Style(fillOpacity = 0.5f),
                ) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style())
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = stylable(out.root.children.single())
        assertEquals(
            0.5f,
            child.style.fillOpacity,
            "child should inherit fillOpacity=0.5 from parent (replacement, not product)",
        )
    }

    @Test
    fun `fillOpacity is replacement not multiplication - child value wins exactly`() {
        // svg(fillOpacity=0.5) { circle(fillOpacity=0.8) } → circle.fillOpacity == 0.8 (not 0.4)
        val doc =
            Build.document {
                svg(
                    viewBox = null,
                    style = Style(fillOpacity = 0.5f),
                ) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style(fillOpacity = 0.8f))
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = stylable(out.root.children.single())
        assertEquals(
            0.8f,
            child.style.fillOpacity,
            "fillOpacity must use replacement (0.8), not multiplication (0.4)",
        )
    }

    // ---- Opacity: non-inheriting compositing alpha ------------------------------
    //
    // SEMANTIC MIGRATION: the cascade baked the ancestor
    // opacity product into each descendant's opacity — exact only while no
    // container could hold overlapping siblings. With <g>, group opacity is
    // true compositing alpha: the cascade keeps each node's OWN value, the
    // projection routes it onto the Renderable, and the renderer saveLayers.
    // (OpacityCompositingTest covers the projection/renderer half.)

    /** @covers SVG11.6.14.02 */
    @Test
    fun `child with unset opacity resolves to 1 regardless of parent`() {
        // svg(opacity=0.5) { circle(unset opacity) } → circle.opacity == 1
        val doc =
            Build.document {
                svg(
                    viewBox = null,
                    style = Style(opacity = 0.5f),
                ) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style())
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = stylable(out.root.children.single())
        assertEquals(
            1f,
            child.style.opacity,
            "opacity does not inherit; the parent's stays on the parent for compositing",
        )
    }

    @Test
    fun `parent and child each keep their own opacity`() {
        // svg(opacity=0.5) { circle(opacity=0.5) } → both stay 0.5; no product.
        val doc =
            Build.document {
                svg(
                    viewBox = null,
                    style = Style(opacity = 0.5f),
                ) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style(opacity = 0.5f))
                }
            }
        val out = cascade(doc, NoopIssueSink)
        assertEquals(0.5f, out.root.style.opacity, "container keeps its own opacity")
        val child = stylable(out.root.children.single())
        assertEquals(
            0.5f,
            child.style.opacity,
            "no multiplicative baking: the renderer's nested layers compose the product",
        )
    }

    @Test
    fun `explicit opacity=1 stays 1 under a translucent parent`() {
        val doc =
            Build.document {
                svg(
                    viewBox = null,
                    style = Style(opacity = 0.5f),
                ) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style(opacity = 1f))
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = stylable(out.root.children.single())
        assertEquals(1f, child.style.opacity)
    }

    // ---- currentColor resolution -----------------------------------------------

    @Test
    fun `fill=CurrentColor resolves to the element's own cascaded color`() {
        // svg(color=red) { circle(fill=CurrentColor) } → circle fill == Paint.Solid(TestColors.RED)
        val doc =
            Build.document {
                svg(
                    viewBox = null,
                    style = Style(color = TestColors.RED),
                ) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style(fill = Paint.CurrentColor))
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = stylable(out.root.children.single())
        assertEquals(
            Paint.Solid(TestColors.RED),
            child.style.fill,
            "fill=currentColor must resolve to the element's own cascaded color",
        )
    }

    @Test
    fun `fill=CurrentColor resolves against element's OWN color when overriding parent color`() {
        // svg(color=red) { circle(color=blue, fill=CurrentColor) } → circle fill == Paint.Solid(TestColors.BLUE)
        val doc =
            Build.document {
                svg(
                    viewBox = null,
                    style = Style(color = TestColors.RED),
                ) {
                    circle(
                        cx = 0f,
                        cy = 0f,
                        r = 1f,
                        style = Style(color = TestColors.BLUE, fill = Paint.CurrentColor),
                    )
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = stylable(out.root.children.single())
        assertEquals(
            Paint.Solid(TestColors.BLUE),
            child.style.fill,
            "fill=currentColor must use the element's OWN cascaded color (blue), not the parent's (red)",
        )
    }

    @Test
    fun `fill=CurrentColor with no color set resolves to INITIAL black`() {
        // svg { circle(fill=CurrentColor) } — no color anywhere → INITIAL black
        val doc =
            Build.document {
                svg(viewBox = null) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style(fill = Paint.CurrentColor))
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = stylable(out.root.children.single())
        assertEquals(
            Paint.Solid(TestColors.BLACK),
            child.style.fill,
            "fill=currentColor with no color declared must resolve to INITIAL black",
        )
    }

    // ---- Root seeding from Style.INITIAL -----------------------------------------

    @Test
    fun `root with no style set has all fields populated from Style INITIAL after cascade`() {
        val doc =
            Build.document {
                svg(viewBox = null)
            }
        val out = cascade(doc, NoopIssueSink)
        val rootStyle = out.root.style
        // Every field must be non-null after cascade (seeded from Style.INITIAL)
        assertEquals(Style.INITIAL.fill, rootStyle.fill, "fill must be populated")
        assertEquals(Style.INITIAL.stroke, rootStyle.stroke, "stroke must be populated")
        assertEquals(Style.INITIAL.strokeWidth, rootStyle.strokeWidth, "strokeWidth must be populated")
        assertEquals(Style.INITIAL.strokeLineCap, rootStyle.strokeLineCap, "strokeLineCap must be populated")
        assertEquals(Style.INITIAL.strokeLineJoin, rootStyle.strokeLineJoin, "strokeLineJoin must be populated")
        assertEquals(Style.INITIAL.strokeMiterLimit, rootStyle.strokeMiterLimit, "strokeMiterLimit must be populated")
        assertEquals(Style.INITIAL.strokeDashArray, rootStyle.strokeDashArray, "strokeDashArray must be populated")
        assertEquals(Style.INITIAL.strokeDashOffset, rootStyle.strokeDashOffset, "strokeDashOffset must be populated")
        assertEquals(Style.INITIAL.fillOpacity, rootStyle.fillOpacity, "fillOpacity must be populated")
        assertEquals(Style.INITIAL.strokeOpacity, rootStyle.strokeOpacity, "strokeOpacity must be populated")
        assertEquals(Style.INITIAL.opacity, rootStyle.opacity, "opacity must be populated")
        assertEquals(Style.INITIAL.fillRule, rootStyle.fillRule, "fillRule must be populated")
        assertEquals(Style.INITIAL.color, rootStyle.color, "color must be populated")
    }

    // ---- Copy-on-write: structural sharing ------------------------------------

    @Test
    fun `fully-populated child node with no CurrentColor is preserved as same instance`() {
        // A document where every stylable node already has a fully-populated Style
        // (every inheritable field set, no CurrentColor) — cascade must return the SAME
        // document/root instances (assertSame on root and child).
        val fullStyle =
            Style(
                fill = Paint.Solid(TestColors.RED),
                stroke = Paint.None,
                strokeWidth = 1f,
                strokeLineCap = StrokeLineCap.Butt,
                strokeLineJoin = StrokeLineJoin.Miter,
                strokeMiterLimit = 4f,
                strokeDashArray = kotlinx.collections.immutable.persistentListOf(),
                strokeDashOffset = 0f,
                fillOpacity = 1f,
                strokeOpacity = 1f,
                opacity = 1f,
                fillRule = FillRule.NonZero,
                color = TestColors.BLACK,
                // clipPath stays null (null IS its initial); clipRule must be
                // concrete for the no-rebuild invariant.
                clipRule = FillRule.NonZero,
                // fontFamily stays null (null IS its initial, the UA face).
                fontSize = 16f,
                fontWeight = 400,
                fontStyle = FontStyle.NORMAL,
                textAnchor = TextAnchor.START,
                letterSpacing = 0f,
                wordSpacing = 0f,
                display = Display.Inline,
                imageRendering = ImageRendering.Smooth,
                shapeRendering = ShapeRendering.GeometricPrecision,
            )
        val doc =
            Build.document {
                svg(viewBox = null, style = fullStyle) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = fullStyle)
                }
            }
        val out = cascade(doc, NoopIssueSink)
        // Both root and child should be reference-equal (no rebuild needed).
        assertSame(
            doc.root,
            out.root,
            "root must be the same instance when all styles are already fully populated",
        )
        assertSame(
            doc.root.children.single(),
            out.root.children.single(),
            "child must be the same instance when style is already fully populated",
        )
    }

    @Test
    fun `sibling that needs no cascade is preserved while needing sibling is rebuilt`() {
        // One sibling has a fully-populated style (preserved); the other has an
        // unset fill (needs inheritance from parent). Only the needy child is rebuilt.
        val fullStyle =
            Style(
                fill = Paint.Solid(TestColors.BLUE),
                stroke = Paint.None,
                strokeWidth = 1f,
                strokeLineCap = StrokeLineCap.Butt,
                strokeLineJoin = StrokeLineJoin.Miter,
                strokeMiterLimit = 4f,
                strokeDashArray = kotlinx.collections.immutable.persistentListOf(),
                strokeDashOffset = 0f,
                fillOpacity = 1f,
                strokeOpacity = 1f,
                opacity = 1f,
                fillRule = FillRule.NonZero,
                color = TestColors.BLACK,
                // clipPath stays null (null IS its initial); clipRule must be
                // concrete for the no-rebuild invariant.
                clipRule = FillRule.NonZero,
                // fontFamily stays null (null IS its initial, the UA face).
                fontSize = 16f,
                fontWeight = 400,
                fontStyle = FontStyle.NORMAL,
                textAnchor = TextAnchor.START,
                letterSpacing = 0f,
                wordSpacing = 0f,
                display = Display.Inline,
                imageRendering = ImageRendering.Smooth,
                shapeRendering = ShapeRendering.GeometricPrecision,
            )
        val doc =
            Build.document {
                svg(
                    viewBox = null,
                    style = Style(fill = Paint.Solid(TestColors.RED)),
                ) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style()) // needs inheritance
                    circle(cx = 1f, cy = 0f, r = 1f, style = fullStyle) // already fully set
                }
            }
        val needyId = doc.root.children[0].nodeId
        val fullId = doc.root.children[1].nodeId
        val originalFull = doc.root.children[1]

        val out = cascade(doc, NoopIssueSink)

        // The needy child should have inherited fill=red
        val needyOut =
            out
                .findById(needyId)
                .let(::assertNotNull)
                .let(::stylable)
        assertEquals(
            Paint.Solid(TestColors.RED),
            needyOut.style.fill,
            "needy child must inherit parent's red fill",
        )
        // The fully-set sibling must be the same instance
        assertSame(
            originalFull,
            out.findById(fullId),
            "fully-populated sibling must be preserved as same instance",
        )
    }

    @Test
    fun `a11y nodes are never replaced - always same instance after cascade`() {
        // SvgTitle is an a11y node: not stylable, must pass through untouched.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(fill = Paint.Solid(TestColors.RED))) {
                    title("Accessibility title")
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style())
                }
            }
        val originalTitle = doc.root.children[0]
        val out = cascade(doc, NoopIssueSink)
        assertSame(
            originalTitle,
            out.root.children[0],
            "a11y title node must always be the same instance after cascade",
        )
    }

    // ---- Gradient stop currentColor ---------------------------------------------

    @Test
    fun `gradient stop currentColor resolves at the definition site`() {
        // resvg pins the DEFINITION-site color (the gradient's ancestor
        // chain), not the color of the element referencing the gradient.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(style = Style(color = green)) {
                        linearGradient(id = "g") {
                            stop(0f, Color.CurrentColor)
                            stop(1f, TestColors.BLUE)
                        }
                    }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val g = assertIs<SvgG>(out.root.children.single())
        val grad = assertIs<SvgLinearGradient>(g.children.single())
        assertEquals(green, grad.stops[0].stopColor, "currentColor rewritten to the cascaded color")
        assertEquals(TestColors.BLUE, grad.stops[1].stopColor, "concrete stop colors untouched")
    }

    @Test
    fun `gradient element's own color attribute wins for its stops`() {
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(color = TestColors.RED)) {
                    linearGradient(id = "g", color = green) {
                        stop(1f, Color.CurrentColor)
                    }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val grad = assertIs<SvgLinearGradient>(out.root.children.single())
        assertEquals(green, grad.stops.single().stopColor)
    }

    @Test
    fun `gradient stop currentColor with no color in scope resolves to INITIAL black`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    radialGradient(id = "g") {
                        stop(1f, Color.CurrentColor)
                    }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val grad = assertIs<SvgRadialGradient>(out.root.children.single())
        assertEquals(TestColors.BLACK, grad.stops.single().stopColor)
    }

    @Test
    fun `gradient without currentColor stops is preserved as the same instance`() {
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(color = green)) {
                    linearGradient(id = "g") {
                        stop(0f, TestColors.RED)
                        stop(1f, TestColors.BLUE)
                    }
                }
            }
        val original = doc.root.children.single()
        val out = cascade(doc, NoopIssueSink)
        assertSame(original, out.root.children.single(), "no rewrite, no rebuild")
    }

    // ---- currentColor on stroke (gap: no stroke unit test existed) ---------------

    @Test
    fun `stroke currentColor resolves to the elements cascaded color`() {
        // svg(color=RED) { circle(stroke=CurrentColor, strokeWidth=1) }
        // → child resolved style.stroke == Paint.Solid(TestColors.RED)
        val doc =
            Build.document {
                svg(
                    viewBox = null,
                    style = Style(color = TestColors.RED),
                ) {
                    circle(
                        cx = 0f,
                        cy = 0f,
                        r = 1f,
                        style = Style(stroke = Paint.CurrentColor, strokeWidth = 1f),
                    )
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = stylable(out.root.children.single())
        assertEquals(
            Paint.Solid(TestColors.RED),
            child.style.stroke,
            "stroke=currentColor must resolve to the element's own cascaded color",
        )
    }

    // ---- Two-level color inheritance through a g element -----------------------

    @Test
    fun `color inherited through a g into a grandchild currentColor fill`() {
        // svg { g(color=GREEN) { circle(fill=CurrentColor) } }
        // → grandchild resolved style.fill == Paint.Solid(GREEN)
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(style = Style(color = TestColors.GREEN)) {
                        circle(cx = 0f, cy = 0f, r = 1f, style = Style(fill = Paint.CurrentColor))
                    }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val gNode = assertIs<SvgG>(out.root.children.single())
        val grandchild = stylable(gNode.children.single())
        assertEquals(
            Paint.Solid(TestColors.GREEN),
            grandchild.style.fill,
            "fill=currentColor in grandchild must resolve to g's cascaded color (two-level inheritance)",
        )
    }

    // ---- Uniform stage shape: accepts an IssueSink, reports nothing -------------

    @Test
    fun `cascade accepts an IssueSink and reports no issues`() {
        // Pins the uniform stage-shape contract (issue #59): CascadeStyle takes
        // the sink to match its peers but currently emits zero issues. A future
        // change that starts reporting from the cascade must trip this guard.
        val recorder = RecordingIssueSink()
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(color = TestColors.RED)) {
                    g(style = Style(fill = Paint.Solid(TestColors.BLUE))) {
                        circle(cx = 0f, cy = 0f, r = 1f, style = Style(fill = Paint.CurrentColor))
                    }
                }
            }

        cascade(doc, recorder)

        assertEquals(
            emptyList(),
            recorder.issues,
            "CascadeStyle must report no issues (uniform shape: takes the sink, ignores it)",
        )
    }

    // ---- Document validity post-cascade ----------------------------------------

    @Test
    fun `post-cascade document is still walkable and index is intact`() {
        // After cascade, walk order must be root → child, and findById must work.
        lateinit var circleNode: SvgCircle
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(fill = Paint.Solid(TestColors.RED))) {
                    circleNode = circle(cx = 0f, cy = 0f, r = 1f, style = Style())
                }
            }
        val circleId = circleNode.nodeId
        val out = cascade(doc, NoopIssueSink)

        // Walk order: root first, then children
        val walked = mutableListOf<NodeId>()
        out.walk { walked.add(it.nodeId) }
        assertEquals(
            listOf(out.root.nodeId, circleId),
            walked,
            "walk order after cascade must be root then child",
        )

        // findById must work on the cascaded child
        val found = out.findById(circleId)
        assertEquals(circleId, found?.nodeId, "findById must find the cascaded child by NodeId")
    }
}

// ---- Test-local helpers ---

/**
 * Assert [value] is not null and return the non-null value.
 * Uses kotlin.test.assertNotNull to avoid `!!`.
 */
private fun <T : Any> assertNotNull(value: T?): T {
    kotlin.test.assertNotNull(value)
    return value
}

/**
 * [IssueSink] that records every reported issue into [issues], for
 * asserting on what a stage emits. An accumulator class (per the house
 * rule) rather than a closure over a mutable `var`.
 */
private class RecordingIssueSink : IssueSink {
    val issues: MutableList<SvgIssue> = mutableListOf()

    override fun report(issue: SvgIssue) {
        issues.add(issue)
    }
}
