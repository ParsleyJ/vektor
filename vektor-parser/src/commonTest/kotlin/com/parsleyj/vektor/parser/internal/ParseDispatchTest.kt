package com.parsleyj.vektor.parser.internal

import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.parser.UnknownPolicy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Locks the contract of the table-driven dispatch seam introduced by
 * issue #33: the `elementHandlers` table, the `ParseContext` carrier, and
 * the two fallthrough policies (unknown-name and nested-`<svg>`) that
 * replace the old giant `when (pull.name)`.
 *
 * These are *mechanism* tests, not SVG-behaviour tests — the existing
 * 18-file parser suite is the behaviour pin and stays untouched. These
 * exist solely so a future table edit that silently drops/renames an
 * element, or a fallthrough path that diverges from the old `else` arm,
 * breaks the build.
 *
 * RED note: the table-shape tests ([elementHandlers covers...],
 * [elementHandlersList has no duplicate names]) pass immediately because
 * the scaffold already declares the populated table. The behavioural tests
 * drive a [ParseContext] (whose helpers are `TODO()` stubs) and therefore
 * fail until the GREEN phase moves the bodies over.
 */
class ParseDispatchTest {
    @Test
    fun `elementHandlers covers exactly the supported element names`() {
        val expected =
            setOf(
                "svg",
                "g",
                "a",
                "switch",
                "defs",
                "use",
                "image",
                "text",
                "symbol",
                "linearGradient",
                "radialGradient",
                "pattern",
                "clipPath",
                "mask",
                "marker",
                "filter",
                "solidColor",
                "view",
                "path",
                "circle",
                "rect",
                "ellipse",
                "line",
                "polygon",
                "polyline",
                "title",
                "desc",
                "metadata",
            )
        assertEquals(28, expected.size, "guard: the expected supported set has 28 names")
        assertEquals(
            expected,
            elementHandlers.keys,
            "the dispatch table must cover exactly the supported element names — no name dropped or added vs. the old when",
        )
    }

    @Test
    fun `elementHandlersList has no duplicate names`() {
        assertEquals(
            elementHandlersList.size,
            elementHandlers.size,
            "every entry in elementHandlersList must have a distinct name (no key collisions in the map index)",
        )
    }

    @Test
    fun `unknown element name under Drop dispatches to the unknown policy`() {
        val ctx = ParseContext("<svg><frobnicate/></svg>", strict = false, unknown = UnknownPolicy.Drop)
        driveToStart(ctx, "frobnicate")

        val result = ctx.parseStartTag()

        assertEquals(
            emptyList(),
            result,
            "an element name not in the table must fall through to handleUnknownStart, which under Drop yields no nodes",
        )
        val issue =
            ctx
                .issuesSnapshot()
                .firstOrNull { it.severity == Severity.Info && "frobnicate" in it.message }
                .let(::assertNotNull)
        assertTrue(
            "skipping unsupported element" in issue.message,
            "the unknown-name path must record the same Info skip message as the old else arm, got: ${issue.message}",
        )
    }

    @Test
    fun `unknown element name under RecurseChildren recurses into children`() {
        val ctx =
            ParseContext(
                "<svg><frobnicate><circle/></frobnicate></svg>",
                strict = false,
                unknown = UnknownPolicy.RecurseChildren,
            )
        driveToStart(ctx, "frobnicate")

        val result = ctx.parseStartTag()

        assertEquals(
            1,
            result.size,
            "under RecurseChildren the unknown wrapper is dropped but its children are produced",
        )
        assertTrue(
            result.single() is SvgCircle,
            "the recursed child must be the inner <circle>, got: ${result.single()}",
        )
    }

    /** @covers SVG11.5.1.01 */
    @Test
    fun `nested svg parses as a viewport-establishing group`() {
        val ctx =
            ParseContext(
                "<svg><svg><circle/></svg></svg>",
                strict = false,
                unknown = UnknownPolicy.Drop,
            )
        // Skip past the root <svg> START to land on the nested <svg> START.
        driveToStart(ctx, "svg")
        driveToStart(ctx, "svg")

        val result = ctx.parseStartTag()

        assertEquals(
            1,
            result.size,
            "nested <svg> must route to parseNestedSvg (issue #179), lowering to ONE viewport group — not parseSvg, not the unknown policy",
        )
        assertTrue(
            result.single() is SvgG,
            "the nested <svg> lowering is a <g> wrapper, got: ${result.single()::class.simpleName}",
        )
        assertTrue(
            ctx.issuesSnapshot().none { "nested <svg>" in it.message },
            "the 'nested <svg> not yet supported' warning is retired",
        )
    }

    @Test
    fun `ParseContext records issues with a source location`() {
        val ctx =
            ParseContext(
                "<svg transform=\"bogus(\"><circle/></svg>",
                strict = false,
                unknown = UnknownPolicy.Drop,
            )
        driveToStart(ctx, "svg")

        // Reading the malformed transform attribute while the START is current
        // must record one Warning carrying a non-null source location.
        ctx.readTransformAttr()

        val issue =
            ctx
                .issuesSnapshot()
                .firstOrNull { it.severity == Severity.Warning && "transform" in it.message }
                .let(::assertNotNull)
        val source = issue.source.let(::assertNotNull)
        assertTrue(
            source.line >= 1 && source.column >= 1,
            "the recorded issue must carry a 1-based source location, got: $source",
        )
    }
}

/**
 * Advance [ctx]'s cursor until it sits on a START event named [target].
 * Hoisted to file level (house rule: no local functions inside a @Test).
 * Fails loudly if EOF is reached without finding the target, so a broken
 * fixture surfaces as a clear assertion rather than a silent no-op.
 */
private fun driveToStart(
    ctx: ParseContext,
    target: String,
) {
    while (true) {
        val event = ctx.pull.next()
        when (event) {
            XmlEvent.START -> if (ctx.pull.name == target) return

            XmlEvent.END,
            XmlEvent.TEXT,
            -> Unit

            XmlEvent.EOF -> fail("reached EOF before finding START <$target>")
        }
    }
}
