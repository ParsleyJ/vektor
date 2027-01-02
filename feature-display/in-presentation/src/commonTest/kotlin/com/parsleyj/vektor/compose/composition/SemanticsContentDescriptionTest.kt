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
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.desc
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.title
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.document.geometry.Rect
import kotlin.test.Test
import com.parsleyj.vektor.build.document

/**
 * Semantics / `contentDescription` wiring on the `Vektor` composable.
 *
 * These tests are in package `*.composition.*` and are therefore excluded from
 * the default `jvmTest` / `check` run (see `convention.kmp-library.gradle.kts`
 * filter). They compile as part of the default `compileTestKotlinJvm` task but
 * are only executed when `-Pcomposition` is supplied (CI, with an X framebuffer).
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

    @Test
    fun default_derives_contentDescription_from_root_title() =
        runComposeUiTest {
            setContent {
                Box(modifier = Modifier.size(size = 100.dp)) {
                    Vektor(
                        document = docWithTitle(title = "A diagram"),
                        modifier = Modifier.testTag(tag = "vektor"),
                    )
                }
            }
            waitForIdle()
            onNodeWithTag(testTag = "vektor")
                .assertContentDescriptionEquals("A diagram")
        }

    @Test
    fun default_combines_title_and_desc_with_dot_separator() =
        runComposeUiTest {
            setContent {
                Box(modifier = Modifier.size(size = 100.dp)) {
                    Vektor(
                        document = docWithTitleAndDesc(title = "A diagram", desc = "Detailed."),
                        modifier = Modifier.testTag(tag = "vektor"),
                    )
                }
            }
            waitForIdle()
            // Ruling B: "$title. $description"
            onNodeWithTag(testTag = "vektor")
                .assertContentDescriptionEquals("A diagram. Detailed.")
        }

    @Test
    fun explicit_contentDescription_overrides_document_title() =
        runComposeUiTest {
            setContent {
                Box(modifier = Modifier.size(size = 100.dp)) {
                    Vektor(
                        document = docWithTitle(title = "SVG title"),
                        modifier = Modifier.testTag(tag = "vektor"),
                        contentDescription = "override",
                    )
                }
            }
            waitForIdle()
            onNodeWithTag(testTag = "vektor")
                .assertContentDescriptionEquals("override")
        }

    // -------------------------------------------------------------------------
    // T1 — default mode derives contentDescription from root <title>
    // -------------------------------------------------------------------------

    @Test
    fun empty_contentDescription_attaches_no_semantics() =
        runComposeUiTest {
            setContent {
                Box(modifier = Modifier.size(size = 100.dp)) {
                    Vektor(
                        document = docWithTitle(title = "Would-be title"),
                        modifier = Modifier.testTag(tag = "vektor"),
                        contentDescription = "",
                    )
                }
            }
            waitForIdle()
            onNodeWithTag(testTag = "vektor")
                .assert(matcher = noContentDescription())
        }

    // -------------------------------------------------------------------------
    // T2 — default mode combines title + desc: "$title. $description"
    // -------------------------------------------------------------------------

    @Test
    fun no_title_and_no_param_produces_no_contentDescription() =
        runComposeUiTest {
            setContent {
                Box(modifier = Modifier.size(size = 100.dp)) {
                    Vektor(
                        document = docWithoutTitle(),
                        modifier = Modifier.testTag(tag = "vektor"),
                    )
                }
            }
            waitForIdle()
            onNodeWithTag(testTag = "vektor")
                .assert(matcher = noContentDescription())
        }

    // -------------------------------------------------------------------------
    // T3 — explicit contentDescription overrides the document's title
    // -------------------------------------------------------------------------

    @Test
    fun string_overload_derives_contentDescription_from_svg_title() =
        runComposeUiTest {
            setContent {
                Box(modifier = Modifier.size(size = 100.dp)) {
                    Vektor(
                        svg = SVG_WITH_TITLE_X,
                        modifier = Modifier.testTag(tag = "vektor"),
                    )
                }
            }
            waitForIdle()
            // waitUntil polls until the parse + compose settle and the node
            // carries the expected semantics, or times out.
            waitUntil(timeoutMillis = 10_000) {
                onNodeWithTag(testTag = "vektor", useUnmergedTree = true)
                    .fetchSemanticsNode()
                    .config
                    .getOrNull(key = SemanticsProperties.ContentDescription)
                    ?.contains(element = "X") == true
            }
            onNodeWithTag(testTag = "vektor")
                .assertContentDescriptionEquals("X")
        }

    // -------------------------------------------------------------------------
    // T4 — empty string disables semantics (ruling C: decorative opt-out)
    //
    // A correctness net: the empty-string disable path must suppress the
    // node's semantics entirely rather than introducing an empty-string
    // semantics entry.
    //
    // The key-absence matcher is: SemanticsMatcher.keyNotDefined(
    //   SemanticsProperties.ContentDescription)
    // -------------------------------------------------------------------------

    private fun docWithTitle(title: String): com.parsleyj.vektor.document.model.SvgDocument =
        Build.document {
            svg(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                title(text = title)
            }
        }

    // -------------------------------------------------------------------------
    // T5 — no title + no contentDescription param → node has no contentDescription
    //
    // Same correctness net as T4: the impl must not invent semantics when
    // neither source nor override is supplied.
    // -------------------------------------------------------------------------

    private fun docWithTitleAndDesc(
        title: String,
        desc: String,
    ): com.parsleyj.vektor.document.model.SvgDocument =
        Build.document {
            svg(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                title(text = title)
                desc(text = desc)
            }
        }

    // -------------------------------------------------------------------------
    // T6 (optional) — string overload forwards contentDescription
    //
    // Uses a minimal inline SVG that contains a <title> element; the derived
    // description should equal "X" in default mode.  Because the string
    // overload goes through a `produceState` parse, the test follows the
    // safety protocol from VektorSvgOverloadTest: single waitForIdle() after
    // mount, then waitUntil to poll for the semantics to appear.
    // -------------------------------------------------------------------------

    private fun docWithoutTitle(): com.parsleyj.vektor.document.model.SvgDocument =
        Build.document {
            svg(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                rect(x = 0f, y = 0f, width = 10f, height = 10f)
            }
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
private fun noContentDescription(): SemanticsMatcher =
    SemanticsMatcher.keyNotDefined(key = SemanticsProperties.ContentDescription)

// ---------------------------------------------------------------------------
// Fixtures — file-level private vals
// ---------------------------------------------------------------------------

/**
 * Minimal SVG string with a `<title>X</title>` element. Used by T6 to verify
 * that the string overload forwards the derived contentDescription.
 */
private val SVG_WITH_TITLE_X: String =
    """<svg viewBox="0 0 100 100"><title>X</title><rect x="0" y="0" width="10" height="10"/></svg>"""
