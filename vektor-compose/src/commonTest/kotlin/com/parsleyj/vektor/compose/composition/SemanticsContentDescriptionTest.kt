package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.desc
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.rect
import com.parsleyj.vektor.core.svg
import com.parsleyj.vektor.core.title
import kotlin.test.Test

/**
 * Issue #68 — semantics / `contentDescription` wiring on the `Vektor` composable (RED phase).
 *
 * These tests are in package `*.composition.*` and are therefore excluded from
 * the default `jvmTest` / `check` run (see `convention.kmp-library.gradle.kts`
 * filter). They compile as part of the default `compileTestKotlinJvm` task but
 * are only executed when `-Pcomposition` is supplied (CI, with an X framebuffer).
 *
 * ## Stub state → why tests are RED
 * `Vektor` accepts `contentDescription` but the param is UNUSED: the stub
 * does not attach any `Modifier.semantics { contentDescription = … }` to the
 * outer `Box`. Consequently every node has NO contentDescription semantics at
 * the current commit, so:
 *   - tests 1–3 (assertContentDescriptionEquals) fail because the node has no
 *     contentDescription at all.
 *   - test 4 (asserting `contentDescription = ""` disables semantics) is
 *     GREEN-at-stub (no semantics exist already) — intentionally noted below.
 *   - test 5 (no title + no param → no contentDescription) is GREEN-at-stub
 *     for the same reason — intentionally noted below.
 *
 * ## Mount safety
 * Static-mount, single `waitForIdle()`, NO post-mount state mutation —
 * consistent with the documented Skiko never-idle rule in this module.
 * See `ModifierContractTest` for the authoritative explanation of that
 * constraint.
 */
@OptIn(ExperimentalTestApi::class)
class SemanticsContentDescriptionTest {
    // -------------------------------------------------------------------------
    // Fixtures — file-level private helpers (house rules: no local functions)
    // -------------------------------------------------------------------------

    private fun docWithTitle(title: String): com.parsleyj.vektor.core.model.SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                title(title)
            }
        }

    private fun docWithTitleAndDesc(
        title: String,
        desc: String,
    ): com.parsleyj.vektor.core.model.SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                title(title)
                desc(desc)
            }
        }

    private fun docWithoutTitle(): com.parsleyj.vektor.core.model.SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                rect(x = 0f, y = 0f, width = 10f, height = 10f)
            }
        }

    // -------------------------------------------------------------------------
    // T1 — default mode derives contentDescription from root <title>
    // RED: stub attaches no semantics, so assertContentDescriptionEquals fails.
    // -------------------------------------------------------------------------

    @Test
    fun default_derives_contentDescription_from_root_title() =
        runComposeUiTest {
            setContent {
                Box(Modifier.size(100.dp)) {
                    Vektor(
                        document = docWithTitle("A diagram"),
                        modifier = Modifier.testTag("vektor"),
                    )
                }
            }
            waitForIdle()
            onNodeWithTag("vektor")
                .assertContentDescriptionEquals("A diagram")
        }

    // -------------------------------------------------------------------------
    // T2 — default mode combines title + desc: "$title. $description"
    // RED: stub attaches no semantics.
    // -------------------------------------------------------------------------

    @Test
    fun default_combines_title_and_desc_with_dot_separator() =
        runComposeUiTest {
            setContent {
                Box(Modifier.size(100.dp)) {
                    Vektor(
                        document = docWithTitleAndDesc("A diagram", "Detailed."),
                        modifier = Modifier.testTag("vektor"),
                    )
                }
            }
            waitForIdle()
            // Ruling B: "$title. $description"
            onNodeWithTag("vektor")
                .assertContentDescriptionEquals("A diagram. Detailed.")
        }

    // -------------------------------------------------------------------------
    // T3 — explicit contentDescription overrides the document's title
    // RED: stub attaches no semantics.
    // -------------------------------------------------------------------------

    @Test
    fun explicit_contentDescription_overrides_document_title() =
        runComposeUiTest {
            setContent {
                Box(Modifier.size(100.dp)) {
                    Vektor(
                        document = docWithTitle("SVG title"),
                        modifier = Modifier.testTag("vektor"),
                        contentDescription = "override",
                    )
                }
            }
            waitForIdle()
            onNodeWithTag("vektor")
                .assertContentDescriptionEquals("override")
        }

    // -------------------------------------------------------------------------
    // T4 — empty string disables semantics (ruling C: decorative opt-out)
    //
    // GREEN-AT-STUB: the stub already attaches NO semantics, so
    // keyNotDefined passes today. This test is a correctness net — it must
    // STAY GREEN after the GREEN implementation to confirm the empty-string
    // disable path does not accidentally introduce an empty-string semantics
    // entry rather than suppressing the node entirely.
    //
    // The key-absence matcher is: SemanticsMatcher.keyNotDefined(
    //   SemanticsProperties.ContentDescription)
    // -------------------------------------------------------------------------

    @Test
    fun empty_contentDescription_attaches_no_semantics() =
        runComposeUiTest {
            setContent {
                Box(Modifier.size(100.dp)) {
                    Vektor(
                        document = docWithTitle("Would-be title"),
                        modifier = Modifier.testTag("vektor"),
                        contentDescription = "",
                    )
                }
            }
            waitForIdle()
            onNodeWithTag("vektor")
                .assert(noContentDescription())
        }

    // -------------------------------------------------------------------------
    // T5 — no title + no contentDescription param → node has no contentDescription
    //
    // GREEN-AT-STUB: same reasoning as T4 — the stub attaches nothing, so
    // key-absence passes today. This becomes a correctness net after GREEN:
    // the impl must not invent semantics when neither source nor override is
    // supplied.
    // -------------------------------------------------------------------------

    @Test
    fun no_title_and_no_param_produces_no_contentDescription() =
        runComposeUiTest {
            setContent {
                Box(Modifier.size(100.dp)) {
                    Vektor(
                        document = docWithoutTitle(),
                        modifier = Modifier.testTag("vektor"),
                    )
                }
            }
            waitForIdle()
            onNodeWithTag("vektor")
                .assert(noContentDescription())
        }

    // -------------------------------------------------------------------------
    // T6 (optional) — string overload forwards contentDescription
    // RED: stub attaches no semantics, so assertContentDescriptionEquals fails.
    //
    // Uses a minimal inline SVG that contains a <title> element; the derived
    // description should equal "X" in default mode.  Because the string
    // overload goes through a `produceState` parse, the test follows the
    // safety protocol from VektorSvgOverloadTest: single waitForIdle() after
    // mount, then waitUntil to poll for the semantics to appear.
    // -------------------------------------------------------------------------

    @Test
    fun string_overload_derives_contentDescription_from_svg_title() =
        runComposeUiTest {
            setContent {
                Box(Modifier.size(100.dp)) {
                    Vektor(
                        svg = SVG_WITH_TITLE_X,
                        modifier = Modifier.testTag("vektor"),
                    )
                }
            }
            waitForIdle()
            // waitUntil polls until the parse + compose settle and the node
            // carries the expected semantics, or times out.
            waitUntil(timeoutMillis = 10_000) {
                onNodeWithTag("vektor", useUnmergedTree = true)
                    .fetchSemanticsNode()
                    .config
                    .getOrNull(SemanticsProperties.ContentDescription)
                    ?.contains("X") == true
            }
            onNodeWithTag("vektor")
                .assertContentDescriptionEquals("X")
        }
}

// ---------------------------------------------------------------------------
// Shared SemanticsMatcher helpers — file-level private functions
// (house rules: no local functions; used by T4 and T5)
// ---------------------------------------------------------------------------

/**
 * A [SemanticsMatcher] that asserts the [SemanticsProperties.ContentDescription]
 * key is NOT present on the node — i.e. no accessibility description was attached.
 */
private fun noContentDescription(): SemanticsMatcher = SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription)

// ---------------------------------------------------------------------------
// Fixtures — file-level private vals
// ---------------------------------------------------------------------------

/**
 * Minimal SVG string with a `<title>X</title>` element. Used by T6 to verify
 * that the string overload forwards the derived contentDescription.
 */
private val SVG_WITH_TITLE_X: String =
    """<svg viewBox="0 0 100 100"><title>X</title><rect x="0" y="0" width="10" height="10"/></svg>"""
