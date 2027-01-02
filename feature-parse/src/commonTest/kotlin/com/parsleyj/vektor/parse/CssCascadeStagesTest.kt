package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgEllipse
import com.parsleyj.vektor.document.model.SvgLine
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Tests for CSS `<style>` cascade, Stages 0–3.
 *
 * All tests drive the public [parse] entry point with NO test touching
 * production code.
 *
 * Stage 0: default-on, type gate, inline-style comment stripping.
 * Stage 1: transform-as-CSS.
 * Stage 2: geometry-via-CSS.
 * Stage 3: complex selectors (combinators), attribute selectors,
 *          pseudo-classes, @media, specificity with attribute selector.
 *
 * Regression guard: the 15 existing [CssStyleBlockParseTest] tests
 * remain unmodified and must still pass.
 */
class CssCascadeStagesTest {
    // ==========================================================================
    // Stage 0 — default-on, type gate, inline comment stripping
    // ==========================================================================

    // --------------------------------------------------------------------------
    // S0-T1: VektorParser.parse(xml) with no css arg must apply <style> by default.
    // --------------------------------------------------------------------------

    @Test
    fun `parse with no css arg applies style block by default`() =
        runTest {
            // No `css =` argument — exercises the new default-Inline behaviour.
            val result =
                VektorParser.parse(
                    xml =
                        """<svg><style>.cls{fill:green}</style>""" +
                            """<rect class="cls" width="1" height="1"/></svg>""",
                )
            val rect = firstRect(result = result)
            val fill = rect.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            // CSS green keyword = #008000 = (0, 128/255, 0, 1)
            assertEquals(expected = Color.Resolved(r = 0f, g = 128f / 255f, b = 0f, a = 1f), actual = fill.color)
        }

    // --------------------------------------------------------------------------
    // S0-T2: <style type="not-a-css"> must be IGNORED.
    //   The element keeps its presentation attribute fill="green".
    // --------------------------------------------------------------------------

    @Test
    fun `style element with non-css type attribute is ignored`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<style type="not-a-css">.cls{fill:red}</style>""" +
                            """<rect class="cls" fill="green" width="1" height="1"/>""" +
                            """</svg>""",
                    css = CssPolicy.Inline,
                )
            val rect = firstRect(result = result)
            val fill = rect.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            // The presentation fill="green" must survive — CSS block was dropped.
            assertEquals(expected = Color.Resolved(r = 0f, g = 128f / 255f, b = 0f, a = 1f), actual = fill.color)
        }

    // --------------------------------------------------------------------------
    // S0-T3: <style type="text/css"> and bare <style> (no type) ARE processed.
    //   This is a guard for the type gate's allow-list (these two forms must
    //   reach the cascade): if the gate were over-aggressive it would flip
    //   RED. A safety net, expected to stay GREEN.
    // --------------------------------------------------------------------------

    @Test
    fun `style element with text-css type is processed`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg><style type="text/css">rect{fill:red}</style>""" +
                            """<rect width="1" height="1"/></svg>""",
                    css = CssPolicy.Inline,
                )
            val rect = firstRect(result = result)
            val fill = rect.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            assertEquals(expected = TestColors.RED, actual = fill.color)
        }

    /** @covers SVG11.6.10.01 */
    @Test
    fun `style element with absent type is processed`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg><style>rect{fill:red}</style>""" +
                            """<rect width="1" height="1"/></svg>""",
                    css = CssPolicy.Inline,
                )
            val rect = firstRect(result = result)
            val fill = rect.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            assertEquals(expected = TestColors.RED, actual = fill.color)
        }

    // --------------------------------------------------------------------------
    // S0-T4: Inline style="/*c*/fill:green/*c*/" resolves to green.
    //   The comments do not reach the colour coercion.
    // --------------------------------------------------------------------------

    @Test
    fun `inline style attribute with CSS block comments resolves fill after stripping`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect style="/*c*/fill:green/*c*/" width="1" height="1"/></svg>""",
                    css = CssPolicy.Inline,
                )
            val rect = firstRect(result = result)
            val fill = rect.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            assertEquals(expected = Color.Resolved(r = 0f, g = 128f / 255f, b = 0f, a = 1f), actual = fill.color)
        }

    // --------------------------------------------------------------------------
    // S0-T5: CssPolicy.None opt-out still drops the <style> block.
    //   This must remain GREEN — it is a regression guard.
    // --------------------------------------------------------------------------

    @Test
    fun `CssPolicy None opt-out drops style block and element keeps default`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg><style>.cls{fill:green}</style>""" +
                            """<rect class="cls" width="1" height="1"/></svg>""",
                    css = CssPolicy.None,
                )
            val rect = firstRect(result = result)
            // fill must be unset — CSS was opted out
            assertNull(
                actual = rect.style.fill,
                message = "fill must be null when CssPolicy.None is active; got ${rect.style.fill}",
            )
        }

    // ==========================================================================
    // Stage 1 — transform via CSS
    // ==========================================================================

    // --------------------------------------------------------------------------
    // S1-T6: #rect1{transform:scale(2)} rewrites the rect's transform Affine.
    //   `transform` is recognised in NODE_LEVEL_CSS_PROPERTIES and written through
    //   the node's transform attribute by the cascade (not into the Style map).
    // --------------------------------------------------------------------------

    @Test
    fun `CSS id rule sets transform scale on matching rect`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<style>#rect1{transform:scale(2)}</style>""" +
                            """<rect id="rect1" width="10" height="10"/></svg>""",
                    css = CssPolicy.Inline,
                )
            val rect = firstRect(result = result)
            // scale(2) → matrix(2,0,0,2,0,0) → Affine.scale(2f, 2f)
            assertEquals(expected = Affine.scale(sx = 2f, sy = 2f), actual = rect.transform)
        }

    // --------------------------------------------------------------------------
    // S1-T7: style="transform:scale(2)" inline rewrites the rect's transform.
    //   Same road but the inline-style path instead of a <style> rule.
    // --------------------------------------------------------------------------

    @Test
    fun `inline style transform scale rewrites rect transform`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect style="transform:scale(2)" width="10" height="10"/></svg>""",
                    css = CssPolicy.Inline,
                )
            val rect = firstRect(result = result)
            assertEquals(expected = Affine.scale(sx = 2f, sy = 2f), actual = rect.transform)
        }

    // --------------------------------------------------------------------------
    // S1-T8: Malformed transform:scale(@@@) is ignored — no crash.
    //   The transform must stay at its explicit attribute value (or identity).
    //   Included to guard against exceptions being thrown on malformed values.
    // --------------------------------------------------------------------------

    @Test
    fun `malformed CSS transform value is ignored without crashing`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect style="transform:scale(@@@)" width="10" height="10"/></svg>""",
                    css = CssPolicy.Inline,
                )
            // Must not throw. The transform stays at its default (identity or
            // whatever the attribute-parsed value was).
            firstRect(result = result) // just confirming we can parse and inspect the tree
        }

    // ==========================================================================
    // Stage 2 — geometry via CSS
    // ==========================================================================

    // --------------------------------------------------------------------------
    // S2-T9: <style>#rect1{height:160px}</style> sets SvgRect.height to 160.
    //   Geometry properties are written through the typed lens on the document.
    // --------------------------------------------------------------------------

    @Test
    fun `CSS id rule sets rect height via geometry property`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<style>#rect1{height:160px}</style>""" +
                            """<rect id="rect1" width="10" height="10"/></svg>""",
                    css = CssPolicy.Inline,
                )
            val rect = firstRect(result = result)
            assertEquals(expected = 160f, actual = rect.height)
        }

    // --------------------------------------------------------------------------
    // S2-T10: style="height:160px" inline sets the rect height.
    // --------------------------------------------------------------------------

    @Test
    fun `inline style height property sets rect height`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect style="height:160px" width="10" height="10"/></svg>""",
                    css = CssPolicy.Inline,
                )
            val rect = firstRect(result = result)
            assertEquals(expected = 160f, actual = rect.height)
        }

    // --------------------------------------------------------------------------
    // S2-T11: A geometry property that doesn't apply to the shape is ignored.
    //   r:5 on a <rect> must not crash and the rect must be unchanged
    //   (the per-shape applicability check skips inapplicable properties).
    // --------------------------------------------------------------------------

    @Test
    fun `geometry CSS property for wrong shape type is silently ignored`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<style>rect{r:5}</style>""" +
                            """<rect width="10" height="20"/></svg>""",
                    css = CssPolicy.Inline,
                )
            // Must not crash. Rect geometry unchanged.
            val rect = firstRect(result = result)
            assertEquals(expected = 10f, actual = rect.width)
            assertEquals(expected = 20f, actual = rect.height)
        }

    // --------------------------------------------------------------------------
    // S2-T11b: geometry leaves the cascade already coerced, so each shape
    //   family must still receive its own properties through the typed channel.
    // --------------------------------------------------------------------------

    @Test
    fun `CSS geometry reaches circle line and ellipse lenses`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<style>circle{cx:1;cy:2;r:3}line{x1:4;y1:5;x2:6;y2:7}""" +
                            """ellipse{cx:8;cy:9;rx:10;ry:11}</style>""" +
                            """<circle cx="0" cy="0" r="0"/>""" +
                            """<line x1="0" y1="0" x2="0" y2="0"/>""" +
                            """<ellipse cx="0" cy="0" rx="0" ry="0"/></svg>""",
                    css = CssPolicy.Inline,
                )
            val circle = firstOfType<SvgCircle>(result = result)
            assertEquals(expected = 1f, actual = circle.cx)
            assertEquals(expected = 2f, actual = circle.cy)
            assertEquals(expected = 3f, actual = circle.r)

            val line = firstOfType<SvgLine>(result = result)
            assertEquals(expected = 4f, actual = line.x1)
            assertEquals(expected = 5f, actual = line.y1)
            assertEquals(expected = 6f, actual = line.x2)
            assertEquals(expected = 7f, actual = line.y2)

            val ellipse = firstOfType<SvgEllipse>(result = result)
            assertEquals(expected = 8f, actual = ellipse.cx)
            assertEquals(expected = 9f, actual = ellipse.cy)
            assertEquals(expected = 10f, actual = ellipse.rx)
            assertEquals(expected = 11f, actual = ellipse.ry)
        }

    // --------------------------------------------------------------------------
    // `rx:auto` mirrors the other radius on both ellipses and rectangles.
    // --------------------------------------------------------------------------

    @Test
    fun `CSS auto radius clears ellipse and rect radii`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<style>ellipse{rx:auto}rect{rx:auto}</style>""" +
                            """<ellipse cx="0" cy="0" rx="5" ry="7"/>""" +
                            """<rect width="10" height="20" rx="3"/></svg>""",
                    css = CssPolicy.Inline,
                )
            val ellipse = firstOfType<SvgEllipse>(result = result)
            assertNull(actual = ellipse.rx, message = "ellipse rx:auto must clear the radius")
            assertEquals(expected = 7f, actual = ellipse.ry)

            val rect = firstRect(result = result)
            assertNull(actual = rect.rx, message = "rect rx:auto must clear the radius")
        }

    // --------------------------------------------------------------------------
    // A geometry value that cannot be read is ignored and reported
    //   once; the earlier valid declaration stays.
    // --------------------------------------------------------------------------

    @Test
    fun `unparseable geometry value leaves an earlier valid one in place`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<style>rect{width:40}rect{width:banana}</style>""" +
                            """<rect width="10" height="20"/></svg>""",
                    css = CssPolicy.Inline,
                )
            val rect = firstRect(result = result)
            assertEquals(expected = 40f, actual = rect.width)
            assertEquals(expected = 20f, actual = rect.height)
            assertEquals(
                expected =
                    listOf(
                        element = "could not parse width: banana; ignoring the declaration",
                    ),
                actual =
                    result.issues.map {
                        it.message
                    },
            )
        }

    // ==========================================================================
    // Stage 3 — complex selectors, attribute/pseudo-class selectors, @media
    // ==========================================================================

    // --------------------------------------------------------------------------
    // S3-T12: Child combinator `svg > rect{fill:green}` matches a direct-child
    //   rect but NOT a rect nested inside a <g>.
    // --------------------------------------------------------------------------

    @Test
    fun `child combinator matches direct child rect but not grandchild rect`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<style>svg > rect{fill:green}</style>""" +
                            """<rect id="direct" width="1" height="1"/>""" +
                            """<g><rect id="nested" width="1" height="1"/></g>""" +
                            """</svg>""",
                    css = CssPolicy.Inline,
                )
            val direct = rectById(result = result, id = "direct")
            val nested = rectById(result = result, id = "nested")
            val directFill = direct.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = directFill)
            assertEquals(expected = Color.Resolved(r = 0f, g = 128f / 255f, b = 0f, a = 1f), actual = directFill.color)
            // nested rect must NOT have the rule applied
            assertNull(
                actual = nested.style.fill,
                message = "nested rect inside <g> must not match svg>rect selector",
            )
        }

    // --------------------------------------------------------------------------
    // S3-T13: Descendant combinator `g rect{fill:green}` matches a rect nested
    //   inside a <g> (space / descendant combinator).
    // --------------------------------------------------------------------------

    @Test
    fun `descendant combinator matches rect nested inside g`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<style>g rect{fill:green}</style>""" +
                            """<rect id="direct" width="1" height="1"/>""" +
                            """<g><rect id="nested" width="1" height="1"/></g>""" +
                            """</svg>""",
                    css = CssPolicy.Inline,
                )
            val direct = rectById(result = result, id = "direct")
            val nested = rectById(result = result, id = "nested")
            // top-level rect must NOT match (it's not a descendant of g)
            assertNull(
                actual = direct.style.fill,
                message = "direct child of svg must not match g rect selector",
            )
            // nested rect MUST match
            val nestedFill = nested.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = nestedFill)
            assertEquals(expected = Color.Resolved(r = 0f, g = 128f / 255f, b = 0f, a = 1f), actual = nestedFill.color)
        }

    // --------------------------------------------------------------------------
    // S3-T14: Adjacent sibling combinator `rect + rect{fill:green}` matches the
    //   second rect (immediately following) but not the first.
    // --------------------------------------------------------------------------

    @Test
    fun `adjacent sibling combinator matches second rect only`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<style>rect + rect{fill:green}</style>""" +
                            """<rect id="first" width="1" height="1"/>""" +
                            """<rect id="second" width="1" height="1"/>""" +
                            """</svg>""",
                    css = CssPolicy.Inline,
                )
            val first = rectById(result = result, id = "first")
            val second = rectById(result = result, id = "second")
            assertNull(
                actual = first.style.fill,
                message = "first rect must not match rect+rect selector",
            )
            val fill = second.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            assertEquals(expected = Color.Resolved(r = 0f, g = 128f / 255f, b = 0f, a = 1f), actual = fill.color)
        }

    // --------------------------------------------------------------------------
    // S3-T15: Attribute-exists selector `[x]{fill:green}` matches an element
    //   that carries an `x` attribute.
    // --------------------------------------------------------------------------

    @Test
    fun `attribute exists selector matches element with x attribute`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<style>[x]{fill:green}</style>""" +
                            """<rect id="with-x" x="5" width="1" height="1"/>""" +
                            """<rect id="no-x" width="1" height="1"/>""" +
                            """</svg>""",
                    css = CssPolicy.Inline,
                )
            val withX = rectById(result = result, id = "with-x")
            val noX = rectById(result = result, id = "no-x")
            val fill = withX.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            assertEquals(expected = Color.Resolved(r = 0f, g = 128f / 255f, b = 0f, a = 1f), actual = fill.color)
            assertNull(actual = noX.style.fill, message = "rect without x attr must not match [x] selector")
        }

    // --------------------------------------------------------------------------
    // S3-T16: Attribute-equals selectors `[id=rect1]` and `[class=fil]` match.
    // --------------------------------------------------------------------------

    @Test
    fun `attribute equals selector matches element by id attribute value`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<style>[id=rect1]{fill:green}</style>""" +
                            """<rect id="rect1" width="1" height="1"/>""" +
                            """<rect id="rect2" width="1" height="1"/>""" +
                            """</svg>""",
                    css = CssPolicy.Inline,
                )
            val matched = rectById(result = result, id = "rect1")
            val other = rectById(result = result, id = "rect2")
            val fill = matched.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            assertEquals(expected = Color.Resolved(r = 0f, g = 128f / 255f, b = 0f, a = 1f), actual = fill.color)
            assertNull(actual = other.style.fill, message = "rect2 must not match [id=rect1]")
        }

    @Test
    fun `attribute equals selector matches element by class attribute value`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<style>[class=fil]{fill:green}</style>""" +
                            """<rect class="fil" width="1" height="1"/>""" +
                            """<rect class="other" width="1" height="1"/>""" +
                            """</svg>""",
                    css = CssPolicy.Inline,
                )
            val children = result.doc.root.children
            val matched = children[0] as SvgRect
            val unmatched = children[1] as SvgRect
            val fill = matched.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            assertEquals(expected = Color.Resolved(r = 0f, g = 128f / 255f, b = 0f, a = 1f), actual = fill.color)
            assertNull(actual = unmatched.style.fill, message = "rect with class=other must not match")
        }

    // --------------------------------------------------------------------------
    // S3-T17: Pseudo-class `:first-child` matches the first child element.
    // --------------------------------------------------------------------------

    @Test
    fun `first-child pseudo-class matches first child rect only`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<rect id="first" width="1" height="1"/>""" +
                            """<rect id="second" width="1" height="1"/>""" +
                            """<style>rect:first-child{fill:green}</style>""" +
                            """</svg>""",
                    css = CssPolicy.Inline,
                )
            val first = rectById(result = result, id = "first")
            val second = rectById(result = result, id = "second")
            val fill = first.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            assertEquals(expected = Color.Resolved(r = 0f, g = 128f / 255f, b = 0f, a = 1f), actual = fill.color)
            assertNull(actual = second.style.fill, message = "second rect must not match :first-child")
        }

    // --------------------------------------------------------------------------
    // S3-T18: @media screen applies; @media print does NOT.
    //   VeKTor renders to a screen-like surface, so screen rules apply and
    //   print rules are dropped.
    // --------------------------------------------------------------------------

    @Test
    fun `at-media screen rule applies and at-media print rule does not`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<style>""" +
                            """@media screen{rect{fill:green}}""" +
                            """@media print{rect{fill:red}}""" +
                            """</style>""" +
                            """<rect width="1" height="1"/>""" +
                            """</svg>""",
                    css = CssPolicy.Inline,
                )
            val rect = firstRect(result = result)
            val fill = rect.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            // screen wins; print must be dropped
            assertEquals(expected = Color.Resolved(r = 0f, g = 128f / 255f, b = 0f, a = 1f), actual = fill.color)
        }

    // --------------------------------------------------------------------------
    // S3-T19: Specificity — `rect[x]{fill:green}` (type + attribute = 0,1,1)
    //   beats `rect{fill:red}` (type only = 0,0,1). Both match a <rect x="5">.
    // --------------------------------------------------------------------------

    @Test
    fun `attribute selector raises specificity and beats plain type selector for same element`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg>""" +
                            """<style>rect{fill:red} rect[x]{fill:green}</style>""" +
                            """<rect x="5" width="1" height="1"/>""" +
                            """</svg>""",
                    css = CssPolicy.Inline,
                )
            val rect = firstRect(result = result)
            val fill = rect.style.fill.let(block = ::assertNotNull)
            assertIs<Paint.Solid>(value = fill)
            // rect[x] has higher specificity → green wins
            assertEquals(expected = Color.Resolved(r = 0f, g = 128f / 255f, b = 0f, a = 1f), actual = fill.color)
        }
}

// =============================================================================
// File-level private helpers (house rule: no local functions inside @Test bodies)
// =============================================================================

/**
 * Return the first [SvgRect] child of the document root, asserting that
 * at least one such child exists.
 */
private fun firstRect(result: ParseResult): SvgRect {
    val rect =
        result.doc.root.children
            .firstOrNull { it is SvgRect }
            as? SvgRect
    return assertNotNull(actual = rect, message = "expected at least one SvgRect child; issues: ${result.issues}")
}

/**
 * Return the first direct child of the parsed root that is a [T], failing the
 * test when there is none. The typed sibling of [firstRect], used by the
 * geometry-cascade tests that mix several shapes in one document.
 */
private inline fun <reified T> firstOfType(result: ParseResult): T {
    val node =
        result.doc.root.children
            .filterIsInstance<T>()
            .firstOrNull()
    return assertNotNull(actual = node, message = "expected a ${T::class.simpleName} child; issues: ${result.issues}")
}

/**
 * Return the [SvgRect] anywhere in the tree that carries SVG `id` equal to
 * [id], traversing all children of the root (one level of <g> containers)
 * to support the combinator tests.
 */
private fun rectById(
    result: ParseResult,
    id: String,
): SvgRect {
    // Walk root children and one level of group children.
    val candidates = mutableListOf<SvgRect>()
    for (child in result.doc.root.children) {
        collectRectsById(node = child, id = id, out = candidates)
    }
    return assertNotNull(
        actual = candidates.firstOrNull(),
        message = "expected a SvgRect with id='$id' in the tree; issues: ${result.issues}",
    )
}

/**
 * Recursively collect all [SvgRect] nodes with the given [id] into [out].
 * Avoids a local function by being a private file-level fun taking [out] as
 * an explicit accumulator.
 */
private fun collectRectsById(
    node: com.parsleyj.vektor.document.model.SvgNode,
    id: String,
    out: MutableList<SvgRect>,
) {
    if (node is SvgRect && node.id == id) {
        out.add(element = node)
        return
    }
    if (node is com.parsleyj.vektor.document.model.SvgContainer) {
        for (child in node.children) {
            collectRectsById(node = child, id = id, out = out)
        }
    }
}
