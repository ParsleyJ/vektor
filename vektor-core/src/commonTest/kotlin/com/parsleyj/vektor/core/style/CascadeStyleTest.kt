package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.linearGradient
import com.parsleyj.vektor.build.radialGradient
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.title
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgLinearGradient
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgRadialGradient
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.model.SvgStylable
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Display
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.FontStyle
import com.parsleyj.vektor.document.style.ImageRendering
import com.parsleyj.vektor.document.style.ShapeRendering
import com.parsleyj.vektor.document.style.StrokeLineCap
import com.parsleyj.vektor.document.style.StrokeLineJoin
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TextAnchor
import com.parsleyj.vektor.core.style.internal.domain.CascadeStyle
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.testsupport.TestColors
import com.parsleyj.vektor.testsupport.svgDoc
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
    private val green = Color.Resolved(r = 0f, g = 0.5f, b = 0f, a = 1f)

    /** @covers SVG11.6.4.07, SVG11.6.14.01 */
    @Test
    fun `child with unset fill inherits parent fill`() {
        // svg(fill=red) { circle(unset fill) } → circle gets red
        val doc =
            svgDoc(style = Style(fill = Paint.Solid(color = TestColors.RED))) {
                circle(cx = 0f, cy = 0f, r = 1f, style = Style())
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = stylable(node = out.root.children.single())
        assertEquals(
            expected = Paint.Solid(color = TestColors.RED),
            actual = child.style.fill,
            message = "child should inherit parent's red fill",
        )
    }

    // ---- Replacement inheritance: fill ----------------------------------------

    @Test
    fun `child explicit fill wins over parent fill`() {
        // svg(fill=red) { circle(fill=blue) } → circle stays blue
        val doc =
            svgDoc(style = Style(fill = Paint.Solid(color = TestColors.RED))) {
                circle(cx = 0f, cy = 0f, r = 1f, style = Style(fill = Paint.Solid(color = TestColors.BLUE)))
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = stylable(node = out.root.children.single())
        assertEquals(
            expected = Paint.Solid(color = TestColors.BLUE),
            actual = child.style.fill,
            message = "child explicit blue fill must win over parent red",
        )
    }

    @Test
    fun `fillOpacity inherits by replacement not multiplication - unset child gets parent value`() {
        // svg(fillOpacity=0.5) { circle(unset) } → circle.fillOpacity == 0.5
        val doc =
            svgDoc(style = Style(fillOpacity = 0.5f)) {
                circle(cx = 0f, cy = 0f, r = 1f, style = Style())
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = stylable(node = out.root.children.single())
        assertEquals(
            expected = 0.5f,
            actual = child.style.fillOpacity,
            message = "child should inherit fillOpacity=0.5 from parent (replacement, not product)",
        )
    }

    @Test
    fun `fillOpacity is replacement not multiplication - child value wins exactly`() {
        // svg(fillOpacity=0.5) { circle(fillOpacity=0.8) } → circle.fillOpacity == 0.8 (not 0.4)
        val doc =
            svgDoc(style = Style(fillOpacity = 0.5f)) {
                circle(cx = 0f, cy = 0f, r = 1f, style = Style(fillOpacity = 0.8f))
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = stylable(node = out.root.children.single())
        assertEquals(
            expected = 0.8f,
            actual = child.style.fillOpacity,
            message = "fillOpacity must use replacement (0.8), not multiplication (0.4)",
        )
    }

    /** @covers SVG11.6.14.02 */
    @Test
    fun `child with unset opacity resolves to 1 regardless of parent`() {
        // svg(opacity=0.5) { circle(unset opacity) } → circle.opacity == 1
        val doc =
            svgDoc(style = Style(opacity = 0.5f)) {
                circle(cx = 0f, cy = 0f, r = 1f, style = Style())
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = stylable(node = out.root.children.single())
        assertEquals(
            expected = 1f,
            actual = child.style.opacity,
            message = "opacity does not inherit; the parent's stays on the parent for compositing",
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

    @Test
    fun `parent and child each keep their own opacity`() {
        // svg(opacity=0.5) { circle(opacity=0.5) } → both stay 0.5; no product.
        val doc =
            svgDoc(style = Style(opacity = 0.5f)) {
                circle(cx = 0f, cy = 0f, r = 1f, style = Style(opacity = 0.5f))
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        assertEquals(expected = 0.5f, actual = out.root.style.opacity, message = "container keeps its own opacity")
        val child = stylable(node = out.root.children.single())
        assertEquals(
            expected = 0.5f,
            actual = child.style.opacity,
            message = "no multiplicative baking: the renderer's nested layers compose the product",
        )
    }

    @Test
    fun `explicit opacity=1 stays 1 under a translucent parent`() {
        val doc =
            svgDoc(style = Style(opacity = 0.5f)) {
                circle(cx = 0f, cy = 0f, r = 1f, style = Style(opacity = 1f))
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = stylable(node = out.root.children.single())
        assertEquals(expected = 1f, actual = child.style.opacity)
    }

    @Test
    fun `fill=CurrentColor keeps the keyword and cascades the element's own color`() {
        // svg(color=red) { circle(fill=CurrentColor) } → the circle keeps the keyword;
        // its cascaded color (red) is what paint projection resolves it against.
        val doc =
            svgDoc(style = Style(color = TestColors.RED)) {
                circle(cx = 0f, cy = 0f, r = 1f, style = Style(fill = Paint.CurrentColor))
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = stylable(node = out.root.children.single())
        assertEquals(
            expected = Paint.CurrentColor,
            actual = child.style.fill,
            message = "the cascade keeps the currentColor keyword in fill",
        )
        assertEquals(
            expected = TestColors.RED,
            actual = child.style.color,
            message = "the element's own cascaded color is what the keyword resolves to when it paints",
        )
    }

    // ---- currentColor resolution -----------------------------------------------

    @Test
    fun `fill=CurrentColor keeps the keyword against element's OWN color when overriding parent color`() {
        // svg(color=red) { circle(color=blue, fill=CurrentColor) } → the circle keeps the
        // keyword and cascades its OWN color (blue), not the parent's (red).
        val doc =
            svgDoc(style = Style(color = TestColors.RED)) {
                circle(
                    cx = 0f,
                    cy = 0f,
                    r = 1f,
                    style = Style(color = TestColors.BLUE, fill = Paint.CurrentColor),
                )
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = stylable(node = out.root.children.single())
        assertEquals(
            expected = Paint.CurrentColor,
            actual = child.style.fill,
            message = "the cascade keeps the currentColor keyword in fill",
        )
        assertEquals(
            expected = TestColors.BLUE,
            actual = child.style.color,
            message = "fill=currentColor must cascade the element's OWN color (blue), not the parent's (red)",
        )
    }

    @Test
    fun `fill=CurrentColor with no color set keeps the keyword and cascades INITIAL black`() {
        // svg { circle(fill=CurrentColor) } — no color anywhere → the keyword stays,
        // and the cascaded color is the INITIAL black it resolves to.
        val doc =
            svgDoc {
                circle(cx = 0f, cy = 0f, r = 1f, style = Style(fill = Paint.CurrentColor))
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = stylable(node = out.root.children.single())
        assertEquals(
            expected = Paint.CurrentColor,
            actual = child.style.fill,
            message = "the cascade keeps the currentColor keyword in fill",
        )
        assertEquals(
            expected = TestColors.BLACK,
            actual = child.style.color,
            message = "fill=currentColor with no color declared cascades the INITIAL black the keyword resolves to",
        )
    }

    @Test
    fun `root with no style set has all fields populated from Style INITIAL after cascade`() {
        val doc = svgDoc()
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val rootStyle = out.root.style
        // Every field must be non-null after cascade (seeded from Style.INITIAL)
        assertEquals(expected = Style.INITIAL.fill, actual = rootStyle.fill, message = "fill must be populated")
        assertEquals(expected = Style.INITIAL.stroke, actual = rootStyle.stroke, message = "stroke must be populated")
        assertEquals(
            expected = Style.INITIAL.strokeWidth,
            actual = rootStyle.strokeWidth,
            message = "strokeWidth must be populated",
        )
        assertEquals(
            expected = Style.INITIAL.strokeLineCap,
            actual = rootStyle.strokeLineCap,
            message = "strokeLineCap must be populated",
        )
        assertEquals(
            expected = Style.INITIAL.strokeLineJoin,
            actual = rootStyle.strokeLineJoin,
            message = "strokeLineJoin must be populated",
        )
        assertEquals(
            expected = Style.INITIAL.strokeMiterLimit,
            actual = rootStyle.strokeMiterLimit,
            message = "strokeMiterLimit must be populated",
        )
        assertEquals(
            expected = Style.INITIAL.strokeDashArray,
            actual = rootStyle.strokeDashArray,
            message = "strokeDashArray must be populated",
        )
        assertEquals(
            expected = Style.INITIAL.strokeDashOffset,
            actual = rootStyle.strokeDashOffset,
            message = "strokeDashOffset must be populated",
        )
        assertEquals(
            expected = Style.INITIAL.fillOpacity,
            actual = rootStyle.fillOpacity,
            message = "fillOpacity must be populated",
        )
        assertEquals(
            expected = Style.INITIAL.strokeOpacity,
            actual = rootStyle.strokeOpacity,
            message = "strokeOpacity must be populated",
        )
        assertEquals(
            expected = Style.INITIAL.opacity,
            actual = rootStyle.opacity,
            message = "opacity must be populated",
        )
        assertEquals(
            expected = Style.INITIAL.fillRule,
            actual = rootStyle.fillRule,
            message = "fillRule must be populated",
        )
        assertEquals(expected = Style.INITIAL.color, actual = rootStyle.color, message = "color must be populated")
    }

    // ---- Root seeding from Style.INITIAL -----------------------------------------

    @Test
    fun `fully-populated child node with no CurrentColor is preserved as same instance`() {
        // A document where every stylable node already has a fully-populated Style
        // (every inheritable field set, no CurrentColor) — cascade must return the SAME
        // document/root instances (assertSame on root and child).
        val fullStyle =
            Style(
                fill = Paint.Solid(color = TestColors.RED),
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
            svgDoc(style = fullStyle) {
                circle(cx = 0f, cy = 0f, r = 1f, style = fullStyle)
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        // Both root and child should be reference-equal (no rebuild needed).
        assertSame(
            expected = doc.root,
            actual = out.root,
            message = "root must be the same instance when all styles are already fully populated",
        )
        assertSame(
            expected = doc.root.children.single(),
            actual = out.root.children.single(),
            message = "child must be the same instance when style is already fully populated",
        )
    }

    // ---- Copy-on-write: structural sharing ------------------------------------

    @Test
    fun `sibling that needs no cascade is preserved while needing sibling is rebuilt`() {
        // One sibling has a fully-populated style (preserved); the other has an
        // unset fill (needs inheritance from parent). Only the needy child is rebuilt.
        val fullStyle =
            Style(
                fill = Paint.Solid(color = TestColors.BLUE),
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
            svgDoc(style = Style(fill = Paint.Solid(color = TestColors.RED))) {
                circle(cx = 0f, cy = 0f, r = 1f, style = Style()) // needs inheritance
                circle(cx = 1f, cy = 0f, r = 1f, style = fullStyle) // already fully set
            }
        val needyId = doc.root.children[0].nodeId
        val fullId = doc.root.children[1].nodeId
        val originalFull = doc.root.children[1]

        val out = cascade(doc = doc, onIssue = NoopIssueSink)

        // The needy child should have inherited fill=red
        val needyOut =
            out
                .findById(id = needyId)
                .let(block = ::assertNotNull)
                .let(block = ::stylable)
        assertEquals(
            expected = Paint.Solid(color = TestColors.RED),
            actual = needyOut.style.fill,
            message = "needy child must inherit parent's red fill",
        )
        // The fully-set sibling must be the same instance
        assertSame(
            expected = originalFull,
            actual = out.findById(id = fullId),
            message = "fully-populated sibling must be preserved as same instance",
        )
    }

    @Test
    fun `a11y nodes are never replaced - always same instance after cascade`() {
        // SvgTitle is an a11y node: not stylable, must pass through untouched.
        val doc =
            svgDoc(style = Style(fill = Paint.Solid(color = TestColors.RED))) {
                title(text = "Accessibility title")
                circle(cx = 0f, cy = 0f, r = 1f, style = Style())
            }
        val originalTitle = doc.root.children[0]
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        assertSame(
            expected = originalTitle,
            actual = out.root.children[0],
            message = "a11y title node must always be the same instance after cascade",
        )
    }

    @Test
    fun `gradient stop currentColor resolves at the definition site`() {
        // resvg pins the DEFINITION-site color (the gradient's ancestor
        // chain), not the color of the element referencing the gradient.
        val doc =
            svgDoc {
                g(style = Style(color = green)) {
                    linearGradient(id = "g") {
                        stop(offset = 0f, color = Color.CurrentColor)
                        stop(offset = 1f, color = TestColors.BLUE)
                    }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val g = assertIs<SvgG>(value = out.root.children.single())
        val grad = assertIs<SvgLinearGradient>(value = g.children.single())
        assertEquals(
            expected = green,
            actual = grad.stops[0].stopColor,
            message = "currentColor rewritten to the cascaded color",
        )
        assertEquals(
            expected = TestColors.BLUE,
            actual = grad.stops[1].stopColor,
            message = "concrete stop colors untouched",
        )
    }

    // ---- Gradient stop currentColor ---------------------------------------------

    @Test
    fun `gradient element's own color attribute wins for its stops`() {
        val doc =
            svgDoc(style = Style(color = TestColors.RED)) {
                linearGradient(id = "g", color = green) {
                    stop(offset = 1f, color = Color.CurrentColor)
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val grad = assertIs<SvgLinearGradient>(value = out.root.children.single())
        assertEquals(expected = green, actual = grad.stops.single().stopColor)
    }

    @Test
    fun `gradient stop currentColor with no color in scope resolves to INITIAL black`() {
        val doc =
            svgDoc {
                radialGradient(id = "g") {
                    stop(offset = 1f, color = Color.CurrentColor)
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val grad = assertIs<SvgRadialGradient>(value = out.root.children.single())
        assertEquals(expected = TestColors.BLACK, actual = grad.stops.single().stopColor)
    }

    @Test
    fun `gradient without currentColor stops is preserved as the same instance`() {
        val doc =
            svgDoc(style = Style(color = green)) {
                linearGradient(id = "g") {
                    stop(offset = 0f, color = TestColors.RED)
                    stop(offset = 1f, color = TestColors.BLUE)
                }
            }
        val original = doc.root.children.single()
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        assertSame(expected = original, actual = out.root.children.single(), message = "no rewrite, no rebuild")
    }

    @Test
    fun `stroke currentColor keeps the keyword and cascades the element's color`() {
        // svg(color=RED) { circle(stroke=CurrentColor, strokeWidth=1) }
        // → the circle keeps the keyword in stroke; its cascaded color is RED.
        val doc =
            svgDoc(style = Style(color = TestColors.RED)) {
                circle(
                    cx = 0f,
                    cy = 0f,
                    r = 1f,
                    style = Style(stroke = Paint.CurrentColor, strokeWidth = 1f),
                )
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = stylable(node = out.root.children.single())
        assertEquals(
            expected = Paint.CurrentColor,
            actual = child.style.stroke,
            message = "the cascade keeps the currentColor keyword in stroke",
        )
        assertEquals(
            expected = TestColors.RED,
            actual = child.style.color,
            message = "stroke=currentColor cascades the element's own color, which projection resolves it against",
        )
    }

    // ---- currentColor on stroke (gap: no stroke unit test existed) ---------------

    @Test
    fun `color inherited through a g cascades into a grandchild that keeps a currentColor fill keyword`() {
        // svg { g(color=GREEN) { circle(fill=CurrentColor) } }
        // → the grandchild keeps the keyword and cascades g's color (GREEN).
        val doc =
            svgDoc {
                g(style = Style(color = TestColors.GREEN)) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style(fill = Paint.CurrentColor))
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val gNode = assertIs<SvgG>(value = out.root.children.single())
        val grandchild = stylable(node = gNode.children.single())
        assertEquals(
            expected = Paint.CurrentColor,
            actual = grandchild.style.fill,
            message = "the grandchild keeps the currentColor keyword",
        )
        assertEquals(
            expected = TestColors.GREEN,
            actual = grandchild.style.color,
            message = "fill=currentColor in grandchild cascades g's color (two-level inheritance)",
        )
    }

    // ---- Two-level color inheritance through a g element -----------------------

    @Test
    fun `an inherited currentColor stays the keyword and resolves where the element paints`() {
        // g(fill=CurrentColor, color=RED) { circle(color=BLUE) } — the circle inherits the
        // KEYWORD, not a color baked where the fill was written; its own cascaded color
        // (blue) is what the keyword resolves to when the circle paints.
        val doc =
            svgDoc {
                g(style = Style(fill = Paint.CurrentColor, color = TestColors.RED)) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style(color = TestColors.BLUE))
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val gNode = assertIs<SvgG>(value = out.root.children.single())
        val child = stylable(node = gNode.children.single())
        assertEquals(expected = Paint.CurrentColor, actual = gNode.style.fill, message = "the g keeps the keyword")
        assertEquals(
            expected = Paint.CurrentColor,
            actual = child.style.fill,
            message = "the child inherits the keyword, not a color baked at the element that declared the fill",
        )
        assertEquals(
            expected = TestColors.BLUE,
            actual = child.style.color,
            message = "the child's own cascaded color is what the keyword resolves to",
        )
    }

    @Test
    fun `cascade accepts an IssueSink and reports no issues`() {
        // Pins the uniform stage-shape contract: CascadeStyle takes
        // the sink to match its peers but currently emits zero issues. A future
        // change that starts reporting from the cascade must trip this guard.
        val recorder = RecordingIssueSink()
        val doc =
            svgDoc(style = Style(color = TestColors.RED)) {
                g(style = Style(fill = Paint.Solid(color = TestColors.BLUE))) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style(fill = Paint.CurrentColor))
                }
            }

        cascade(doc = doc, onIssue = recorder)

        assertEquals(
            expected = emptyList(),
            actual = recorder.issues,
            message = "CascadeStyle must report no issues (uniform shape: takes the sink, ignores it)",
        )
    }

    // ---- Uniform stage shape: accepts an IssueSink, reports nothing -------------

    @Test
    fun `post-cascade document is still walkable and index is intact`() {
        // After cascade, walk order must be root → child, and findById must work.
        lateinit var circleNode: SvgCircle
        val doc =
            svgDoc(style = Style(fill = Paint.Solid(color = TestColors.RED))) {
                circleNode = circle(cx = 0f, cy = 0f, r = 1f, style = Style())
            }
        val circleId = circleNode.nodeId
        val out = cascade(doc = doc, onIssue = NoopIssueSink)

        // Walk order: root first, then children
        val walked = mutableListOf<NodeId>()
        out.walk { walked.add(element = it.nodeId) }
        assertEquals(
            expected = listOf(out.root.nodeId, circleId),
            actual = walked,
            message = "walk order after cascade must be root then child",
        )

        // findById must work on the cascaded child
        val found = out.findById(id = circleId)
        assertEquals(
            expected = circleId,
            actual = found?.nodeId,
            message = "findById must find the cascaded child by NodeId",
        )
    }

    // ---- Document validity post-cascade ----------------------------------------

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
            -> fail(message = "expected a stylable node, got ${node::class.simpleName}")
        }
}

// ---- Test-local helpers ---

/**
 * Assert [value] is not null and return the non-null value.
 * Uses kotlin.test.assertNotNull to avoid `!!`.
 */
private fun <T : Any> assertNotNull(value: T?): T {
    kotlin.test.assertNotNull(actual = value)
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
        issues.add(element = issue)
    }
}
