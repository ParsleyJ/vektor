package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.testsupport.asContainer
import com.parsleyj.vektor.testsupport.asTextLike
import com.parsleyj.vektor.testsupport.svgDoc
import com.parsleyj.vektor.testsupport.svgDocOf
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * An `<a>`'s hyperlink target must thread from the
 * model ([com.parsleyj.vektor.document.model.SvgG.href] /
 * [com.parsleyj.vektor.document.model.SvgTextRun.Tspan.href]) into the
 * projected tree ([Container.href] / [ResolvedTextRun.href]) so the
 * Compose adapter's link-activation collector has something to read.
 *
 * Currently fails: `ContainerProjection.container` (`ContainerProjection.kt`)
 * assembles every [Container] without reading `node.href`, and the text
 * flattener's `ResolvedTextRun(...)` call sites (`TextFlattening.kt`) never
 * read `Tspan.href` either — both fields stay at their `null` default
 * regardless of what the source model carries. The GREEN phase must widen
 * both assembly sites.
 */
class AnchorHrefProjectionTest {
    @Test
    fun `container carrying an href projects that href onto its Container`() {
        val doc =
            svgDoc {
                g(href = "https://example.com/target") {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f)
                }
            }

        val root = asContainer(node = VektorPipeline.renderTree(document = doc).single())
        val anchorContainer = asContainer(node = root.children.single())

        assertEquals(
            expected = "https://example.com/target",
            actual = anchorContainer.href,
            message = "an SvgG.href must be carried onto the projected Container.href",
        )
    }

    @Test
    fun `group with no href projects a null Container href`() {
        val doc =
            svgDoc {
                g {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f)
                }
            }

        val root = asContainer(node = VektorPipeline.renderTree(document = doc).single())
        val plainGroup = asContainer(node = root.children.single())

        assertNull(actual = plainGroup.href, message = "an ordinary <g> (no href) must project a null Container.href")
    }

    @Test
    fun `text run carrying an inline anchor href projects that href onto its ResolvedTextRun`() {
        val anchoredTspan =
            SvgTextRun.Tspan(
                href = "https://example.com/inline",
                runs = persistentListOf(SvgTextRun.Text(content = "link")),
            )
        val doc =
            svgDocOf(
                Build.text(x = 0f, y = 0f, runs = persistentListOf(anchoredTspan)),
            )

        val root = asContainer(node = VektorPipeline.renderTree(document = doc).single())
        val textLike = asTextLike(node = root.children.single())

        assertEquals(
            expected = 1,
            actual = textLike.runs.size,
            message = "expected exactly one flattened run for the single anchored tspan",
        )
        assertEquals(
            expected = "https://example.com/inline",
            actual = textLike.runs.single().href,
            message = "a Tspan.href must be carried onto its flattened ResolvedTextRun.href",
        )
    }

    @Test
    fun `tspan with no href projects a null ResolvedTextRun href`() {
        val plainTspan =
            SvgTextRun.Tspan(
                runs = persistentListOf(SvgTextRun.Text(content = "plain")),
            )
        val doc =
            svgDocOf(
                Build.text(x = 0f, y = 0f, runs = persistentListOf(plainTspan)),
            )

        val root = asContainer(node = VektorPipeline.renderTree(document = doc).single())
        val textLike = asTextLike(node = root.children.single())

        assertEquals(expected = 1, actual = textLike.runs.size)
        assertNull(
            actual = textLike.runs.single().href,
            message = "an ordinary <tspan> (no href) must project a null ResolvedTextRun.href",
        )
    }

    // ========================================================
    // "Nearest enclosing anchor wins" — pins the
    // `run.href ?: href` fold in TextFlattening.kt (both the pen-carry and
    // per-character walks): an inner tspan's OWN href always overrides an
    // outer anchor's, and an outer anchor's href propagates into any
    // descendant tspan that does not declare its own. These fixtures may
    // already pass against the existing projection implementation — they
    // pin behaviour the reviewer flagged as unguarded, not new behaviour.
    // ========================================================

    @Test
    fun `nested anchored tspan overrides its outer anchor's href`() {
        val innerAnchored =
            SvgTextRun.Tspan(
                href = "https://example.com/inner",
                runs = persistentListOf(SvgTextRun.Text(content = "inner")),
            )
        val outerAnchored =
            SvgTextRun.Tspan(
                href = "https://example.com/outer",
                runs = persistentListOf(innerAnchored),
            )
        val doc = svgDocOf(Build.text(x = 0f, y = 0f, runs = persistentListOf(outerAnchored)))

        val root = asContainer(node = VektorPipeline.renderTree(document = doc).single())
        val textLike = asTextLike(node = root.children.single())

        assertEquals(
            expected = 1,
            actual = textLike.runs.size,
            message = "expected exactly one flattened run for the single nested tspan",
        )
        assertEquals(
            expected = "https://example.com/inner",
            actual = textLike.runs.single().href,
            message = "a nested tspan's own href must win over its outer anchor's href (nearest enclosing anchor wins)",
        )
    }

    @Test
    fun `outer anchor's href propagates into a plain non-anchored child tspan`() {
        val plainChild =
            SvgTextRun.Tspan(
                runs = persistentListOf(SvgTextRun.Text(content = "plain")),
            )
        val outerAnchored =
            SvgTextRun.Tspan(
                href = "https://example.com/outer",
                runs = persistentListOf(plainChild),
            )
        val doc = svgDocOf(Build.text(x = 0f, y = 0f, runs = persistentListOf(outerAnchored)))

        val root = asContainer(node = VektorPipeline.renderTree(document = doc).single())
        val textLike = asTextLike(node = root.children.single())

        assertEquals(
            expected = 1,
            actual = textLike.runs.size,
            message = "expected exactly one flattened run for the single plain child tspan",
        )
        assertEquals(
            expected = "https://example.com/outer",
            actual = textLike.runs.single().href,
            message = "an outer anchor's href must propagate into a plain (non-anchored) descendant tspan",
        )
    }
}
