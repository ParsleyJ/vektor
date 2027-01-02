package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.compose.LinkActivation
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgTextRun
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * RED: the `onLinkActivate` activation hook on the [Vektor]
 * composable (`Vektor.kt`). The parameter exists so hosts can opt into
 * `<a>` hyperlink activation, and
 * [com.parsleyj.vektor.compose.internal.inbound.collectLinks]
 * already resolves every activatable region on each projection — but
 * nothing yet lays a click-catching overlay over those regions (see
 * `Vektor.kt`'s `onLinkActivate` KDoc: "no region is dispatched to
 * onLinkActivate yet"). Tests 3-5 below mount a document containing a
 * real `<a>` and deliver a tap over/outside its region; 3 and 4 must FAIL
 * today because no pointer input reaches [onLinkActivate] at all — the
 * dispatch this issue requires is simply missing, not merely buggy.
 *
 * A `null` `onLinkActivate` (the default, every earlier call site) must
 * stay the untouched fast path: test 2 only exercises the opt-in branch.
 *
 * The viewBox is 100×100 over a 100.dp canvas throughout (mirroring
 * `SlotDispatchTest`'s convention), so a fraction of the canvas tag's
 * `width`/`height` inside `performTouchInput` lands at that same fraction
 * of viewBox space regardless of test density.
 */
@OptIn(ExperimentalTestApi::class)
class LinkActivationDispatchTest {
    // 1 — opting into onLinkActivate must not crash mounting, even for a
    // document with no <a> at all: no activation is ever produced and the
    // composition renders normally.
    @Test
    fun `opting into onLinkActivate on a document with no anchors mounts without activating`() =
        runComposeUiTest {
            val activations = mutableListOf<LinkActivation>()
            setContent {
                Box(modifier = Modifier.size(size = 100.dp)) {
                    Vektor(
                        document = oneShapeDoc(),
                        modifier = Modifier.fillMaxSize(),
                        onLinkActivate = { activations += it },
                    )
                }
            }
            waitForIdle()
            assertTrue(
                actual = activations.isEmpty(),
                message = "a document with no <a> must never invoke onLinkActivate",
            )
        }

    // 2 — CHARACTERIZATION: the default (null) onLinkActivate must remain
    // the untouched fast path — mounting any document without opting in
    // never touches the link-collection machinery, so it is unaffected by
    // collectLinks being unimplemented. Passes today and must keep passing
    // once GREEN lands (pins that opting in stays opt-in).
    @Test
    fun `the default null onLinkActivate mounts normally`() =
        runComposeUiTest {
            setContent {
                Box(modifier = Modifier.size(size = 100.dp)) {
                    Vektor(document = oneShapeDoc(), modifier = Modifier.fillMaxSize())
                }
            }
            waitForIdle()
        }

    // 3 — a Compose host receiving activation for
    // a CONTAINER <a> region. Taps at the centre of the anchored rect
    // (viewBox (20,30)-(60,70), i.e. fraction (0.4, 0.5) of the 100×100
    // canvas) must invoke onLinkActivate exactly once with that anchor's
    // href. FAILS today: collectLinks resolves the region, but nothing
    // wires pointer input to it, so the tap reaches no click-catcher and
    // onLinkActivate is never called.
    //
    // @covers SVG11.17.2.02
    @Test
    fun `tapping inside a container a region invokes onLinkActivate with its href`() =
        runComposeUiTest {
            val activations = mutableListOf<LinkActivation>()
            setContent {
                Box(modifier = Modifier.size(size = 100.dp).testTag(tag = "canvas")) {
                    Vektor(
                        document = anchoredRectDoc(href = "https://example.com/target"),
                        modifier = Modifier.fillMaxSize(),
                        onLinkActivate = { activations += it },
                    )
                }
            }
            waitForIdle()
            onNodeWithTag(testTag = "canvas").performTouchInput {
                click(position = Offset(x = width * 0.4f, y = height * 0.5f))
            }
            waitForIdle()
            assertEquals(
                expected = 1,
                actual = activations.size,
                message = "tapping inside the container <a> region must invoke onLinkActivate exactly once; got $activations",
            )
            assertEquals(expected = "https://example.com/target", actual = activations.single().href)
        }

    // 4 — an INLINE <a> inside <text> activates
    // equivalently to a container <a>, proving both share the dispatch
    // path. The text starts at (50,50) and its estimated letters go right
    // from there, so a tap a little to the right of the start and above the
    // baseline lands on it regardless of font metrics.
    //
    // @covers SVG11.17.2.02
    @Test
    fun `tapping inside an inline a region within text invokes onLinkActivate with its href`() =
        runComposeUiTest {
            val activations = mutableListOf<LinkActivation>()
            setContent {
                Box(modifier = Modifier.size(size = 100.dp).testTag(tag = "canvas")) {
                    Vektor(
                        document = inlineAnchoredTextDoc(href = "https://example.com/inline-target"),
                        modifier = Modifier.fillMaxSize(),
                        onLinkActivate = { activations += it },
                    )
                }
            }
            waitForIdle()
            onNodeWithTag(testTag = "canvas").performTouchInput {
                click(position = Offset(x = width * 0.6f, y = height * 0.45f))
            }
            waitForIdle()
            assertEquals(
                expected = 1,
                actual = activations.size,
                message = "tapping inside the inline <a>'s text region must invoke onLinkActivate exactly once; got $activations",
            )
            assertEquals(expected = "https://example.com/inline-target", actual = activations.single().href)
        }

    // 5 — guards over-eager dispatch: a tap far outside any anchor's
    // region must never invoke onLinkActivate. This is a CHARACTERIZATION
    // today — with dispatch entirely unimplemented (test 3/4), no tap
    // invokes onLinkActivate at all, so this passes vacuously now. It pins
    // the negative contract the GREEN overlay must preserve once wired: a
    // click-catcher scoped to the anchor's own bounds, not the whole canvas.
    @Test
    fun `tapping outside any anchor region does not invoke onLinkActivate`() =
        runComposeUiTest {
            val activations = mutableListOf<LinkActivation>()
            setContent {
                Box(modifier = Modifier.size(size = 100.dp).testTag(tag = "canvas")) {
                    Vektor(
                        document = anchoredRectDoc(href = "https://example.com/target"),
                        modifier = Modifier.fillMaxSize(),
                        onLinkActivate = { activations += it },
                    )
                }
            }
            waitForIdle()
            onNodeWithTag(testTag = "canvas").performTouchInput {
                click(position = Offset(x = width * 0.05f, y = height * 0.05f))
            }
            waitForIdle()
            assertTrue(
                actual = activations.isEmpty(),
                message = "tapping outside any anchor region must not invoke onLinkActivate; got $activations",
            )
        }

    // 6 — a text answers taps where its letters are, not in all of the
    // generous box a layer needs, which reaches as far to the left of the
    // start as to the right.
    //
    // @covers SVG11.17.2.02
    @Test
    fun `tapping beside the letters of an inline a does not invoke onLinkActivate`() =
        runComposeUiTest {
            val activations = mutableListOf<LinkActivation>()
            setContent {
                Box(modifier = Modifier.size(size = 100.dp).testTag(tag = "canvas")) {
                    Vektor(
                        document = inlineAnchoredTextDoc(href = "https://example.com/inline-target"),
                        modifier = Modifier.fillMaxSize(),
                        onLinkActivate = { activations += it },
                    )
                }
            }
            waitForIdle()
            onNodeWithTag(testTag = "canvas").performTouchInput {
                click(position = Offset(x = width * 0.3f, y = height * 0.45f))
            }
            waitForIdle()
            assertTrue(
                actual = activations.isEmpty(),
                message = "the letters start to the right of this tap; got $activations",
            )
        }

    private fun oneShapeDoc(): SvgDocument =
        Build.document {
            svg(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                rect(x = 20f, y = 30f, width = 40f, height = 40f)
            }
        }

    /** A container `<a href="[href]">` wrapping a rect at (20,30)-(60,70) in a 100×100 viewBox. */
    private fun anchoredRectDoc(href: String): SvgDocument =
        Build.document {
            svg(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                g(href = href) {
                    rect(x = 20f, y = 30f, width = 40f, height = 40f)
                }
            }
        }

    /** A `<text>` at (50,50) whose entire content is one inline `<a href="[href]">`. */
    private fun inlineAnchoredTextDoc(href: String): SvgDocument {
        val anchoredTspan =
            SvgTextRun.Tspan(
                href = href,
                runs = persistentListOf(SvgTextRun.Text(content = "Link")),
            )
        val text = Build.text(x = 50f, y = 50f, runs = persistentListOf(anchoredTspan))
        return Build.document(
            root =
                Build.svg(
                    viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
                    children = persistentListOf(text),
                ),
        )
    }
}
