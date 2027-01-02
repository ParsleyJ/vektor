package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgGraphic
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Tests for tile `<use>` expansion in [InliningExpandUses].
 *
 * Verifies that [InliningExpandUses] correctly expands `<use>` elements
 * inside `<pattern>` tile children, guards against cycles, and recurses
 * into tile children during reident.
 *
 * House rules: no `!!`; no local funs; exhaustive `when` over sealed
 * hierarchies; no `else`.
 */
class ExpandUsesTileTest {
    private val expand = InliningExpandUses()

    @Test
    fun `use inside a pattern tile inlines the referenced shape into the tile`() {
        // Arrange: pattern tile = [use(href="#dot")]; dot = circle in defs.
        val dot = Build.circle(cx = 5f, cy = 5f, r = 3f, id = "dot")
        val tileUse = Build.use(href = "#dot")
        val pat =
            Build.pattern(
                id = "pat",
                tile = persistentListOf(tileUse),
                width = Length(value = 10f, unit = LengthUnit.USER),
                height = Length(value = 10f, unit = LengthUnit.USER),
            )
        val doc =
            SvgDocument.fromRoot(
                root =
                    Build.svg(
                        viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
                        children =
                            persistentListOf(
                                Build.defs(children = persistentListOf(dot)),
                                pat,
                            ),
                    ),
            )

        // Act
        val (out, issues) = expandCollecting(doc = doc)

        // Assert: tile's single child must be an inlined shape — NOT SvgUse.
        assertTrue(actual = issues.isEmpty(), message = "clean expansion must not report; got $issues")
        val outPat = patternFromDoc(doc = out)
        val tileChild = outPat.tile.single()
        // FAILS at current code: tile passes through untouched → tileChild IS still SvgUse,
        // not an SvgGraphic.
        assertIs<SvgGraphic>(
            value = tileChild,
            message = "tile <use> must be inlined into the referenced shape; got ${tileChild::class.simpleName}",
        )
    }

    // -------------------------------------------------------------------------
    // Retrieve the SvgPattern from the expanded document root children.
    // -------------------------------------------------------------------------

    @Test
    fun `use of a group inside a pattern tile expands into a g wrapper in the tile`() {
        // Arrange: tile = [use(href="#grp")]; grp = g with a circle.
        val innerCircle = Build.circle(cx = 0f, cy = 0f, r = 5f)
        val grp =
            Build.g(
                id = "grp",
                children = persistentListOf(innerCircle),
            )
        val tileUse = Build.use(href = "#grp")
        val pat =
            Build.pattern(
                id = "pat",
                tile = persistentListOf(tileUse),
                width = Length(value = 10f, unit = LengthUnit.USER),
                height = Length(value = 10f, unit = LengthUnit.USER),
            )
        val doc =
            SvgDocument.fromRoot(
                root =
                    Build.svg(
                        viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
                        children = persistentListOf(Build.defs(children = persistentListOf(grp)), pat),
                    ),
            )

        // Act
        val (out, issues) = expandCollecting(doc = doc)

        // Assert: tile's single child is a SvgG wrapper (not SvgUse).
        assertTrue(actual = issues.isEmpty(), message = "clean expansion must not report; got $issues")
        val outPat = patternFromDoc(doc = out)
        val tileChild = outPat.tile.single()
        // FAILS at current code: tileChild is still the SvgUse, not a SvgG.
        assertIs<SvgG>(
            value = tileChild,
            message = "tile <use href='#grp'> must expand into a <g> wrapper; got ${tileChild::class.simpleName}",
        )
    }

    // =========================================================================
    // 1. Tile <use> inlining — shape target
    // =========================================================================

    @Test
    fun `unresolved use inside a pattern tile is dropped with a warning`() {
        // Arrange: tile = [use(href="#missing")]; no such definition.
        val tileUse = Build.use(href = "#missing")
        val pat =
            Build.pattern(
                id = "pat",
                tile = persistentListOf(tileUse),
                width = Length(value = 10f, unit = LengthUnit.USER),
                height = Length(value = 10f, unit = LengthUnit.USER),
            )
        val doc =
            SvgDocument.fromRoot(
                root =
                    Build.svg(
                        viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
                        children = persistentListOf(pat),
                    ),
            )

        // Act
        val (out, issues) = expandCollecting(doc = doc)

        // Assert: nothing is left of the unresolved use; Warning emitted.
        val outPat = patternFromDoc(doc = out)
        assertLeftEmpty(pattern = outPat)
        assertTrue(
            actual = issues.any { it.severity == Severity.Warning },
            message = "unresolved tile <use> must emit a Warning; got $issues",
        )
    }

    // =========================================================================
    // 2. Tile <use> inlining — group target
    // =========================================================================

    @Test
    fun `tile use targeting an ancestor of the pattern reports a cycle and drops`() {
        // Arrange: a <g id="outer"> contains the pattern; the pattern tile has
        // use(href="#outer") — a use referencing its own ancestor.
        val tileUse = Build.use(href = "#outer")
        val pat =
            Build.pattern(
                id = "pat",
                tile = persistentListOf(tileUse),
                width = Length(value = 10f, unit = LengthUnit.USER),
                height = Length(value = 10f, unit = LengthUnit.USER),
            )
        val outer =
            Build.g(
                id = "outer",
                children = persistentListOf(pat),
            )
        val doc =
            SvgDocument.fromRoot(
                root =
                    Build.svg(
                        viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
                        children = persistentListOf(outer),
                    ),
            )

        // Act — must NOT stack-overflow
        val (out, issues) = expandCollecting(doc = doc)

        // Assert: tile must be empty (cycle-guard drops the use); Error/Warning emitted.
        val outG = assertIs<SvgG>(value = out.root.children.single())
        val outPat = outG.children.filterIsInstance<SvgPattern>().single()
        // FAILS at current code: tile use is never visited, passes through.
        assertLeftEmpty(pattern = outPat)
        assertTrue(
            actual = issues.any { it.severity == Severity.Error || it.severity == Severity.Warning },
            message = "cycle must emit an issue; got $issues",
        )
    }

    // =========================================================================
    // 3. Unresolved tile <use> → Warning, drop
    // =========================================================================

    @Test
    fun `reident of a cloned pattern re-idents its tile children`() {
        // Arrange: a <g id="wrapper"> contains the pattern; a <use href="#wrapper">
        // causes ExpandUses to clone + reident the wrapper and its contents,
        // including the pattern inside it and its tile children.
        val tileCircle = Build.circle(cx = 5f, cy = 5f, r = 3f)
        val originalTileChildId = tileCircle.nodeId
        val pat =
            Build.pattern(
                id = "pat",
                tile = persistentListOf(tileCircle),
                width = Length(value = 10f, unit = LengthUnit.USER),
                height = Length(value = 10f, unit = LengthUnit.USER),
            )
        val wrapper =
            Build.g(
                id = "wrapper",
                children = persistentListOf(pat),
            )
        val doc =
            SvgDocument.fromRoot(
                root =
                    Build.svg(
                        viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
                        children =
                            persistentListOf(
                                Build.defs(children = persistentListOf(wrapper)),
                                Build.use(href = "#wrapper"),
                            ),
                    ),
            )

        // Act
        val (out, issues) = expandCollecting(doc = doc)

        // Assert: the cloned pattern's tile child must have a DIFFERENT NodeId
        // than the original tile child (reident must have reached the tile).
        assertTrue(actual = issues.isEmpty(), message = "no issues expected; got $issues")
        // The expanded <use href="#wrapper"> becomes a SvgG (outer useWrapper) at
        // root.children[1].  Its single child is the re-idented SvgG (the clone of
        // wrapper itself), which in turn contains the re-idented SvgPattern.
        val outerWrapper = assertIs<SvgG>(value = out.root.children[1])
        val innerClonedG = assertIs<SvgG>(value = outerWrapper.children.single())
        val clonedPat = innerClonedG.children.filterIsInstance<SvgPattern>().single()
        val clonedTileChild = clonedPat.tile.single()
        // FAILS at current code: reident does NOT re-id tile children → IDs collide.
        assertNotEquals(
            illegal = originalTileChildId,
            actual = clonedTileChild.nodeId,
            message = "cloned tile child must get a fresh NodeId; still has original $originalTileChildId",
        )
    }

    // =========================================================================
    // 4. Cycle guard for tile <use>
    // =========================================================================

    @Test
    fun `a pattern with only shape tile children is returned reference equal`() {
        // Arrange: pattern tile = [circle]; no <use> in the tile.
        // ExpandUses should NOT rebuild the pattern at all (structural sharing).
        val tileCircle = Build.circle(cx = 5f, cy = 5f, r = 3f)
        val pat =
            Build.pattern(
                id = "pat",
                tile = persistentListOf(tileCircle),
                width = Length(value = 10f, unit = LengthUnit.USER),
                height = Length(value = 10f, unit = LengthUnit.USER),
            )
        val doc =
            SvgDocument.fromRoot(
                root =
                    Build.svg(
                        viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
                        children = persistentListOf(pat),
                    ),
            )

        // Act
        val (out, _) = expandCollecting(doc = doc)

        // Assert: the pattern node in the output is the same reference as the input.
        // This PASSES at current code (pattern pass-through is the existing behaviour)
        // and must remain passing after the GREEN change (regression lock).
        val outPat = patternFromDoc(doc = out)
        assertSame(
            expected = pat,
            actual = outPat,
            message = "a shape-only-tile pattern must be returned reference-equal by ExpandUses",
        )
    }

    @Test
    fun `a reference finds the original of a definition that a use copied before it`() {
        val none = persistentListOf<SvgNode>()
        val definitions =
            persistentListOf(
                Build.pattern(id = "pattern"),
                Build.mask(children = none, id = "mask"),
                Build.marker(children = none, id = "marker"),
                Build.clipPath(children = none, id = "clip"),
                Build.linearGradient(id = "linear"),
                Build.radialGradient(id = "radial"),
            )
        val children = persistentListOf(Build.use(href = "#s"), Build.symbol(children = definitions, id = "s"))
        val (out, _) =
            expandCollecting(
                doc =
                    SvgDocument.fromRoot(
                        root =
                            Build.svg(
                                viewBox = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
                                children = children,
                            ),
                    ),
            )

        assertEquals(
            expected =
                definitions.map {
                    it.nodeId
                },
            actual = definitions.map { out.nodeById(svgId = it.id.let(block = ::assertNotNull))?.nodeId },
        )
    }

    // =========================================================================
    // 5. reident recurses into tile children
    // =========================================================================

    private fun expandCollecting(doc: SvgDocument): Pair<SvgDocument, List<SvgIssue>> {
        val issues = mutableListOf<SvgIssue>()
        val out = expand(doc = doc) { issues += it }
        return out to issues
    }

    // =========================================================================
    // 6. Structural-sharing lock (shape-only tile pattern is returned reference-equal)
    // =========================================================================

    private fun patternFromDoc(doc: SvgDocument): SvgPattern =
        doc.root.children
            .filterIsInstance<SvgPattern>()
            .single()

    /** An empty group is left of the tile, so that the pattern doesn't take the one that its href names. */
    private fun assertLeftEmpty(pattern: SvgPattern) {
        assertEquals(expected = 0, actual = assertIs<SvgG>(value = pattern.tile.single()).children.size)
    }
}
