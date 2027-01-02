package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgLinearGradient
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgRadialGradient
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.model.SvgStylable
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.style.AlignmentBaseline
import com.parsleyj.vektor.document.style.DominantBaseline
import com.parsleyj.vektor.document.style.PresentationPropertyFixtures
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TextDecoration
import com.parsleyj.vektor.document.style.VectorEffect
import com.parsleyj.vektor.document.style.WritingMode
import com.parsleyj.vektor.document.style.internal.domain.StyleAccumulator
import com.parsleyj.vektor.document.style.internal.domain.presentationProps
import com.parsleyj.vektor.document.style.internal.domain.resolved
import com.parsleyj.vektor.testsupport.svgDoc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

/**
 * The table drives both the cascade merge's inherit-vs-own-only
 * split and [Style.INITIAL]'s seeded rows. Every table-driven assertion
 * here is gated behind an explicit `assertEquals(54, ...)` /
 * `assertEquals(21, ...)` row-count check, so an empty or partial table
 * would fail loudly rather than passing vacuously by iterating zero rows.
 *
 * The six named tests at the bottom close a coverage gap that predates the
 * table (no prior test touched these fields).
 */
class PresentationPropertyCascadeTest {
    private val cascade = InheritingCascadeStyle()

    @Test
    fun `every row - an unset child resolves per the row's own inherited flag`() {
        assertEquals(
            expected = 54,
            actual = presentationProps.size,
            message = "table must be populated before this test is meaningful",
        )

        val genericRows = presentationProps.filter { it.cssName !in MERGE_SPECIAL_CSS_NAMES }
        assertEquals(
            expected = 49,
            actual = genericRows.size,
            message =
                "5 rows (${MERGE_SPECIAL_CSS_NAMES.sorted()}) are documented cascade-merge specials " +
                    "and are exempt from the generic inherit-or-initial rule asserted here",
        )

        for (row in genericRows) {
            val value =
                PresentationPropertyFixtures.valuesByCssName[row.cssName]
                    ?: error(message = "no fixture value registered for row '${row.cssName}'")

            val parentAcc = StyleAccumulator()
            PresentationPropertyFixtures.writeRowValue(row = row, acc = parentAcc, value = value)
            val parentStyle = parentAcc.toStyle()

            val doc =
                svgDoc(style = parentStyle) {
                    circle(cx = 0f, cy = 0f, r = 1f, style = Style())
                }
            val out = cascade(doc = doc, onIssue = NoopIssueSink)
            val childStyle = stylable(node = out.root.children.single()).style
            // The lines of a text also know the paints of the parent.
            val resolvedOwn = row.get(childStyle).let { (it as? TextDecoration)?.copy() ?: it }

            if (row.inherited) {
                assertEquals(
                    expected = value,
                    actual = resolvedOwn,
                    message = "row '${row.cssName}' is inherited: an unset child must pick up the parent's value",
                )
            } else {
                assertEquals(
                    expected = null,
                    actual = resolvedOwn,
                    message = "row '${row.cssName}' is NOT inherited: an unset child must stay unset, not pull the parent's value",
                )
            }
        }
    }

    @Test
    fun `Style INITIAL equals exactly the table's seeded-row reconstruction`() {
        assertEquals(
            expected = 54,
            actual = presentationProps.size,
            message = "table must be populated before this reconstruction is meaningful",
        )
        assertEquals(
            expected = SEEDED_CSS_NAMES,
            actual = presentationProps.filter { it.seededInInitial }.map { it.cssName }.toSet(),
            message = "the seeded set must stay exactly the 21 ADR-0008 rows",
        )

        val acc = StyleAccumulator()
        for (row in presentationProps) {
            if (row.seededInInitial) {
                PresentationPropertyFixtures.writeRowValue(row = row, acc = acc, value = row.resolvedDefault)
            }
        }

        assertEquals(
            expected = Style.INITIAL,
            actual = acc.toStyle(),
            message = "Style.INITIAL must equal exactly the table's seeded-row reconstruction (same 21 fields, same values)",
        )
    }

    // ---- Every row, table-driven -----------------------------------------

    @Test
    fun `exactly 21 rows are seeded into INITIAL`() {
        assertEquals(
            expected = 54,
            actual = presentationProps.size,
            message = "table must be populated before this count is meaningful",
        )
        assertEquals(
            expected = 21,
            actual = presentationProps.count { it.seededInInitial },
            message = "Style.INITIAL seeds 21 fields (ADR-0008); the table's flags must match that exactly",
        )
    }

    // ---- Style.INITIAL is exactly the table's seeded rows -----------------

    @Test
    fun `writingMode is inherited - unset child picks up the parent's value`() {
        val doc =
            svgDoc(style = Style(writingMode = WritingMode.VERTICAL_RL)) {
                circle(cx = 0f, cy = 0f, r = 1f, style = Style())
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = stylable(node = out.root.children.single())
        assertEquals(expected = WritingMode.VERTICAL_RL, actual = child.style.resolved().writingMode)
    }

    @Test
    fun `dominantBaseline is inherited - unset child picks up the parent's value`() {
        val doc =
            svgDoc(style = Style(dominantBaseline = DominantBaseline.HANGING)) {
                circle(cx = 0f, cy = 0f, r = 1f, style = Style())
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = stylable(node = out.root.children.single())
        assertEquals(expected = DominantBaseline.HANGING, actual = child.style.resolved().dominantBaseline)
    }

    // ---- Named coverage for the six previously-untested fields ------------

    @Test
    fun `alignmentBaseline is NOT inherited - unset child resolves to the initial`() {
        val doc =
            svgDoc(style = Style(alignmentBaseline = AlignmentBaseline.MIDDLE)) {
                circle(cx = 0f, cy = 0f, r = 1f, style = Style())
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = stylable(node = out.root.children.single())
        assertEquals(expected = AlignmentBaseline.BASELINE, actual = child.style.resolved().alignmentBaseline)
    }

    @Test
    fun `vectorEffect is NOT inherited - unset child resolves to the initial`() {
        val doc =
            svgDoc(style = Style(vectorEffect = VectorEffect.NonScalingStroke)) {
                circle(cx = 0f, cy = 0f, r = 1f, style = Style())
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = stylable(node = out.root.children.single())
        assertEquals(expected = VectorEffect.None, actual = child.style.resolved().vectorEffect)
    }

    @Test
    fun `viewportFill is NOT inherited - unset child resolves to null`() {
        val doc =
            svgDoc(style = Style(viewportFill = PresentationPropertyFixtures.viewportFill)) {
                circle(cx = 0f, cy = 0f, r = 1f, style = Style())
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = stylable(node = out.root.children.single())
        assertEquals(expected = null, actual = child.style.resolved().viewportFill)
    }

    @Test
    fun `viewportFillOpacity is NOT inherited - unset child resolves to 1`() {
        val doc =
            svgDoc(style = Style(viewportFillOpacity = 0.4f)) {
                circle(cx = 0f, cy = 0f, r = 1f, style = Style())
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = stylable(node = out.root.children.single())
        assertEquals(expected = 1f, actual = child.style.resolved().viewportFillOpacity)
    }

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

    private companion object {
        /** Hand-listed ADR-0008 seeded rows; pins the Style.INITIAL composition. */
        val SEEDED_CSS_NAMES =
            setOf(
                "fill",
                "stroke",
                "stroke-width",
                "stroke-linecap",
                "stroke-linejoin",
                "stroke-miterlimit",
                "stroke-dasharray",
                "stroke-dashoffset",
                "fill-opacity",
                "stroke-opacity",
                "opacity",
                "fill-rule",
                "color",
                "clip-rule",
                "font-size",
                "font-weight",
                "font-style",
                "text-anchor",
                "letter-spacing",
                "word-spacing",
                "display",
            )

        /**
         * CSS names of the 5 rows whose cascade-MERGE behaviour is a
         * bespoke special case rather than the generic inherit-or-initial
         * rule that [`every row - an unset child resolves per the row's
         * own inherited flag`] asserts.
         *
         * Per the iteration spec's enumerated cascade specials: `color`
         * (resolved first — currentColor), `fill`/`stroke`
         * (replacement-inherit; a currentColor keyword survives the
         * cascade and resolves at paint projection), `opacity`
         * (concretized `?: 1f` — neither inherits nor defers to the
         * resolved boundary; pinned by
         * `CascadeStyleTest."child with unset opacity resolves to 1
         * regardless of parent"`, which this table-driven test must not
         * contradict), and `viewport-fill` (rewriteCurrentColor). See
         * [presentationProps]'s own KDoc and [InheritingCascadeStyle] for
         * the bespoke merge logic.
         *
         * `viewport-fill` is still covered — by the named
         * `viewportFill is NOT inherited - unset child resolves to null`
         * test below — so exempting it here does not drop coverage.
         */
        val MERGE_SPECIAL_CSS_NAMES: Set<String> =
            setOf("color", "fill", "stroke", "opacity", "viewport-fill")
    }
}
